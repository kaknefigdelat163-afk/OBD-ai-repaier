package ru.obdai.scanner
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.InputStream
import java.io.OutputStream
import java.util.Locale
import java.util.UUID
data class PidDef(
    val pid: Int,
    val name: String,
    val unit: String,
    val parse: (List<Int>) -> Double
)
data class OemDidDef(
    val name: String,
    val cmd: String,
    val expectedPrefix: String
)
object ObdCatalog {
    val core = listOf(
        PidDef(0x04, "load", "%") { b -> b[0] * 100.0 / 255.0 },
        PidDef(0x05, "coolant", "C") { b -> b[0] - 40.0 },
        PidDef(0x06, "stft_b1", "%") { b -> (b[0] - 128) * 100.0 / 128.0 },
        PidDef(0x07, "ltft_b1", "%") { b -> (b[0] - 128) * 100.0 / 128.0 },
        PidDef(0x08, "stft_b2", "%") { b -> (b[0] - 128) * 100.0 / 128.0 },
        PidDef(0x09, "ltft_b2", "%") { b -> (b[0] - 128) * 100.0 / 128.0 },
        PidDef(0x0A, "fuel_press", "kPa") { b -> b[0] * 3.0 },
        PidDef(0x0B, "map", "kPa") { b -> b[0].toDouble() },
        PidDef(0x0C, "rpm", "rpm") { b -> (b[0] * 256 + b[1]) / 4.0 },
        PidDef(0x0D, "speed", "km/h") { b -> b[0].toDouble() },
        PidDef(0x0E, "timing", "deg") { b -> b[0] / 2.0 - 64.0 },
        PidDef(0x0F, "iat", "C") { b -> b[0] - 40.0 },
        PidDef(0x10, "maf", "g/s") { b -> (b[0] * 256 + b[1]) / 100.0 },
        PidDef(0x11, "throttle", "%") { b -> b[0] * 100.0 / 255.0 },
        PidDef(0x23, "rail_press", "kPa") { b -> (b[0] * 256 + b[1]) * 10.0 },
        PidDef(0x2F, "fuel_lvl", "%") { b -> b[0] * 100.0 / 255.0 },
        PidDef(0x33, "baro", "kPa") { b -> b[0].toDouble() },
        PidDef(0x42, "ctrl_mod_v", "V") { b -> (b[0] * 256 + b[1]) / 1000.0 }
    )
    val loadFastPidNames = setOf("rpm", "load", "map", "maf", "throttle", "rail_press", "stft_b1", "stft_b2")
    val crankPidIds = setOf(0x0C, 0x23, 0x0A, 0x11)
    val oemCamDids: List<OemDidDef> = emptyList()
    fun isCamOrCrankDtc(code: String): Boolean {
        val prefixes = listOf("P0016", "P0017", "P0018", "P0019", "P033", "P034", "P036", "P039")
        return prefixes.any { code.startsWith(it) }
    }
}
class Elm327Engine(private val device: BluetoothDevice) {
    private val sppUuid: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
    private var socket: BluetoothSocket? = null
    private lateinit var input: InputStream
    private lateinit var output: OutputStream
    @SuppressLint("MissingPermission")
    suspend fun pingAdapter(): Boolean = withContext(Dispatchers.IO) {
        withTimeoutOrNull(4_000L) {
            runCatching {
                val s = device.createRfcommSocketToServiceRecord(sppUuid)
                s.connect(); socket = s; input = s.inputStream; output = s.outputStream
                val resp = sendCmd("ATI", 1_500L)
                resp.contains("ELM") || resp.contains("OBD") || resp.isNotEmpty()
            }.getOrDefault(false)
        }.also { runCatching { socket?.close() } } ?: false
    }
    @SuppressLint("MissingPermission")
    suspend fun scanSnapshot(
        carInfo: String,
        durationSec: Int = 15,
        focusLoad: Boolean = false
    ): JSONObject = withContext(Dispatchers.IO) {
        try {
            openAndInit()
            val battery = sendCmd("ATRV")
            val supported = discoverSupportedPids()
            val available = ObdCatalog.core.filter { supported.isEmpty() || it.pid in supported }
            val activePids = if (focusLoad) {
                available.filter { it.name in ObdCatalog.loadFastPidNames }.ifEmpty { available }
            } else available
            val storedDtc = readDtc("03", "43")
            val pendingDtc = readDtc("07", "47")
            val freezeFrame = readFreezeFrame(available)
            val rec = recordWindow(activePids, durationSec)
            JSONObject()
                .put("car", carInfo)
                .put("mode", if (focusLoad) "running_load" else "running")
                .put("battery", battery)
                .put("window_sec", durationSec)
                .put("dtc_stored", JSONArray(storedDtc))
                .put("dtc_pending", JSONArray(pendingDtc))
                .put("freeze_frame", freezeFrame)
                .put("metrics", rec.first)
                .apply {
                    rec.second?.let { put("at_rpm_min", it) }
                    rec.third?.let { put("at_rpm_max", it) }
                }
        } finally { runCatching { socket?.close() } }
    }
    @SuppressLint("MissingPermission")
    suspend fun scanSelectedPids(
        carInfo: String,
        pidNames: List<String>,
        durationSec: Int
    ): JSONObject = withContext(Dispatchers.IO) {
        try {
            openAndInit()
            val battery = sendCmd("ATRV")
            val wanted = pidNames.toSet()
            val chosen = ObdCatalog.core.filter { it.name in wanted }.ifEmpty { ObdCatalog.core }
            val rec = recordWindow(chosen, durationSec)
            JSONObject()
                .put("car", carInfo)
                .put("mode", "targeted_step")
                .put("battery", battery)
                .put("window_sec", durationSec)
                .put("metrics", rec.first)
                .apply {
                    rec.second?.let { put("at_rpm_min", it) }
                    rec.third?.let { put("at_rpm_max", it) }
                }
        } finally { runCatching { socket?.close() } }
    }
    @SuppressLint("MissingPermission")
    suspend fun scanIgnitionOnly(carInfo: String): JSONObject = withContext(Dispatchers.IO) {
        try {
            openAndInit()
            val battery = sendCmd("ATRV")
            val supported = discoverSupportedPids()
            val activePids = ObdCatalog.core.filter { supported.isEmpty() || it.pid in supported }
            val staticSensors = JSONObject()
            for (def in activePids) readPid(def)?.let { staticSensors.put(def.name, fmt(it)) }
            JSONObject()
                .put("car", carInfo).put("mode", "no_start_ignition").put("battery_key_on", battery)
                .put("supported_crank_pids", JSONArray(activePids.filter { it.pid in ObdCatalog.crankPidIds }.map { it.name }))
                .put("dtc_stored", JSONArray(readDtc("03", "43")))
                .put("dtc_pending", JSONArray(readDtc("07", "47")))
                .put("freeze_frame", readFreezeFrame(activePids))
                .put("sensors_key_on", staticSensors)
        } finally { runCatching { socket?.close() } }
    }
    @SuppressLint("MissingPermission")
    suspend fun scanCranking(durationSec: Int = 5): JSONObject = withContext(Dispatchers.IO) {
        try {
            openAndInit()
            val batteryBefore = sendCmd("ATRV")
            val supported = discoverSupportedPids()
            val crankPids = ObdCatalog.core.filter {
                it.pid in ObdCatalog.crankPidIds && (supported.isEmpty() || it.pid in supported)
            }.ifEmpty { ObdCatalog.core.filter { it.pid == 0x0C } }
            val rec = recordWindow(crankPids, durationSec)
            val camOem = readOemCamDids()
            val batteryAfter = sendCmd("ATRV")
            val storedAfter = readDtc("03", "43")
            val pendingAfter = readDtc("07", "47")
            val camCrankDtc = (storedAfter + pendingAfter).distinct().filter { ObdCatalog.isCamOrCrankDtc(it) }
            JSONObject()
                .put("window_sec", durationSec).put("battery_before", batteryBefore)
                .put("battery_after", batteryAfter).put("metrics", rec.first)
                .put("cam_oem_raw", camOem).put("dtc_stored_after", JSONArray(storedAfter))
                .put("dtc_pending_after", JSONArray(pendingAfter))
                .put("cam_crank_dtc_after", JSONArray(camCrankDtc))
        } finally { runCatching { socket?.close() } }
    }
    @SuppressLint("MissingPermission")
    suspend fun readLiveTable(): List<Triple<String, String, String>> = withContext(Dispatchers.IO) {
        try {
            openAndInit()
            val supported = discoverSupportedPids()
            val list = ObdCatalog.core.filter { supported.isEmpty() || it.pid in supported }
            buildList {
                add(Triple("Напряжение АКБ", sendCmd("ATRV").ifBlank { "—" }, "В"))
                for (def in list) {
                    val v = readPid(def) ?: continue
                    val isPress = def.name == "rail_press" || def.name == "fuel_press"
                    val shown = if (isPress) fmt(v / 100.0) else fmt(v)
                    val unit = if (isPress) "бар" else ruUnit(def.unit)
                    add(Triple(ruPidName(def.name), shown.toString(), unit))
                }
            }
        } finally { runCatching { socket?.close() } }
    }
    @SuppressLint("MissingPermission")
    suspend fun readDtcLists(): Pair<List<String>, List<String>> = withContext(Dispatchers.IO) {
        try {
            openAndInit()
            readDtc("03", "43") to readDtc("07", "47")
        } finally { runCatching { socket?.close() } }
    }
    @SuppressLint("MissingPermission")
    suspend fun clearDtcs(): Boolean = withContext(Dispatchers.IO) {
        try {
            openAndInit()
            val resp = sendCmd("04", 2500L).replace(" ", "")
            resp.contains("44") || resp.contains("OK")
        } finally { runCatching { socket?.close() } }
    }
    @SuppressLint("MissingPermission")
    private suspend fun openAndInit() {
        val s = device.createRfcommSocketToServiceRecord(sppUuid)
        s.connect(); socket = s; input = s.inputStream; output = s.outputStream
        listOf("ATZ", "ATE0", "ATL0", "ATS0", "ATH0", "ATSP0").forEach { sendCmd(it) }
    }
    private suspend fun recordWindow(activePids: List<PidDef>, durationSec: Int): Triple<JSONArray, JSONObject?, JSONObject?> {
        val buckets = activePids.associate { it.name to mutableListOf<Double>() }
        var minRpm = Double.POSITIVE_INFINITY
        var maxRpm = Double.NEGATIVE_INFINITY
        var snapMinRpm: JSONObject? = null
        var snapMaxRpm: JSONObject? = null
        val deadline = System.currentTimeMillis() + durationSec * 1000L
        while (System.currentTimeMillis() < deadline) {
            val cycle = JSONObject()
            var cycleRpm: Double? = null
            for (def in activePids) {
                readPid(def)?.let { v ->
                    buckets.getValue(def.name).add(v)
                    cycle.put(def.name, fmt(v))
                    if (def.name == "rpm") cycleRpm = v
                }
            }
            if (cycleRpm != null) {
                if (cycleRpm!! < minRpm) { minRpm = cycleRpm!!; snapMinRpm = cycle }
                if (cycleRpm!! > maxRpm) { maxRpm = cycleRpm!!; snapMaxRpm = cycle }
            }
            delay(15)
        }
        val metrics = JSONArray()
        for (def in activePids) {
            val vals = buckets.getValue(def.name)
            if (vals.isEmpty()) continue
            val min = vals.min(); val max = vals.max()
            metrics.put(
                JSONObject().put("pid", def.name).put("unit", def.unit).put("n", vals.size)
                    .put("min", fmt(min)).put("max", fmt(max))
                    .put("avg", fmt(vals.average())).put("span", fmt(max - min))
            )
        }
        return Triple(metrics, snapMinRpm, snapMaxRpm)
    }
    private suspend fun readOemCamDids(): JSONObject {
        val out = JSONObject()
        for (did in ObdCatalog.oemCamDids) {
            val raw = sendCmd(did.cmd, 800L).replace(" ", "")
            if (raw.contains("NODATA") || raw.startsWith("7F") || !raw.contains(did.expectedPrefix)) continue
            out.put(did.name, raw.substringAfter(did.expectedPrefix))
        }
        return out
    }
    private suspend fun sendCmd(cmd: String, timeoutMs: Long = 2000L): String =
        withTimeoutOrNull(timeoutMs) {
            withContext(Dispatchers.IO) {
                output.write((cmd + "\r").toByteArray(Charsets.US_ASCII)); output.flush()
                val sb = StringBuilder(); val buf = ByteArray(128)
                while (true) {
                    if (input.available() > 0) {
                        val n = input.read(buf); if (n <= 0) break
                        sb.append(String(buf, 0, n, Charsets.US_ASCII))
                        if (sb.contains('>')) break
                    } else delay(15)
                }
                sb.toString().replace(">", "").replace("\r", "").replace("\n", "").trim().uppercase(Locale.US)
            }
        }.orEmpty()
    private suspend fun discoverSupportedPids(): Set<Int> {
        val result = mutableSetOf<Int>()
        for (base in listOf(0x00, 0x20, 0x40)) {
            val cmd = String.format(Locale.US, "01%02X1", base)
            val prefix = String.format(Locale.US, "41%02X", base)
            val raw = sendCmd(cmd).replace(" ", "")
            val idx = raw.indexOf(prefix); if (idx == -1) continue
            val mask = raw.substring(idx + prefix.length).take(8).toLongOrNull(16) ?: continue
            for (bit in 0 until 32) {
                if ((mask and (1L shl (31 - bit))) != 0L) result.add(base + bit + 1)
            }
        }
        return result
    }
    private suspend fun readFreezeFrame(candidates: List<PidDef>): JSONObject {
        val frame = JSONObject()
        val dtcRaw = sendCmd("0202001", 1200L).replace(" ", "")
        val dtcIdx = dtcRaw.indexOf("420200")
        if (dtcIdx != -1) decodeDtcChunk(dtcRaw.substring(dtcIdx + 6).take(4))?.let { frame.put("dtc", it) }
        for (def in candidates) {
            val cmd = String.format(Locale.US, "02%02X001", def.pid)
            val prefix = String.format(Locale.US, "42%02X00", def.pid)
            val raw = sendCmd(cmd, 1000L).replace(" ", "")
            val idx = raw.indexOf(prefix); if (idx == -1) continue
            val bytes = raw.substring(idx + prefix.length).chunked(2).filter { it.length == 2 }.mapNotNull { it.toIntOrNull(16) }
            if (bytes.isNotEmpty()) runCatching { def.parse(bytes) }.getOrNull()?.let { frame.put(def.name, fmt(it)) }
        }
        return frame
    }
    private suspend fun readPid(def: PidDef): Double? {
        val cmd = String.format(Locale.US, "01%02X1", def.pid)
        val prefix = String.format(Locale.US, "41%02X", def.pid)
        val raw = sendCmd(cmd, 1200L).replace(" ", "")
        val idx = raw.indexOf(prefix); if (idx == -1) return null
        val bytes = raw.substring(idx + prefix.length).chunked(2).filter { it.length == 2 }.mapNotNull { it.toIntOrNull(16) }
        return if (bytes.isEmpty()) null else runCatching { def.parse(bytes) }.getOrNull()
    }
    private suspend fun readDtc(modeCmd: String, header: String): List<String> {
        val raw = sendCmd(modeCmd).replace(" ", "")
        if (raw.contains("NODATA") || !raw.contains(header)) return emptyList()
        return raw.substringAfter(header).chunked(4).mapNotNull { decodeDtcChunk(it) }.distinct()
    }
    private fun decodeDtcChunk(chunk: String): String? {
        if (chunk.length != 4 || chunk == "0000") return null
        val prefixes = arrayOf("P", "C", "B", "U")
        val first = chunk[0].digitToIntOrNull(16) ?: return null
        return "${prefixes[(first shr 2) and 0x03]}${first and 0x03}${chunk.substring(1)}"
    }
    private fun ruPidName(id: String): String = when (id) {
        "load" -> "Расчётная нагрузка"; "coolant" -> "Температура ОЖ"
        "stft_b1" -> "Краткая коррекция Б1"; "ltft_b1" -> "Длинная коррекция Б1"
        "stft_b2" -> "Краткая коррекция Б2"; "ltft_b2" -> "Длинная коррекция Б2"
        "fuel_press" -> "Давление топлива"; "map" -> "Давление во впуске"
        "rpm" -> "Обороты двигателя"; "speed" -> "Скорость"
        "timing" -> "Угол зажигания"; "iat" -> "Температура на впуске"
        "maf" -> "Расход воздуха (MAF)"; "throttle" -> "Положение дросселя"
        "rail_press" -> "Давление в рампе"; "fuel_lvl" -> "Уровень топлива"
        "baro" -> "Атмосферное давление"; "ctrl_mod_v" -> "Напряжение ЭБУ"
        else -> id
    }
    private fun ruUnit(u: String): String = when (u) {
        "C" -> "°C"; "kPa" -> "кПа"; "rpm" -> "об/мин"
        "km/h" -> "км/ч"; "deg" -> "°"; "g/s" -> "г/с"; "V" -> "В"; else -> u
    }
    private fun fmt(v: Double): Double = String.format(Locale.US, "%.2f", v).toDouble()
}
