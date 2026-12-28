package ru.obdai.scanner

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.Locale
import java.util.UUID

class EcuUnreachableException : IOException(
    "Адаптер подключён к телефону, но нет связи с ЭБУ автомобиля. Проверьте: 1) включено ли зажигание (положение ON); 2) нет ли обрыва линий CAN / K-Line в разъёме OBD-II или неисправности самого ЭБУ; 3) поддерживает ли ваш адаптер протокол этого авто (рекомендуется ELM327 v1.5)."
)

data class LivePidRow(
    val pid: String,
    val label: String,
    val value: String,
    val unit: String
)

data class LiveTableResult(
    val rows: List<LivePidRow>,
    val detectedFuel: String?
)

data class ScanResult(
    val snapshot: JSONObject,
    val completenessPct: Int,
    val completedCycles: Int,
    val interrupted: Boolean,
    val capturedKeys: Set<String>
)

class Elm327Engine(private val device: BluetoothDevice) {
    private val sppUuid = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")

    @Volatile
    private var activeSocket: BluetoothSocket? = null
    @Volatile
    private var cancelled = false

    private val commLog = ArrayDeque<String>(35)
    private var lastIsCanProtocol = true

    val lastLog: String
        get() = synchronized(commLog) { commLog.joinToString("\n") }

    companion object {
        fun isBluetoothEnabled(context: Context): Boolean = runCatching {
            context.getSystemService(BluetoothManager::class.java)?.adapter?.isEnabled == true
        }.getOrDefault(false)

        private val PETROL_ONLY_KEYS = setOf("stft_b1", "ltft_b1", "stft_b2", "ltft_b2", "timing", "fuel_press")
        private val FREEZE_FRAME_KEYS = setOf(
            "rpm", "coolant", "load", "map", "maf", "speed", "stft_b1", "ltft_b1", "rail_press", "iat", "throttle"
        )
        private val VOLTAGE_REGEX = Regex("""(\d{1,2}(?:[.,]\d{1,2})?)""")
        private val CAN_HDR_REGEX = Regex("""^(?:7E[0-9A-F]|18DAF1[0-9A-F]{2})\s+""")
        private val ISOTP_PREFIX_REGEX = Regex("""^[0-9A-F]:\s*""")
        private val ISOTP_LEN_LINE_REGEX = Regex("""^[0-9A-F]{3}$""")
        private val NON_HEX_REGEX = Regex("""[^0-9A-F]""")
    }

    private data class PidSpec(
        val pidId: Int,
        val key: String,
        val cmd: String,
        val label: String,
        val unit: String,
        val bytes: Int,
        val calc: (List<Int>) -> Double
    )

    private val pids = listOf(
        PidSpec(0x0C, "rpm", "010C", "Обороты двигателя", "об/мин", 2) { ((it[0] * 256) + it[1]) / 4.0 },
        PidSpec(0x05, "coolant", "0105", "Температура ОЖ", "°C", 1) { it[0] - 40.0 },
        PidSpec(0x04, "load", "0104", "Расчётная нагрузка", "%", 1) { it[0] * 100.0 / 255.0 },
        PidSpec(0x42, "ctrl_mod_v", "0142", "Напряжение модуля ЭБУ", "В", 2) { ((it[0] * 256) + it[1]) / 1000.0 },
        PidSpec(0x06, "stft_b1", "0106", "Краткосроч. коррекция Б1", "%", 1) { (it[0] - 128) * 100.0 / 128.0 },
        PidSpec(0x07, "ltft_b1", "0107", "Долгосроч. коррекция Б1", "%", 1) { (it[0] - 128) * 100.0 / 128.0 },
        PidSpec(0x08, "stft_b2", "0108", "Краткосроч. коррекция Б2", "%", 1) { (it[0] - 128) * 100.0 / 128.0 },
        PidSpec(0x09, "ltft_b2", "0109", "Долгосроч. коррекция Б2", "%", 1) { (it[0] - 128) * 100.0 / 128.0 },
        PidSpec(0x0B, "map", "010B", "Давление во впуске MAP", "бар", 1) { it[0] / 100.0 },
        PidSpec(0x33, "baro", "0133", "Барометр. давление", "бар", 1) { it[0] / 100.0 },
        PidSpec(0x10, "maf", "0110", "Расход воздуха MAF", "г/с", 2) { ((it[0] * 256) + it[1]) / 100.0 },
        PidSpec(0x23, "rail_press", "0123", "Давление в топливной рампе", "бар", 2) { (((it[0] * 256) + it[1]) * 10.0) / 100.0 },
        PidSpec(0x0A, "fuel_press", "010A", "Давление топлива (низк.)", "бар", 1) { (it[0] * 3.0) / 100.0 },
        PidSpec(0x11, "throttle", "0111", "Положение дросселя", "%", 1) { it[0] * 100.0 / 255.0 },
        PidSpec(0x0E, "timing", "010E", "Угол зажигания", "°", 1) { (it[0] / 2.0) - 64.0 },
        PidSpec(0x0F, "iat", "010F", "Температура воздуха на впуске", "°C", 1) { it[0] - 40.0 },
        PidSpec(0x2F, "fuel_lvl", "012F", "Уровень топлива", "%", 1) { it[0] * 100.0 / 255.0 },
        PidSpec(0x0D, "speed", "010D", "Скорость автомобиля", "км/ч", 1) { it[0].toDouble() }
    )

    private val railFallbackSpec = PidSpec(
        0x22, "rail_press", "0122", "Давление в топливной рампе", "бар", 2
    ) { (((it[0] * 256) + it[1]) * 0.079) / 100.0 }

    fun cancel() {
        cancelled = true
        runCatching { activeSocket?.close() }
        activeSocket = null
    }

    private fun recordLog(line: String) {
        synchronized(commLog) {
            if (commLog.size >= 30) commLog.removeFirst()
            commLog.addLast(line.take(180))
        }
    }

    @SuppressLint("MissingPermission")
    private fun connectSocketWithFallback(): BluetoothSocket {
        var lastErr: Exception? = null
        for (attempt in 0 until 2) {
            if (cancelled) throw IOException("Опрос прерван пользователем")
            // Ступень 1: стандартный SPP RFCOMM
            try {
                val s = device.createRfcommSocketToServiceRecord(sppUuid)
                activeSocket = s
                s.connect()
                if (cancelled) {
                    runCatching { s.close() }
                    throw IOException("Опрос прерван пользователем")
                }
                return s
            } catch (e: Exception) {
                lastErr = e
                runCatching { activeSocket?.close() }
                activeSocket = null
                if (cancelled) throw IOException("Опрос прерван пользователем")
            }
            // Ступень 2: резервный канал RFCOMM 1
            try {
                val method = device.javaClass.getMethod("createRfcommSocket", Int::class.javaPrimitiveType)
                val s = method.invoke(device, 1) as BluetoothSocket
                activeSocket = s
                s.connect()
                if (cancelled) {
                    runCatching { s.close() }
                    throw IOException("Опрос прерван пользователем")
                }
                return s
            } catch (e: Exception) {
                lastErr = e
                runCatching { activeSocket?.close() }
                activeSocket = null
                if (cancelled) throw IOException("Опрос прерван пользователем")
            }
            if (attempt == 0) Thread.sleep(600L)
        }
        throw lastErr ?: IOException("Не удалось подключиться к адаптеру")
    }

    private inline fun <T> withConnectedElm(block: (OutputStream, InputStream) -> T): T {
        cancelled = false
        val sock = connectSocketWithFallback()
        return try {
            block(sock.outputStream, sock.inputStream)
        } finally {
            runCatching { sock.close() }
            if (activeSocket === sock) activeSocket = null
        }
    }

    @SuppressLint("MissingPermission")
    suspend fun pingAdapter(): Boolean = withContext(Dispatchers.IO) {
        for (attempt in 0 until 2) {
            val ok = runCatching {
                withConnectedElm { out, inp ->
                    val resp = sendCmd(out, inp, "ATI", 1500, allowEmpty = true)
                    resp.contains("ELM", ignoreCase = true) ||
                        resp.contains("OBD", ignoreCase = true) ||
                        resp.contains("STN", ignoreCase = true) ||
                        resp.contains("OK", ignoreCase = true)
                }
            }.getOrDefault(false)
            if (ok) return@withContext true
            if (attempt == 0 && !cancelled) delay(600L)
        }
        false
    }

    @SuppressLint("MissingPermission")
    suspend fun readCurrentRpm(): Double? = withContext(Dispatchers.IO) {
        withConnectedElm { out, inp ->
            initElm(out, inp)
            verifyEcuLinkAndDetectProtocol(out, inp)
            val rpmSpec = pids.first { it.key == "rpm" }
            queryPid(out, inp, rpmSpec)
        }
    }

    @SuppressLint("MissingPermission")
    suspend fun readLiveTable(fuelType: String = ""): LiveTableResult = withContext(Dispatchers.IO) {
        withConnectedElm { out, inp ->
            initElm(out, inp)
            val supported = verifyEcuLinkAndDetectProtocol(out, inp)
            val effectiveSpecs = selectSpecs(pids.map { it.key }, fuelType, supported)
            val rows = mutableListOf<LivePidRow>()
            val numeric = mutableMapOf<String, Double>()
            readBatteryVoltage(out, inp)?.let { v ->
                rows.add(LivePidRow("battery_v", "Напряжение АКБ (адаптер)", formatNum("battery_v", v), "В"))
            }
            for (spec in effectiveSpecs) {
                if (cancelled) break
                val v = queryPidWithRailFallback(out, inp, spec, supported)
                if (v != null) {
                    numeric[spec.key] = v
                    rows.add(LivePidRow(spec.key, spec.label, formatNum(spec.key, v), spec.unit))
                }
            }
            // В readLiveTable() намеренно НЕ шлём 0151 — определяем косвенно по уже считанным датчикам
            val fuel = detectFuelIndirect(numeric)
            LiveTableResult(rows, fuel)
        }
    }

    @SuppressLint("MissingPermission")
    suspend fun streamLiveTable(
        fuelType: String = "",
        onUpdate: (LiveTableResult) -> Unit
    ) = withContext(Dispatchers.IO) {
        withConnectedElm { out, inp ->
            initElm(out, inp)
            val supported = verifyEcuLinkAndDetectProtocol(out, inp)
            val effectiveSpecs = selectSpecs(pids.map { it.key }, fuelType, supported)
            val unsupported = mutableSetOf<String>()
            var firstPass = true
            var consecutiveErrors = 0
            while (!cancelled && currentCoroutineContext().isActive) {
                val rows = mutableListOf<LivePidRow>()
                val numeric = mutableMapOf<String, Double>()
                val batt = runCatching { readBatteryVoltage(out, inp) }.getOrNull()
                if (batt != null) {
                    rows.add(LivePidRow("battery_v", "Напряжение АКБ (адаптер)", formatNum("battery_v", batt), "В"))
                }
                for (spec in effectiveSpecs) {
                    if (cancelled || !currentCoroutineContext().isActive) break
                    if (spec.key in unsupported) continue
                    val v = try {
                        val value = queryPidWithRailFallback(out, inp, spec, supported)
                        consecutiveErrors = 0
                        value
                    } catch (_: IOException) {
                        consecutiveErrors += 1
                        if (consecutiveErrors >= 4) throw IOException("Связь с адаптером потеряна")
                        null
                    }
                    if (v != null) {
                        numeric[spec.key] = v
                        rows.add(LivePidRow(spec.key, spec.label, formatNum(spec.key, v), spec.unit))
                    } else if (firstPass && consecutiveErrors == 0) {
                        unsupported.add(spec.key)
                    }
                }
                firstPass = false
                if (!cancelled && currentCoroutineContext().isActive && rows.isNotEmpty()) {
                    onUpdate(LiveTableResult(rows, detectFuelIndirect(numeric)))
                }
                if (!cancelled && currentCoroutineContext().isActive) {
                    delay(800L)
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    suspend fun readDtcLists(): Pair<List<String>, List<String>> = withContext(Dispatchers.IO) {
        withConnectedElm { out, inp ->
            initElm(out, inp)
            verifyEcuLinkAndDetectProtocol(out, inp)
            val stored = parseDtcs(sendCmdSafe(out, inp, "03", 3000), 0x43, lastIsCanProtocol)
            val pending = parseDtcs(sendCmdSafe(out, inp, "07", 3000), 0x47, lastIsCanProtocol)
            stored to pending
        }
    }

    @SuppressLint("MissingPermission")
    suspend fun clearDtcs() = withContext(Dispatchers.IO) {
        withConnectedElm { out, inp ->
            initElm(out, inp)
            verifyEcuLinkAndDetectProtocol(out, inp)
            sendCmd(out, inp, "04", 3000)
        }
    }

    @SuppressLint("MissingPermission")
    suspend fun scanIgnitionOnly(carLabel: String, fuelType: String = ""): JSONObject = withContext(Dispatchers.IO) {
        withConnectedElm { out, inp ->
            initElm(out, inp)
            val supported = verifyEcuLinkAndDetectProtocol(out, inp)
            val res = buildSnapshotJson(
                out = out,
                inp = inp,
                carLabel = carLabel,
                mode = "no_start_ignition",
                durationSec = 3,
                keys = pids.map { it.key },
                fuelType = fuelType,
                supported = supported,
                readDtcs = true,
                isCrank = false
            )
            res.snapshot
        }
    }

    @SuppressLint("MissingPermission")
    suspend fun scanCranking(durationSec: Int, fuelType: String = ""): JSONObject = withContext(Dispatchers.IO) {
        withConnectedElm { out, inp ->
            initElm(out, inp)
            val supported = verifyEcuLinkAndDetectProtocol(out, inp)
            val keys = listOf("rpm", "ctrl_mod_v", "rail_press", "fuel_press", "map", "maf", "coolant")
            val res = buildSnapshotJson(
                out = out,
                inp = inp,
                carLabel = "",
                mode = "cranking",
                durationSec = durationSec,
                keys = keys,
                fuelType = fuelType,
                supported = supported,
                readDtcs = false,
                isCrank = true
            )
            res.snapshot
        }
    }

    @SuppressLint("MissingPermission")
    suspend fun scanSnapshot(
        carLabel: String,
        durationSec: Int,
        focusLoad: Boolean,
        fuelType: String = "",
        priorityKeys: List<String> = emptyList(),
        onExtended: ((Int) -> Unit)? = null
    ): ScanResult = withContext(Dispatchers.IO) {
        withConnectedElm { out, inp ->
            initElm(out, inp)
            val supported = verifyEcuLinkAndDetectProtocol(out, inp)
            val baseKeys = if (focusLoad) {
                listOf("rpm", "load", "map", "maf", "rail_press", "fuel_press", "stft_b1", "ltft_b1", "stft_b2", "ltft_b2", "throttle", "timing", "coolant", "ctrl_mod_v", "speed")
            } else {
                pids.map { it.key }
            }
            buildSnapshotJson(
                out = out,
                inp = inp,
                carLabel = carLabel,
                mode = if (focusLoad) "running_load" else "running",
                durationSec = durationSec,
                keys = baseKeys,
                fuelType = fuelType,
                supported = supported,
                readDtcs = true,
                isCrank = false,
                priorityKeys = priorityKeys,
                onExtended = onExtended
            )
        }
    }

    @SuppressLint("MissingPermission")
    suspend fun scanSelectedPids(
        carLabel: String,
        requestedKeys: List<String>,
        durationSec: Int,
        fuelType: String = "",
        priorityKeys: List<String> = emptyList(),
        onExtended: ((Int) -> Unit)? = null
    ): ScanResult = withContext(Dispatchers.IO) {
        withConnectedElm { out, inp ->
            initElm(out, inp)
            val supported = verifyEcuLinkAndDetectProtocol(out, inp)
            val keys = if (requestedKeys.isEmpty()) pids.map { it.key } else (requestedKeys + "rpm").distinct()
            buildSnapshotJson(
                out = out,
                inp = inp,
                carLabel = carLabel,
                mode = "targeted_step",
                durationSec = durationSec,
                keys = keys,
                fuelType = fuelType,
                supported = supported,
                readDtcs = true,
                isCrank = false,
                priorityKeys = priorityKeys,
                onExtended = onExtended
            )
        }
    }

    private fun verifyEcuLinkAndDetectProtocol(out: OutputStream, inp: InputStream): Set<Int> {
        var raw = sendCmdSafe(out, inp, "0100", 9000)
        if (!isValid0100(raw) && !cancelled) {
            // Фоллбэк: CAN 11/500 (6), затем KWP Fast Init (5)
            for (proto in listOf("ATSP6", "ATSP5")) {
                if (cancelled) throw IOException("Опрос прерван пользователем")
                sendCmdSafe(out, inp, proto, 1200)
                raw = sendCmdSafe(out, inp, "0100", 4500)
                if (isValid0100(raw)) break
            }
        }
        if (!isValid0100(raw)) {
            throw EcuUnreachableException()
        }
        val dpn = sendCmdSafe(out, inp, "ATDPN", 800).replace("A", "").trim()
        val protoDigit = dpn.firstOrNull { it in '1'..'9' }
        lastIsCanProtocol = protoDigit == null || protoDigit in '6'..'9'

        val supported = mutableSetOf<Int>()
        parseBitmaskInto(raw, "4100", 0x00, supported)
        if (0x20 in supported && !cancelled) {
            val raw20 = sendCmdSafe(out, inp, "0120", 1500)
            parseBitmaskInto(raw20, "4120", 0x20, supported)
        }
        if (0x40 in supported && !cancelled) {
            val raw40 = sendCmdSafe(out, inp, "0140", 1500)
            parseBitmaskInto(raw40, "4140", 0x40, supported)
        }
        return supported
    }

    private fun isValid0100(raw: String): Boolean {
        if (raw.isBlank()) return false
        val upper = raw.uppercase(Locale.US)
        if ("UNABLE TO CONNECT" in upper || "CAN ERROR" in upper || "BUS INIT" in upper) return false
        val hex = stripIsoTpPayload(upper)
        return "4100" in hex
    }

    private fun parseBitmaskInto(raw: String, header: String, basePid: Int, target: MutableSet<Int>) {
        val hex = stripIsoTpPayload(raw)
        val idx = hex.indexOf(header)
        if (idx == -1) return
        val start = idx + header.length
        if (hex.length < start + 8) return
        val mask = hex.substring(start, start + 8).toLongOrNull(16) ?: return
        for (bit in 0 until 32) {
            if ((mask and (1L shl (31 - bit))) != 0L) {
                target.add(basePid + bit + 1)
            }
        }
    }

    private fun selectSpecs(requestedKeys: List<String>, fuelType: String, supported: Set<Int>): List<PidSpec> {
        val isDiesel = fuelType == "Дизель"
        val filteredKeys = requestedKeys.filter { k ->
            if (isDiesel && k in PETROL_ONLY_KEYS) false else true
        }
        return pids.filter { spec ->
            if (spec.key !in filteredKeys) return@filter false
            if (supported.isEmpty()) return@filter true
            if (spec.pidId in supported) return@filter true
            if (spec.key == "rail_press" && 0x22 in supported) return@filter true
            false
        }
    }

    private fun queryPidWithRailFallback(
        out: OutputStream,
        inp: InputStream,
        spec: PidSpec,
        supported: Set<Int>
    ): Double? {
        if (spec.key == "rail_press") {
            if (supported.isEmpty() || 0x23 in supported) {
                val v23 = queryPid(out, inp, spec)
                if (v23 != null) return v23
            }
            if (supported.isEmpty() || 0x22 in supported) {
                return queryPid(out, inp, railFallbackSpec)
            }
            return null
        }
        return queryPid(out, inp, spec)
    }

    private fun readBatteryVoltage(out: OutputStream, inp: InputStream): Double? {
        val raw = sendCmdSafe(out, inp, "ATRV", 1000)
        val m = VOLTAGE_REGEX.find(raw) ?: return null
        val v = m.groupValues[1].replace(",", ".").toDoubleOrNull() ?: return null
        return if (v in 5.0..25.0) v else null
    }

    private fun readVinSafe(out: OutputStream, inp: InputStream): String? = runCatching {
        val raw = sendCmdSafe(out, inp, "0902", 700)
        val hex = stripIsoTpPayload(raw)
        val idx = hex.indexOf("4902")
        if (idx == -1) return@runCatching null
        val afterHeader = idx + 6
        if (afterHeader >= hex.length) return@runCatching null
        val tail = hex.substring(afterHeader)
        val chars = StringBuilder()
        var pos = 0
        while (pos + 2 <= tail.length) {
            val b = tail.substring(pos, pos + 2).toIntOrNull(16) ?: break
            pos += 2
            if (b in 0x30..0x39 || b in 0x41..0x5A) chars.append(b.toChar())
        }
        val vin = chars.toString().filter { it !in "IOQ" }
        if (vin.length == 17) vin else null
    }.getOrNull()

    private fun detectFuelFromEcuSafe(
        out: OutputStream,
        inp: InputStream,
        numeric: Map<String, Double>,
        allow0151: Boolean
    ): String? {
        if (allow0151) {
            val raw51 = runCatching { sendCmdSafe(out, inp, "0151", 600) }.getOrDefault("")
            val bytes51 = extractDataBytes(raw51, "4151", 1)
            if (bytes51 != null) {
                val mapped = when (bytes51[0]) {
                    1, 2, 3 -> "Бензин"
                    4 -> "Дизель"
                    5, 6 -> "Газ / ГБО"
                    8, 11, 12, 13, 14, 15, 16 -> "Гибрид"
                    else -> null
                }
                if (mapped != null) return mapped
            }
        }
        return detectFuelIndirect(numeric)
    }

    private fun detectFuelIndirect(numeric: Map<String, Double>): String? {
        val hasSparkOrTrim = "timing" in numeric || "stft_b1" in numeric || "ltft_b1" in numeric
        if (hasSparkOrTrim) return "Бензин"
        val rail = numeric["rail_press"] ?: 0.0
        val maf = numeric["maf"] ?: 0.0
        val rpm = numeric["rpm"] ?: 0.0
        if ("timing" !in numeric && (rail > 120.0 || (rpm in 450.0..1200.0 && maf > 6.5))) {
            return "Дизель"
        }
        return null
    }

    private fun readFreezeFrameSafe(
        out: OutputStream,
        inp: InputStream,
        specs: List<PidSpec>,
        supported: Set<Int>
    ): JSONObject = runCatching {
        val frame = JSONObject()
        val dtcRaw = sendCmdSafe(out, inp, "020200", 800)
        val dtcList = parseFreezeDtc(dtcRaw)
        if (dtcList.isEmpty()) return@runCatching frame
        frame.put("dtc", dtcList.first())
        for (spec in specs) {
            if (cancelled) break
            if (spec.key !in FREEZE_FRAME_KEYS) continue
            val pidHex = spec.cmd.substring(2)
            val cmd = "02${pidHex}00"
            val hdr = "42${pidHex}00"
            val raw = sendCmdSafe(out, inp, cmd, 650)
            val bytes = extractDataBytes(raw, hdr, spec.bytes) ?: continue
            val v = runCatching { spec.calc(bytes) }.getOrNull() ?: continue
            if (isPlausible(spec.key, v)) {
                frame.put(spec.key, round2(v))
            }
        }
        if (supported.isEmpty() || 0x22 in supported) {
            if (!frame.has("rail_press") && !cancelled) {
                val raw = sendCmdSafe(out, inp, "022200", 650)
                val bytes = extractDataBytes(raw, "422200", 2)
                val v = bytes?.let { runCatching { railFallbackSpec.calc(it) }.getOrNull() }
                if (v != null && isPlausible("rail_press", v)) {
                    frame.put("rail_press", round2(v))
                }
            }
        }
        frame
    }.getOrDefault(JSONObject())

    private fun parseFreezeDtc(raw: String): List<String> {
        val hex = stripIsoTpPayload(raw)
        val idx = hex.indexOf("420200")
        if (idx == -1) return emptyList()
        val body = hex.substring(idx + 6)
        if (body.length < 4) return emptyList()
        val word = body.substring(0, 4)
        val decoded = decodeDtcWord(word) ?: return emptyList()
        return listOf(decoded)
    }

    private fun buildSnapshotJson(
        out: OutputStream,
        inp: InputStream,
        carLabel: String,
        mode: String,
        durationSec: Int,
        keys: List<String>,
        fuelType: String,
        supported: Set<Int>,
        readDtcs: Boolean,
        isCrank: Boolean,
        priorityKeys: List<String> = emptyList(),
        onExtended: ((Int) -> Unit)? = null
    ): ScanResult {
        val baseSpecs = selectSpecs(keys, fuelType, supported)
        val selectedSpecs = if (priorityKeys.isNotEmpty()) {
            val prioSet = priorityKeys.toSet()
            baseSpecs.sortedBy { if (it.key in prioSet || it.key == "rpm") 0 else 1 }
        } else {
            baseSpecs
        }

        val batteryBefore = if (!cancelled) runCatching { readBatteryVoltage(out, inp) }.getOrNull() else null
        val unsupported = mutableSetOf<String>()
        val samples = mutableMapOf<String, MutableList<Double>>()
        val atMinRpm = mutableMapOf<String, Double>()
        val atMaxRpm = mutableMapOf<String, Double>()
        var minRpm = Double.MAX_VALUE
        var maxRpm = -1.0
        var firstPass = true
        var completedCycles = 0
        var extendedOnce = false
        var interrupted = false
        var consecutiveTimeouts = 0

        val startMs = System.currentTimeMillis()
        var deadline = startMs + durationSec * 1000L

        while (!cancelled && System.currentTimeMillis() < deadline) {
            val cycle = mutableMapOf<String, Double>()
            var anyReadInCycle = false
            for (spec in selectedSpecs) {
                if (cancelled || System.currentTimeMillis() >= deadline) break
                if (spec.key in unsupported) continue
                val v = try {
                    val valOrNull = queryPidWithRailFallback(out, inp, spec, supported)
                    consecutiveTimeouts = 0
                    valOrNull
                } catch (_: IOException) {
                    consecutiveTimeouts += 1
                    if (consecutiveTimeouts >= 4) {
                        interrupted = true
                        break
                    }
                    null
                }
                if (v == null) {
                    if (firstPass && consecutiveTimeouts == 0) unsupported.add(spec.key)
                    continue
                }
                anyReadInCycle = true
                samples.getOrPut(spec.key) { mutableListOf() }.add(v)
                cycle[spec.key] = v
            }
            if (interrupted) break
            firstPass = false
            if (anyReadInCycle) completedCycles += 1
            val rpm = cycle["rpm"]
            if (rpm != null && rpm > 0.0) {
                if (rpm < minRpm) { minRpm = rpm; atMinRpm.clear(); atMinRpm.putAll(cycle) }
                if (rpm > maxRpm) { maxRpm = rpm; atMaxRpm.clear(); atMaxRpm.putAll(cycle) }
            }
            if (!extendedOnce && !isCrank && durationSec >= 10 &&
                System.currentTimeMillis() >= deadline && completedCycles in 1..2 && samples.isNotEmpty()
            ) {
                extendedOnce = true
                deadline += 10_000L
                onExtended?.invoke(10)
            }
        }

        if (cancelled) interrupted = true
        val elapsedSec = ((System.currentTimeMillis() - startMs) / 1000L).toInt().coerceAtLeast(1)

        val batteryAfter = if (!interrupted && !cancelled) runCatching { readBatteryVoltage(out, inp) }.getOrNull() else null
        val batteryDisplay = batteryAfter ?: batteryBefore

        val metrics = JSONArray()
        for (spec in selectedSpecs) {
            val list = samples[spec.key] ?: continue
            if (list.isEmpty()) continue
            val minV = list.min()
            val maxV = list.max()
            metrics.put(
                JSONObject()
                    .put("pid", spec.key)
                    .put("label", spec.label)
                    .put("n", list.size)
                    .put("min", round2(minV))
                    .put("max", round2(maxV))
                    .put("avg", round2(list.average()))
                    .put("span", round2(maxV - minV))
                    .put("unit", spec.unit)
            )
        }

        val root = JSONObject()
            .put("mode", mode)
            .put("window_sec", if (extendedOnce) durationSec + 10 else durationSec)
            .put("elapsed_sec", elapsedSec)
            .put("cycles", completedCycles)
            .put("metrics", metrics)
        if (carLabel.isNotBlank()) root.put("car", carLabel)
        if (batteryDisplay != null) root.put("battery", "${round2(batteryDisplay)} В")
        if (isCrank && batteryBefore != null) root.put("battery_before", "${round2(batteryBefore)} В")
        if (isCrank && batteryAfter != null) root.put("battery_after", "${round2(batteryAfter)} В")
        if (isCrank && interrupted) root.put("crank_note", "Связь прервалась при прокрутке стартером (возможна сильная просадка АКБ/массы)")

        // При прокрутке стартером (просадка АКБ) отключаем 0902 и 0151
        if (!isCrank && !interrupted && !cancelled) {
            readVinSafe(out, inp)?.let { root.put("vin", it) }
            detectFuelFromEcuSafe(out, inp, samples.mapValues { it.value.average() }, allow0151 = true)?.let {
                root.put("ecu_detected_fuel", it)
            }
        } else if (!isCrank) {
            detectFuelIndirect(samples.mapValues { it.value.average() })?.let {
                root.put("ecu_detected_fuel", it)
            }
        }

        if (isCrank) {
            val minV = samples["ctrl_mod_v"]?.minOrNull() ?: listOfNotNull(batteryBefore, batteryAfter).minOrNull()
            if (minV != null) root.put("min_crank_v", round2(minV))
            samples["rpm"]?.maxOrNull()?.let { root.put("max_crank_rpm", it.toInt()) }
        }

        if (atMinRpm.isNotEmpty() && maxRpm - minRpm >= 50.0) {
            root.put("at_rpm_min", JSONObject(atMinRpm.mapValues { round2(it.value) }))
            root.put("at_rpm_max", JSONObject(atMaxRpm.mapValues { round2(it.value) }))
        }

        if (readDtcs && !interrupted && !cancelled) {
            val stored = parseDtcs(sendCmdSafe(out, inp, "03", 2500), 0x43, lastIsCanProtocol)
            val pending = parseDtcs(sendCmdSafe(out, inp, "07", 2500), 0x47, lastIsCanProtocol)
            root.put("stored_dtc", JSONArray(stored))
            root.put("pending_dtc", JSONArray(pending))
            val ff = readFreezeFrameSafe(out, inp, selectedSpecs, supported)
            if (ff.length() > 0) root.put("freeze_frame", ff)
        }

        val capturedKeys = samples.keys.toSet()
        val completenessPct = calcCompletenessPct(
            isCrank = isCrank,
            mode = mode,
            durationSec = durationSec,
            elapsedSec = elapsedSec,
            completedCycles = completedCycles,
            capturedKeys = capturedKeys,
            interrupted = interrupted
        )

        return ScanResult(
            snapshot = root,
            completenessPct = completenessPct,
            completedCycles = completedCycles,
            interrupted = interrupted,
            capturedKeys = capturedKeys
        )
    }

    private fun calcCompletenessPct(
        isCrank: Boolean,
        mode: String,
        durationSec: Int,
        elapsedSec: Int,
        completedCycles: Int,
        capturedKeys: Set<String>,
        interrupted: Boolean
    ): Int {
        if (capturedKeys.isEmpty()) return 0
        if (mode == "no_start_ignition") {
            return (capturedKeys.size * 100 / 4).coerceIn(0, 100)
        }
        if (isCrank) {
            val hasRpm = "rpm" in capturedKeys
            val base = if (hasRpm) 60 else 30
            return (base + capturedKeys.size * 15).coerceIn(0, if (interrupted) 85 else 100)
        }
        val keyScore = (capturedKeys.size * 100 / 4).coerceIn(0, 100)
        val timeRatio = (elapsedSec * 100 / durationSec.coerceAtLeast(1)).coerceIn(0, 100)
        val cycleScore = (completedCycles * 100 / 3).coerceIn(0, 100)
        val coverage = maxOf(timeRatio, cycleScore)
        val combined = (keyScore * 4 + coverage * 6) / 10
        return if (interrupted && coverage < 85) combined.coerceAtMost(85) else combined.coerceIn(0, 100)
    }

    private fun initElm(out: OutputStream, inp: InputStream) {
        sendCmdSafe(out, inp, "ATZ", 1800)
        sendCmdSafe(out, inp, "ATE0", 800)
        sendCmdSafe(out, inp, "ATL0", 600)
        sendCmdSafe(out, inp, "ATS0", 600)
        sendCmdSafe(out, inp, "ATH0", 600)
        sendCmdSafe(out, inp, "ATAT1", 600)
        sendCmdSafe(out, inp, "ATSP0", 1200)
    }

    private fun queryPid(out: OutputStream, inp: InputStream, spec: PidSpec): Double? {
        val raw = sendCmd(out, inp, spec.cmd, 1200, allowEmpty = true)
        if (raw.isBlank()) return null
        val upper = raw.uppercase(Locale.US)
        if ("NO DATA" in upper || "ERROR" in upper || "STOPPED" in upper || "UNABLE" in upper) return null
        val expectedHeader = "41" + spec.cmd.substring(2)
        val bytes = extractDataBytes(raw, expectedHeader, spec.bytes) ?: return null
        val v = runCatching { spec.calc(bytes) }.getOrNull() ?: return null
        return if (isPlausible(spec.key, v)) v else null
    }

    private fun isPlausible(key: String, v: Double): Boolean {
        if (!v.isFinite()) return false
        return when (key) {
            "rpm" -> v in 0.0..15000.0
            "coolant" -> v in -45.0..160.0
            "iat" -> v in -50.0..150.0
            "load", "throttle", "fuel_lvl" -> v in 0.0..100.0
            "ctrl_mod_v" -> v in 0.0..25.0
            "speed" -> v in 0.0..350.0
            "map", "baro" -> v in 0.0..5.0
            "maf" -> v in 0.0..600.0
            "stft_b1", "ltft_b1", "stft_b2", "ltft_b2" -> v in -100.0..100.0
            "timing" -> v in -64.0..64.0
            "rail_press" -> v in 0.0..3000.0
            "fuel_press" -> v in 0.0..20.0
            else -> true
        }
    }

    private fun stripIsoTpPayload(raw: String): String {
        val sb = StringBuilder()
        val lines = raw.uppercase(Locale.US).split(Regex("[\r\n]+"))
        for (orig in lines) {
            var line = orig.replace(">", "").trim()
            if (line.isEmpty()) continue
            if ("SEARCHING" in line || "BUS INIT" in line || "NO DATA" in line ||
                "UNABLE" in line || "CAN ERROR" in line || "FB ERROR" in line ||
                "STOPPED" in line || line == "OK" || line == "?" || line == "ERROR"
            ) {
                continue
            }
            line = CAN_HDR_REGEX.replace(line, "").trim()
            val noSpaces = line.replace(" ", "")
            if (ISOTP_LEN_LINE_REGEX.matches(noSpaces)) continue
            line = ISOTP_PREFIX_REGEX.replace(line, "").trim()
            val hexOnly = NON_HEX_REGEX.replace(line, "")
            if (hexOnly.isNotEmpty()) sb.append(hexOnly)
        }
        return sb.toString()
    }

    private fun extractDataBytes(raw: String, header: String, count: Int): List<Int>? {
        val clean = stripIsoTpPayload(raw)
        val idx = clean.indexOf(header)
        if (idx == -1) return null
        val start = idx + header.length
        if (clean.length < start + count * 2) return null
        return (0 until count).mapNotNull { i ->
            clean.substring(start + i * 2, start + i * 2 + 2).toIntOrNull(16)
        }.takeIf { it.size == count }
    }

    private fun parseDtcs(raw: String, modeByte: Int, isCan: Boolean): List<String> {
        val clean = stripIsoTpPayload(raw)
        val tag = String.format(Locale.US, "%02X", modeByte)
        val idx = clean.indexOf(tag)
        if (idx == -1) return emptyList()
        var start = idx + 2
        // На CAN (ISO 15765-4) сразу после 43/47 идёт 1 байт счётчика ошибок
        if (isCan) {
            if (start + 2 > clean.length) return emptyList()
            start += 2
        }
        val body = clean.substring(start)
        val out = mutableListOf<String>()
        var pos = 0
        while (pos + 4 <= body.length) {
            val word = body.substring(pos, pos + 4)
            pos += 4
            decodeDtcWord(word)?.let { out.add(it) }
        }
        return out.distinct()
    }

    private fun decodeDtcWord(word: String): String? {
        if (word.length != 4 || word == "0000") return null
        val letters = charArrayOf('P', 'C', 'B', 'U')
        val first = word[0].digitToIntOrNull(16) ?: return null
        val sys = letters[(first shr 2) and 0x03]
        val d1 = first and 0x03
        return "$sys$d1${word.substring(1)}"
    }

    private fun sendCmdSafe(out: OutputStream, inp: InputStream, cmd: String, timeoutMs: Int): String =
        runCatching { sendCmd(out, inp, cmd, timeoutMs, allowEmpty = true) }.getOrDefault("")

    private fun sendCmd(
        out: OutputStream,
        inp: InputStream,
        cmd: String,
        timeoutMs: Int,
        allowEmpty: Boolean = false
    ): String {
        if (cancelled) throw IOException("Опрос прерван пользователем")
        while (inp.available() > 0) inp.read()
        out.write((cmd + "\r").toByteArray(Charsets.US_ASCII))
        out.flush()
        val sb = StringBuilder()
        val buf = ByteArray(128)
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!cancelled && System.currentTimeMillis() < deadline) {
            if (inp.available() > 0) {
                val n = inp.read(buf)
                if (n > 0) {
                    sb.append(String(buf, 0, n, Charsets.US_ASCII))
                    val text = sb.toString()
                    if ('>' in text) break
                    val up = text.uppercase(Locale.US)
                    if (text.contains('\r') || text.contains('\n')) {
                        if ("NO DATA" in up || "STOPPED" in up || "CAN ERROR" in up ||
                            "FB ERROR" in up || "ERROR" in up || up.trim() == "?"
                        ) {
                            break
                        }
                    }
                }
            } else {
                Thread.sleep(20)
            }
        }
        val resp = sb.toString()
        recordLog("> $cmd | ${resp.replace(Regex("[\r\n]+"), " ").replace(">", "").trim()}")
        if (cancelled) throw IOException("Опрос прерван пользователем")
        if (sb.isEmpty() && !allowEmpty) throw IOException("Таймаут ответа от адаптера на команду $cmd")
        if (sb.isEmpty() && allowEmpty) throw IOException("Таймаут ответа от адаптера на команду $cmd")
        // Пауза 25 мс после '>' для стабильности на K-Line и блоках с медленным буфером
        Thread.sleep(25)
        return resp
    }

    private fun formatNum(key: String, v: Double): String =
        if (key == "rpm" || key == "speed") v.toInt().toString()
        else String.format(Locale.US, "%.2f", v).trimEnd('0').trimEnd('.')

    private fun round2(v: Double): Double =
        if (!v.isFinite()) 0.0 else kotlin.math.round(v * 100.0) / 100.0
}
