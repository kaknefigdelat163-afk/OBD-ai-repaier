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

object ObdCatalog {
    val core = listOf(
        PidDef(0x04, "load", "%") { b -> b[0] * 100.0 / 255.0 },
        PidDef(0x05, "coolant", "C") { b -> b[0] - 40.0 },
        PidDef(0x06, "stft_b1", "%") { b -> (b[0] - 128) * 100.0 / 128.0 },
        PidDef(0x07, "ltft_b1", "%") { b -> (b[0] - 128) * 100.0 / 128.0 },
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
        PidDef(0x33, "baro", "kPa") { b -> b[0].toDouble() }
    )
}

class Elm327Engine(private val device: BluetoothDevice) {
    private val sppUuid: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
    private var socket: BluetoothSocket? = null
    private lateinit var input: InputStream
    private lateinit var output: OutputStream

    @SuppressLint("MissingPermission")
    suspend fun scanSnapshot(carInfo: String, durationSec: Int = 15): JSONObject =
        withContext(Dispatchers.IO) {
            try {
                val s = device.createRfcommSocketToServiceRecord(sppUuid)
                s.connect()
                socket = s
                input = s.inputStream
                output = s.outputStream

                listOf("ATZ", "ATE0", "ATL0", "ATS0", "ATH0", "ATSP0").forEach { sendCmd(it) }

                val battery = sendCmd("ATRV")
                val supported = discoverSupportedPids()
                val activePids = ObdCatalog.core.filter { supported.isEmpty() || it.pid in supported }

                val storedDtc = readDtc("03", "43")
                val pendingDtc = readDtc("07", "47")
                val freezeFrame = readFreezeFrame(activePids)

                val buckets = activePids.associate { it.name to mutableListOf<Double>() }
                val deadline = System.currentTimeMillis() + durationSec * 1000L

                while (System.currentTimeMillis() < deadline) {
                    for (def in activePids) {
                        val value = readPid(def)
                        if (value != null) {
                            buckets.getValue(def.name).add(value)
                        }
                    }
                    delay(20)
                }

                val metrics = JSONArray()
                for (def in activePids) {
                    val vals = buckets.getValue(def.name)
                    if (vals.isEmpty()) continue
                    val min = vals.min()
                    val max = vals.max()
                    val avg = vals.average()
                    metrics.put(
                        JSONObject()
                            .put("pid", def.name)
                            .put("unit", def.unit)
                            .put("n", vals.size)
                            .put("min", fmt(min))
                            .put("max", fmt(max))
                            .put("avg", fmt(avg))
                            .put("span", fmt(max - min))
                    )
                }

                JSONObject()
                    .put("car", carInfo)
                    .put("battery", battery)
                    .put("window_sec", durationSec)
                    .put("dtc_stored", JSONArray(storedDtc))
                    .put("dtc_pending", JSONArray(pendingDtc))
                    .put("freeze_frame", freezeFrame)
                    .put("metrics", metrics)
            } finally {
                runCatching { socket?.close() }
            }
        }

    private suspend fun sendCmd(cmd: String, timeoutMs: Long = 2000L): String =
        withTimeoutOrNull(timeoutMs) {
            withContext(Dispatchers.IO) {
                output.write((cmd + "\r").toByteArray(Charsets.US_ASCII))
                output.flush()
                val sb = StringBuilder()
                val buf = ByteArray(128)
                while (true) {
                    if (input.available() > 0) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        sb.append(String(buf, 0, n, Charsets.US_ASCII))
                        if (sb.contains('>')) break
                    } else {
                        delay(15)
                    }
                }
                sb.toString()
                    .replace(">", "")
                    .replace("\r", "")
                    .replace("\n", "")
                    .trim()
                    .uppercase(Locale.US)
            }
        }.orEmpty()

    private suspend fun discoverSupportedPids(): Set<Int> {
        val result = mutableSetOf<Int>()
        for (base in listOf(0x00, 0x20)) {
            val cmd = String.format(Locale.US, "01%02X1", base)
            val prefix = String.format(Locale.US, "41%02X", base)
            val raw = sendCmd(cmd).replace(" ", "")
            val idx = raw.indexOf(prefix)
            if (idx == -1) continue
            val hex = raw.substring(idx + prefix.length).take(8)
            val mask = hex.toLongOrNull(16) ?: continue
            for (bit in 0 until 32) {
                if ((mask and (1L shl (31 - bit))) != 0L) {
                    result.add(base + bit + 1)
                }
            }
        }
        return result
    }

    private suspend fun readFreezeFrame(candidates: List<PidDef>): JSONObject {
        val frame = JSONObject()
        val dtcRaw = sendCmd("0202001", 1200L).replace(" ", "")
        val dtcIdx = dtcRaw.indexOf("420200")
        if (dtcIdx != -1) {
            val codeHex = dtcRaw.substring(dtcIdx + 6).take(4)
            decodeDtcChunk(codeHex)?.let { frame.put("dtc", it) }
        }

        for (def in candidates) {
            val cmd = String.format(Locale.US, "02%02X001", def.pid)
            val prefix = String.format(Locale.US, "42%02X00", def.pid)
            val raw = sendCmd(cmd, 1000L).replace(" ", "")
            val idx = raw.indexOf(prefix)
            if (idx == -1) continue
            val bytes = raw.substring(idx + prefix.length)
                .chunked(2)
                .filter { it.length == 2 }
                .mapNotNull { it.toIntOrNull(16) }
            if (bytes.isNotEmpty()) {
                runCatching { def.parse(bytes) }.getOrNull()?.let {
                    frame.put(def.name, fmt(it))
                }
            }
        }
        return frame
    }

    private suspend fun readPid(def: PidDef): Double? {
        val cmd = String.format(Locale.US, "01%02X1", def.pid)
        val prefix = String.format(Locale.US, "41%02X", def.pid)
        val raw = sendCmd(cmd, 1200L).replace(" ", "")
        val idx = raw.indexOf(prefix)
        if (idx == -1) return null
        val bytes = raw.substring(idx + prefix.length)
            .chunked(2)
            .filter { it.length == 2 }
            .mapNotNull { it.toIntOrNull(16) }
        return if (bytes.isEmpty()) null else runCatching { def.parse(bytes) }.getOrNull()
    }

    private suspend fun readDtc(modeCmd: String, header: String): List<String> {
        val raw = sendCmd(modeCmd).replace(" ", "")
        if (raw.contains("NODATA") || !raw.contains(header)) return emptyList()
        val payload = raw.substringAfter(header)
        return payload.chunked(4)
            .mapNotNull { decodeDtcChunk(it) }
            .distinct()
    }

    private fun decodeDtcChunk(chunk: String): String? {
        if (chunk.length != 4 || chunk == "0000") return null
        val prefixes = arrayOf("P", "C", "B", "U")
        val first = chunk[0].digitToIntOrNull(16) ?: return null
        val letter = prefixes[(first shr 2) and 0x03]
        val d1 = first and 0x03
        return "$letter$d1${chunk.substring(1)}"
    }

    private fun fmt(v: Double): Double = String.format(Locale.US, "%.2f", v).toDouble()
}
