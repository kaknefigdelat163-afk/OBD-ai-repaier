package ru.obdai.scanner
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import kotlinx.coroutines.Dispatchers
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
class Elm327Engine(private val device: BluetoothDevice) {
    private val sppUuid = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
    private data class PidSpec(
        val key: String,
        val cmd: String,
        val label: String,
        val unit: String,
        val bytes: Int,
        val calc: (List<Int>) -> Double
    )
    private val pids = listOf(
        PidSpec("rpm", "010C", "Обороты двигателя", "об/мин", 2) { ((it[0] * 256) + it[1]) / 4.0 },
        PidSpec("coolant", "0105", "Температура ОЖ", "°C", 1) { it[0] - 40.0 },
        PidSpec("load", "0104", "Расчётная нагрузка", "%", 1) { it[0] * 100.0 / 255.0 },
        PidSpec("ctrl_mod_v", "0142", "Напряжение модуля ЭБУ", "В", 2) { ((it[0] * 256) + it[1]) / 1000.0 },
        PidSpec("stft_b1", "0106", "Краткосроч. коррекция Б1", "%", 1) { (it[0] - 128) * 100.0 / 128.0 },
        PidSpec("ltft_b1", "0107", "Долгосроч. коррекция Б1", "%", 1) { (it[0] - 128) * 100.0 / 128.0 },
        PidSpec("stft_b2", "0108", "Краткосроч. коррекция Б2", "%", 1) { (it[0] - 128) * 100.0 / 128.0 },
        PidSpec("ltft_b2", "0109", "Долгосроч. коррекция Б2", "%", 1) { (it[0] - 128) * 100.0 / 128.0 },
        PidSpec("map", "010B", "Давление во впуске MAP", "бар", 1) { it[0] / 100.0 },
        PidSpec("baro", "0133", "Барометр. давление", "бар", 1) { it[0] / 100.0 },
        PidSpec("maf", "0110", "Расход воздуха MAF", "г/с", 2) { ((it[0] * 256) + it[1]) / 100.0 },
        PidSpec("rail_press", "0123", "Давление в топливной рампе", "бар", 2) { (((it[0] * 256) + it[1]) * 10.0) / 100.0 },
        PidSpec("fuel_press", "010A", "Давление топлива (низк.)", "бар", 1) { (it[0] * 3.0) / 100.0 },
        PidSpec("throttle", "0111", "Положение дросселя", "%", 1) { it[0] * 100.0 / 255.0 },
        PidSpec("timing", "010E", "Угол зажигания", "°", 1) { (it[0] / 2.0) - 64.0 },
        PidSpec("iat", "010F", "Температура воздуха на впуске", "°C", 1) { it[0] - 40.0 },
        PidSpec("fuel_lvl", "012F", "Уровень топлива", "%", 1) { it[0] * 100.0 / 255.0 },
        PidSpec("speed", "010D", "Скорость автомобиля", "км/ч", 1) { it[0].toDouble() }
    )
    @SuppressLint("MissingPermission")
    suspend fun pingAdapter(): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val sock = device.createRfcommSocketToServiceRecord(sppUuid)
            sock.connect()
            sock.use {
                val resp = sendCmd(it.outputStream, it.inputStream, "ATI", 1500)
                resp.contains("ELM", ignoreCase = true) || resp.contains("OBD", ignoreCase = true) || resp.contains("OK", ignoreCase = true)
            }
        }.getOrDefault(false)
    }
    @SuppressLint("MissingPermission")
    suspend fun readCurrentRpm(): Double? = withContext(Dispatchers.IO) {
        val sock = device.createRfcommSocketToServiceRecord(sppUuid)
        sock.connect()
        sock.use {
            val out = it.outputStream
            val inp = it.inputStream
            initElm(out, inp)
            verifyEcuLink(out, inp)
            val rpmSpec = pids.first { p -> p.key == "rpm" }
            queryPid(out, inp, rpmSpec)
        }
    }
    @SuppressLint("MissingPermission")
    suspend fun readLiveTable(): LiveTableResult = withContext(Dispatchers.IO) {
        val sock = device.createRfcommSocketToServiceRecord(sppUuid)
        sock.connect()
        sock.use {
            val out = it.outputStream
            val inp = it.inputStream
            initElm(out, inp)
            verifyEcuLink(out, inp)
            val rows = mutableListOf<LivePidRow>()
            val numeric = mutableMapOf<String, Double>()
            for (spec in pids) {
                val v = queryPid(out, inp, spec)
                if (v != null) {
                    numeric[spec.key] = v
                    val formatted = if (spec.key == "rpm" || spec.key == "speed") {
                        v.toInt().toString()
                    } else {
                        String.format(Locale.US, "%.2f", v).trimEnd('0').trimEnd('.')
                    }
                    rows.add(LivePidRow(spec.key, spec.label, formatted, spec.unit))
                }
            }
            val fuel = detectFuelFromEcu(out, inp, numeric)
            LiveTableResult(rows, fuel)
        }
    }
    @SuppressLint("MissingPermission")
    suspend fun readDtcLists(): Pair<List<String>, List<String>> = withContext(Dispatchers.IO) {
        val sock = device.createRfcommSocketToServiceRecord(sppUuid)
        sock.connect()
        sock.use {
            val out = it.outputStream
            val inp = it.inputStream
            initElm(out, inp)
            verifyEcuLink(out, inp)
            val stored = parseDtcs(sendCmd(out, inp, "03", 3000), 0x43)
            val pending = parseDtcs(sendCmd(out, inp, "07", 3000), 0x47)
            stored to pending
        }
    }
    @SuppressLint("MissingPermission")
    suspend fun clearDtcs(): Unit = withContext(Dispatchers.IO) {
        val sock = device.createRfcommSocketToServiceRecord(sppUuid)
        sock.connect()
        sock.use {
            val out = it.outputStream
            val inp = it.inputStream
            initElm(out, inp)
            verifyEcuLink(out, inp)
            sendCmd(out, inp, "04", 3000)
        }
    }
    @SuppressLint("MissingPermission")
    suspend fun scanIgnitionOnly(carLabel: String): JSONObject = withContext(Dispatchers.IO) {
        val sock = device.createRfcommSocketToServiceRecord(sppUuid)
        sock.connect()
        sock.use {
            val out = it.outputStream
            val inp = it.inputStream
            initElm(out, inp)
            verifyEcuLink(out, inp)
            buildSnapshotJson(out, inp, carLabel, 3, pids.map { it.key })
        }
    }
    @SuppressLint("MissingPermission")
    suspend fun scanCranking(durationSec: Int): JSONObject = withContext(Dispatchers.IO) {
        val sock = device.createRfcommSocketToServiceRecord(sppUuid)
        sock.connect()
        sock.use {
            val out = it.outputStream
            val inp = it.inputStream
            initElm(out, inp)
            verifyEcuLink(out, inp)
            val keys = listOf("rpm", "ctrl_mod_v", "rail_press", "fuel_press", "map", "maf", "coolant")
            buildSnapshotJson(out, inp, "", durationSec, keys, readDtcs = false, isCrank = true)
        }
    }
    @SuppressLint("MissingPermission")
    suspend fun scanSnapshot(carLabel: String, durationSec: Int, focusLoad: Boolean): JSONObject = withContext(Dispatchers.IO) {
        val sock = device.createRfcommSocketToServiceRecord(sppUuid)
        sock.connect()
        sock.use {
            val out = it.outputStream
            val inp = it.inputStream
            initElm(out, inp)
            verifyEcuLink(out, inp)
            val keys = if (focusLoad) {
                listOf("rpm", "load", "map", "maf", "rail_press", "fuel_press", "stft_b1", "ltft_b1", "throttle", "timing", "coolant", "ctrl_mod_v", "speed")
            } else {
                pids.map { it.key }
            }
            buildSnapshotJson(out, inp, carLabel, durationSec, keys)
        }
    }
    @SuppressLint("MissingPermission")
    suspend fun scanSelectedPids(carLabel: String, requestedKeys: List<String>, durationSec: Int): JSONObject = withContext(Dispatchers.IO) {
        val sock = device.createRfcommSocketToServiceRecord(sppUuid)
        sock.connect()
        sock.use {
            val out = it.outputStream
            val inp = it.inputStream
            initElm(out, inp)
            verifyEcuLink(out, inp)
            val keys = if (requestedKeys.isEmpty()) pids.map { it.key } else (requestedKeys + "rpm").distinct()
            buildSnapshotJson(out, inp, carLabel, durationSec, keys)
        }
    }
    private fun verifyEcuLink(out: OutputStream, inp: InputStream) {
        val raw = sendCmd(out, inp, "0100", 3500)
        val clean = raw.uppercase(Locale.US)
        if ("UNABLE TO CONNECT" in clean || "CAN ERROR" in clean || "BUS INIT" in clean) {
            throw EcuUnreachableException()
        }
        val hex = clean.replace(Regex("[^0-9A-F]"), "")
        if ("4100" !in hex && ("NO DATA" in clean || "ERROR" in clean || hex.length < 4)) {
            throw EcuUnreachableException()
        }
    }
    private fun readVin(out: OutputStream, inp: InputStream): String? {
        val raw = sendCmd(out, inp, "0902", 2000)
        val clean = raw.uppercase(Locale.US).replace(Regex("[^0-9A-F]"), "")
        val idx = clean.indexOf("4902")
        if (idx == -1) return null
        val tail = clean.substring(idx + 6)
        val chars = StringBuilder()
        var pos = 0
        while (pos + 2 <= tail.length) {
            val b = tail.substring(pos, pos + 2).toIntOrNull(16) ?: break
            pos += 2
            if (b in 0x30..0x39 || b in 0x41..0x5A) chars.append(b.toChar())
        }
        val vin = chars.toString().filter { it !in "IOQ" }
        return if (vin.length == 17) vin else null
    }
    private fun detectFuelFromEcu(out: OutputStream, inp: InputStream, numeric: Map<String, Double>): String? {
        val raw51 = sendCmd(out, inp, "0151", 1500)
        val bytes51 = extractDataBytes(raw51, "4151", 1)
        if (bytes51 != null) {
            return when (bytes51[0]) {
                1, 2, 3 -> "Бензин"
                4 -> "Дизель"
                5, 6 -> "Газ / ГБО"
                8, 11, 12, 13, 14, 15, 16 -> "Гибрид"
                else -> null
            }
        }
        val hasSparkOrTrim = "timing" in numeric || "stft_b1" in numeric || "ltft_b1" in numeric
        if (hasSparkOrTrim) return "Бензин"
        val rail = numeric["rail_press"] ?: 0.0
        if ("timing" !in numeric && rail > 140.0) return "Дизель"
        return null
    }
    private fun buildSnapshotJson(
        out: OutputStream,
        inp: InputStream,
        carLabel: String,
        durationSec: Int,
        keys: List<String>,
        readDtcs: Boolean = true,
        isCrank: Boolean = false
    ): JSONObject {
        val selectedSpecs = pids.filter { it.key in keys }
        val unsupported = mutableSetOf<String>()
        val samples = mutableMapOf<String, MutableList<Double>>()
        val atMinRpm = mutableMapOf<String, Double>()
        val atMaxRpm = mutableMapOf<String, Double>()
        var minRpm = Double.MAX_VALUE
        var maxRpm = -1.0
        var firstPass = true
        val deadline = System.currentTimeMillis() + durationSec * 1000L
        do {
            val cycle = mutableMapOf<String, Double>()
            for (spec in selectedSpecs) {
                if (spec.key in unsupported) continue
                val v = queryPid(out, inp, spec)
                if (v == null) {
                    if (firstPass) unsupported.add(spec.key)
                    continue
                }
                samples.getOrPut(spec.key) { mutableListOf() }.add(v)
                cycle[spec.key] = v
            }
            firstPass = false
            val rpm = cycle["rpm"]
            if (rpm != null && rpm > 0) {
                if (rpm < minRpm) { minRpm = rpm; atMinRpm.clear(); atMinRpm.putAll(cycle) }
                if (rpm > maxRpm) { maxRpm = rpm; atMaxRpm.clear(); atMaxRpm.putAll(cycle) }
            }
        } while (System.currentTimeMillis() < deadline)
        val metrics = JSONArray()
        for (spec in selectedSpecs) {
            val list = samples[spec.key] ?: continue
            if (list.isEmpty()) continue
            metrics.put(
                JSONObject()
                    .put("pid", spec.key)
                    .put("label", spec.label)
                    .put("min", round2(list.min()))
                    .put("max", round2(list.max()))
                    .put("avg", round2(list.average()))
                    .put("unit", spec.unit)
            )
        }
        val root = JSONObject()
            .put("window_sec", durationSec)
            .put("metrics", metrics)
        if (carLabel.isNotBlank()) root.put("car", carLabel)
        readVin(out, inp)?.let { root.put("vin", it) }
        detectFuelFromEcu(out, inp, samples.mapValues { it.value.average() })?.let {
            root.put("ecu_detected_fuel", it)
        }
        if (isCrank) {
            samples["ctrl_mod_v"]?.minOrNull()?.let { root.put("min_crank_v", round2(it)) }
            samples["rpm"]?.maxOrNull()?.let { root.put("max_crank_rpm", it.toInt()) }
        }
        if (atMinRpm.isNotEmpty() && maxRpm - minRpm >= 250.0) {
            root.put("at_rpm_min", JSONObject(atMinRpm.mapValues { round2(it.value) }))
            root.put("at_rpm_max", JSONObject(atMaxRpm.mapValues { round2(it.value) }))
        }
        if (readDtcs) {
            val stored = parseDtcs(sendCmd(out, inp, "03", 2500), 0x43)
            val pending = parseDtcs(sendCmd(out, inp, "07", 2500), 0x47)
            root.put("stored_dtc", JSONArray(stored))
            root.put("pending_dtc", JSONArray(pending))
        }
        return root
    }
    private fun initElm(out: OutputStream, inp: InputStream) {
        sendCmd(out, inp, "ATZ", 1500)
        sendCmd(out, inp, "ATE0", 800)
        sendCmd(out, inp, "ATL0", 800)
        sendCmd(out, inp, "ATS0", 800)
        sendCmd(out, inp, "ATH0", 800)
        sendCmd(out, inp, "ATSP0", 1200)
    }
    private fun queryPid(out: OutputStream, inp: InputStream, spec: PidSpec): Double? {
        val raw = sendCmd(out, inp, spec.cmd, 1200)
        val expectedHeader = "41" + spec.cmd.substring(2)
        val bytes = extractDataBytes(raw, expectedHeader, spec.bytes) ?: return null
        return spec.calc(bytes)
    }
    private fun extractDataBytes(raw: String, header: String, count: Int): List<Int>? {
        val clean = raw.uppercase(Locale.US).replace(Regex("[^0-9A-F]"), "")
        val idx = clean.indexOf(header)
        if (idx == -1) return null
        val start = idx + header.length
        if (clean.length < start + count * 2) return null
        return (0 until count).mapNotNull { i ->
            clean.substring(start + i * 2, start + i * 2 + 2).toIntOrNull(16)
        }.takeIf { it.size == count }
    }
    private fun parseDtcs(raw: String, modeByte: Int): List<String> {
        val clean = raw.uppercase(Locale.US).replace(Regex("[^0-9A-F]"), "")
        val tag = String.format(Locale.US, "%02X", modeByte)
        val idx = clean.indexOf(tag)
        if (idx == -1) return emptyList()
        val body = clean.substring(idx + 2)
        val letters = charArrayOf('P', 'C', 'B', 'U')
        val out = mutableListOf<String>()
        var pos = 0
        while (pos + 4 <= body.length) {
            val word = body.substring(pos, pos + 4)
            pos += 4
            if (word == "0000") continue
            val first = word[0].digitToIntOrNull(16) ?: continue
            val sys = letters[(first shr 2) and 0x03]
            val d1 = first and 0x03
            out.add("$sys$d1${word.substring(1)}")
        }
        return out.distinct()
    }
    private fun sendCmd(out: OutputStream, inp: InputStream, cmd: String, timeoutMs: Int): String {
        while (inp.available() > 0) inp.read()
        out.write((cmd + "\r").toByteArray(Charsets.US_ASCII))
        out.flush()
        val sb = StringBuilder()
        val buf = ByteArray(128)
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (inp.available() > 0) {
                val n = inp.read(buf)
                if (n > 0) {
                    sb.append(String(buf, 0, n, Charsets.US_ASCII))
                    if (sb.indexOf(">") != -1) break
                }
            } else {
                Thread.sleep(20)
            }
        }
        if (sb.isEmpty()) throw IOException("Таймаут ответа от адаптера на команду $cmd")
        return sb.toString()
    }
    private fun round2(v: Double): Double = kotlin.math.round(v * 100.0) / 100.0
}
