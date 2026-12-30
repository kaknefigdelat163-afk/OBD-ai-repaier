package ru.obdai.scanner

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.os.Build
import org.json.JSONObject
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.Locale
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

enum class ElmAdapterType {
    CLASSIC,
    BLE,
    WIFI
}

data class ElmAdapterRef(
    val type: ElmAdapterType,
    val name: String,
    val address: String = "",
    val host: String = "192.168.0.10",
    val port: Int = 35000
) {
    fun displayLabel(): String = when (type) {
        ElmAdapterType.WIFI -> name.ifBlank { "Wi-Fi $host:$port" }
        ElmAdapterType.BLE -> name.ifBlank { address }
        ElmAdapterType.CLASSIC -> name.ifBlank { address }
    }

    fun badgeLabel(): String = when (type) {
        ElmAdapterType.CLASSIC -> "Classic"
        ElmAdapterType.BLE -> "BLE"
        ElmAdapterType.WIFI -> "Wi-Fi"
    }

    fun keyId(): String = when (type) {
        ElmAdapterType.WIFI -> "wifi:$host:$port"
        ElmAdapterType.BLE -> "ble:$address"
        ElmAdapterType.CLASSIC -> "classic:$address"
    }

    fun toJson(): JSONObject = JSONObject()
        .put("type", type.name)
        .put("name", name)
        .put("address", address)
        .put("host", host)
        .put("port", port)

    companion object {
        fun fromJson(raw: String?): ElmAdapterRef? {
            if (raw.isNullOrBlank()) return null
            return runCatching {
                val o = JSONObject(raw)
                val t = runCatching {
                    ElmAdapterType.valueOf(o.optString("type", ElmAdapterType.CLASSIC.name))
                }.getOrDefault(ElmAdapterType.CLASSIC)
                ElmAdapterRef(
                    type = t,
                    name = o.optString("name"),
                    address = o.optString("address"),
                    host = o.optString("host", "192.168.0.10").ifBlank { "192.168.0.10" },
                    port = o.optInt("port", 35000).coerceIn(1, 65535)
                )
            }.getOrNull()
        }
    }
}

interface ElmTransport {
    fun connect()
    fun sendCommand(cmd: String, timeoutMs: Int): String
    fun cancel()
    fun close()
}

internal val KNOWN_BLE_OBD_SERVICE_UUIDS: Set<String> = setOf(
    "0000fff0-0000-1000-8000-00805f9b34fb",
    "0000ffe0-0000-1000-8000-00805f9b34fb",
    "000018f0-0000-1000-8000-00805f9b34fb",
    "e7810a71-73ae-499d-8c15-faa9aef0c3f2",
    "6e400001-b5a3-f393-e0a9-e50e24dcca9e"
)

private val STANDARD_GATT_SKIP_UUIDS: Set<String> = setOf(
    "00001800-0000-1000-8000-00805f9b34fb",
    "00001801-0000-1000-8000-00805f9b34fb",
    "0000180a-0000-1000-8000-00805f9b34fb",
    "0000180f-0000-1000-8000-00805f9b34fb"
)

private val CCCD_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
private val SPP_UUID: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")

private fun hasEarlyElmStop(text: String): Boolean {
    if ('>' in text) return true
    if (!text.contains('\r') && !text.contains('\n')) return false
    val up = text.uppercase(Locale.US)
    return "NO DATA" in up || "STOPPED" in up || "CAN ERROR" in up ||
        "FB ERROR" in up || "ERROR" in up || up.trim() == "?"
}

private fun readStreamUntilPrompt(
    out: OutputStream,
    inp: InputStream,
    cmd: String,
    timeoutMs: Int,
    isCancelled: () -> Boolean,
    isTcpSocket: Boolean = false
): String {
    if (isCancelled()) throw IOException("Опрос прерван пользователем")
    while (runCatching { inp.available() }.getOrDefault(0) > 0) {
        if (inp.read() == -1) break
    }
    out.write((cmd + "\r").toByteArray(Charsets.US_ASCII))
    out.flush()

    val sb = StringBuilder()
    val buf = ByteArray(128)
    val deadline = System.currentTimeMillis() + timeoutMs
    while (!isCancelled() && System.currentTimeMillis() < deadline) {
        try {
            if (isTcpSocket || inp.available() > 0) {
                val n = inp.read(buf)
                if (n < 0) throw IOException("Соединение с адаптером закрыто")
                if (n > 0) {
                    sb.append(String(buf, 0, n, Charsets.US_ASCII))
                    if (hasEarlyElmStop(sb.toString())) break
                }
            } else {
                Thread.sleep(20)
            }
        } catch (_: SocketTimeoutException) {
            // Продолжаем до deadline или отмены
        }
    }
    if (isCancelled()) throw IOException("Опрос прерван пользователем")
    if (sb.isEmpty()) throw IOException("Таймаут ответа от адаптера на команду $cmd")
    Thread.sleep(25)
    return sb.toString()
}

class ClassicBtTransport(private val device: BluetoothDevice) : ElmTransport {
    @Volatile
    private var activeSocket: BluetoothSocket? = null
    @Volatile
    private var cancelled = false

    @SuppressLint("MissingPermission")
    override fun connect() {
        cancelled = false
        var lastErr: Exception? = null
        for (attempt in 0 until 2) {
            if (cancelled) throw IOException("Опрос прерван пользователем")
            try {
                val s = device.createRfcommSocketToServiceRecord(SPP_UUID)
                activeSocket = s
                s.connect()
                if (cancelled) {
                    runCatching { s.close() }
                    throw IOException("Опрос прерван пользователем")
                }
                return
            } catch (e: Exception) {
                lastErr = e
                runCatching { activeSocket?.close() }
                activeSocket = null
                if (cancelled) throw IOException("Опрос прерван пользователем")
            }
            try {
                val method = device.javaClass.getMethod("createRfcommSocket", Int::class.javaPrimitiveType)
                val s = method.invoke(device, 1) as BluetoothSocket
                activeSocket = s
                s.connect()
                if (cancelled) {
                    runCatching { s.close() }
                    throw IOException("Опрос прерван пользователем")
                }
                return
            } catch (e: Exception) {
                lastErr = e
                runCatching { activeSocket?.close() }
                activeSocket = null
                if (cancelled) throw IOException("Опрос прерван пользователем")
            }
            if (attempt == 0) Thread.sleep(600L)
        }
        throw lastErr ?: IOException("Не удалось подключиться к Bluetooth-адаптеру")
    }

    override fun sendCommand(cmd: String, timeoutMs: Int): String {
        val sock = activeSocket ?: throw IOException("Bluetooth-адаптер не подключён")
        return readStreamUntilPrompt(
            out = sock.outputStream,
            inp = sock.inputStream,
            cmd = cmd,
            timeoutMs = timeoutMs,
            isCancelled = { cancelled },
            isTcpSocket = false
        )
    }

    override fun cancel() {
        cancelled = true
        runCatching { activeSocket?.close() }
        activeSocket = null
    }

    override fun close() {
        runCatching { activeSocket?.close() }
        activeSocket = null
    }
}

class WifiElmTransport(
    private val host: String = "192.168.0.10",
    private val port: Int = 35000
) : ElmTransport {
    @Volatile
    private var activeSocket: Socket? = null
    @Volatile
    private var cancelled = false

    override fun connect() {
        cancelled = false
        var lastErr: Exception? = null
        for (attempt in 0 until 2) {
            if (cancelled) throw IOException("Опрос прерван пользователем")
            try {
                val s = Socket()
                s.tcpNoDelay = true
                s.soTimeout = 400
                activeSocket = s
                s.connect(InetSocketAddress(host.trim(), port), 5_000)
                if (cancelled) {
                    runCatching { s.close() }
                    throw IOException("Опрос прерван пользователем")
                }
                return
            } catch (e: Exception) {
                lastErr = e
                runCatching { activeSocket?.close() }
                activeSocket = null
                if (cancelled) throw IOException("Опрос прерван пользователем")
            }
            if (attempt == 0) Thread.sleep(400L)
        }
        throw IOException(
            "Не удалось подключиться к Wi-Fi адаптеру ($host:$port). " +
                "Проверьте, что телефон подключён к Wi-Fi сети адаптера и включено зажигание. " +
                (lastErr?.message?.let { "($it)" } ?: "")
        )
    }

    override fun sendCommand(cmd: String, timeoutMs: Int): String {
        val sock = activeSocket ?: throw IOException("Wi-Fi адаптер не подключён")
        return readStreamUntilPrompt(
            out = sock.getOutputStream(),
            inp = sock.getInputStream(),
            cmd = cmd,
            timeoutMs = timeoutMs,
            isCancelled = { cancelled },
            isTcpSocket = true
        )
    }

    override fun cancel() {
        cancelled = true
        runCatching { activeSocket?.close() }
        activeSocket = null
    }

    override fun close() {
        runCatching { activeSocket?.close() }
        activeSocket = null
    }
}

class BleElmTransport(
    private val context: Context,
    private val device: BluetoothDevice
) : ElmTransport {
    @Volatile
    private var gatt: BluetoothGatt? = null
    @Volatile
    private var notifyChar: BluetoothGattCharacteristic? = null
    @Volatile
    private var writeChar: BluetoothGattCharacteristic? = null
    @Volatile
    private var cancelled = false
    @Volatile
    private var connected = false
    @Volatile
    private var chunkSize = 20

    private val rxLock = Object()
    private val rxBuf = StringBuilder()

    @Volatile
    private var connectLatch = CountDownLatch(1)
    @Volatile
    private var servicesLatch = CountDownLatch(1)
    @Volatile
    private var descLatch: CountDownLatch? = null
    @Volatile
    private var writeLatch: CountDownLatch? = null
    @Volatile
    private var mtuLatch: CountDownLatch? = null

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                connected = true
                connectLatch.countDown()
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                connected = false
                connectLatch.countDown()
                servicesLatch.countDown()
                descLatch?.countDown()
                writeLatch?.countDown()
                mtuLatch?.countDown()
                synchronized(rxLock) { rxLock.notifyAll() }
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            servicesLatch.countDown()
        }

        override fun onDescriptorWrite(g: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
            descLatch?.countDown()
        }

        override fun onCharacteristicWrite(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) {
            writeLatch?.countDown()
        }

        override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) {
            if (status == BluetoothGatt.GATT_SUCCESS && mtu > 23) {
                chunkSize = (mtu - 3).coerceIn(20, 180)
            }
            mtuLatch?.countDown()
        }

        override fun onCharacteristicChanged(
            g: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray
        ) {
            onBytesReceived(value)
        }

        @Deprecated("Deprecated in API 33")
        override fun onCharacteristicChanged(
            g: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic
        ) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                @Suppress("DEPRECATION")
                val bytes = characteristic.value ?: return
                onBytesReceived(bytes)
            }
        }
    }

    private fun onBytesReceived(bytes: ByteArray) {
        if (bytes.isEmpty()) return
        val chunk = String(bytes, Charsets.US_ASCII)
        synchronized(rxLock) {
            rxBuf.append(chunk)
            rxLock.notifyAll()
        }
    }

    @SuppressLint("MissingPermission")
    override fun connect() {
        cancelled = false
        connected = false
        chunkSize = 20
        connectLatch = CountDownLatch(1)
        servicesLatch = CountDownLatch(1)

        val g = try {
            device.connectGatt(context.applicationContext, false, callback, BluetoothDevice.TRANSPORT_LE)
        } catch (e: SecurityException) {
            throw IOException("Нет разрешения Bluetooth для подключения к BLE-адаптеру")
        } ?: throw IOException("Не удалось инициализировать BLE-соединение")
        gatt = g

        val connectedOk = connectLatch.await(9, TimeUnit.SECONDS) && connected && !cancelled
        if (!connectedOk) {
            close()
            if (cancelled) throw IOException("Опрос прерван пользователем")
            throw IOException("Не удалось подключиться к BLE-адаптеру. Проверьте, что он вставлен в разъём и не занят другим приложением.")
        }

        val discovered = runCatching { g.discoverServices() }.getOrDefault(false)
        if (!discovered || !servicesLatch.await(7, TimeUnit.SECONDS) || !connected || cancelled) {
            close()
            if (cancelled) throw IOException("Опрос прерван пользователем")
            throw IOException("BLE-адаптер подключён, но не отдал список сервисов")
        }

        val pair = findBleCharacteristics(g)
        if (pair == null) {
            close()
            throw IOException("Этот BLE-адаптер не поддерживает знакомый профиль OBD-II (FFF0 / FFE0 / 18F0 / Nordic UART).")
        }
        notifyChar = pair.first
        writeChar = pair.second

        enableNotifications(g, pair.first)

        mtuLatch = CountDownLatch(1)
        runCatching { g.requestMtu(247) }
        mtuLatch?.await(1500, TimeUnit.MILLISECONDS)
        Thread.sleep(80)
    }

    private fun findBleCharacteristics(
        g: BluetoothGatt
    ): Pair<BluetoothGattCharacteristic, BluetoothGattCharacteristic>? {
        val allServices = g.services.orEmpty()
        val ordered = allServices.sortedBy { svc ->
            val u = svc.uuid.toString().lowercase(Locale.ROOT)
            when {
                u == "0000fff0-0000-1000-8000-00805f9b34fb" -> 0
                u == "000018f0-0000-1000-8000-00805f9b34fb" -> 1
                u == "0000ffe0-0000-1000-8000-00805f9b34fb" -> 2
                u == "e7810a71-73ae-499d-8c15-faa9aef0c3f2" -> 3
                u == "6e400001-b5a3-f393-e0a9-e50e24dcca9e" -> 4
                u in STANDARD_GATT_SKIP_UUIDS -> 99
                else -> 50
            }
        }

        for (svc in ordered) {
            val u = svc.uuid.toString().lowercase(Locale.ROOT)
            if (u in STANDARD_GATT_SKIP_UUIDS) continue
            val chars = svc.characteristics.orEmpty()
            val nChar = chars.firstOrNull { ch ->
                (ch.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY) != 0 ||
                    (ch.properties and BluetoothGattCharacteristic.PROPERTY_INDICATE) != 0
            }
            val wChar = chars.firstOrNull { ch ->
                (ch.properties and BluetoothGattCharacteristic.PROPERTY_WRITE) != 0 ||
                    (ch.properties and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0
            }
            if (nChar != null && wChar != null) {
                return nChar to wChar
            }
        }
        return null
    }

    @SuppressLint("MissingPermission")
    private fun enableNotifications(g: BluetoothGatt, ch: BluetoothGattCharacteristic) {
        g.setCharacteristicNotification(ch, true)
        val cccd = ch.getDescriptor(CCCD_UUID) ?: return
        val value = if ((ch.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY) != 0) {
            BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
        } else {
            BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
        }
        val latch = CountDownLatch(1)
        descLatch = latch
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching { g.writeDescriptor(cccd, value) }
        } else {
            @Suppress("DEPRECATION")
            runCatching {
                cccd.value = value
                g.writeDescriptor(cccd)
            }
        }
        latch.await(2500, TimeUnit.MILLISECONDS)
        descLatch = null
    }

    @SuppressLint("MissingPermission")
    private fun writeChunk(g: BluetoothGatt, ch: BluetoothGattCharacteristic, chunk: ByteArray) {
        val writeType = if ((ch.properties and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0 &&
            (ch.properties and BluetoothGattCharacteristic.PROPERTY_WRITE) == 0
        ) {
            BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        } else {
            BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        }
        val latch = CountDownLatch(1)
        writeLatch = latch
        val started = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching { g.writeCharacteristic(ch, chunk, writeType) == 0 }.getOrDefault(false)
        } else {
            @Suppress("DEPRECATION")
            runCatching {
                ch.writeType = writeType
                ch.value = chunk
                g.writeCharacteristic(ch)
            }.getOrDefault(false)
        }
        if (!started) throw IOException("Не удалось отправить команду BLE-адаптеру")
        latch.await(1500, TimeUnit.MILLISECONDS)
        writeLatch = null
    }

    override fun sendCommand(cmd: String, timeoutMs: Int): String {
        if (cancelled) throw IOException("Опрос прерван пользователем")
        val g = gatt ?: throw IOException("BLE-адаптер не подключён")
        val wChar = writeChar ?: throw IOException("BLE-канал записи не найден")
        if (!connected) throw IOException("Связь с BLE-адаптером потеряна")

        synchronized(rxLock) { rxBuf.setLength(0) }

        val data = (cmd + "\r").toByteArray(Charsets.US_ASCII)
        var offset = 0
        while (offset < data.size) {
            if (cancelled) throw IOException("Опрос прерван пользователем")
            val end = minOf(offset + chunkSize, data.size)
            writeChunk(g, wChar, data.copyOfRange(offset, end))
            offset = end
        }

        val deadline = System.currentTimeMillis() + timeoutMs
        val resp = synchronized(rxLock) {
            while (!cancelled && connected && System.currentTimeMillis() < deadline) {
                if (rxBuf.isNotEmpty() && hasEarlyElmStop(rxBuf.toString())) break
                val waitMs = (deadline - System.currentTimeMillis()).coerceIn(20L, 120L)
                runCatching { rxLock.wait(waitMs) }
            }
            rxBuf.toString()
        }
        if (cancelled) throw IOException("Опрос прерван пользователем")
        if (resp.isEmpty()) {
            if (!connected) throw IOException("Связь с BLE-адаптером потеряна")
            throw IOException("Таймаут ответа от адаптера на команду $cmd")
        }
        Thread.sleep(25)
        return resp
    }

    @SuppressLint("MissingPermission")
    override fun cancel() {
        cancelled = true
        connected = false
        connectLatch.countDown()
        servicesLatch.countDown()
        descLatch?.countDown()
        writeLatch?.countDown()
        mtuLatch?.countDown()
        synchronized(rxLock) { rxLock.notifyAll() }
        runCatching { gatt?.disconnect() }
        runCatching { gatt?.close() }
        gatt = null
    }

    @SuppressLint("MissingPermission")
    override fun close() {
        connected = false
        runCatching { gatt?.disconnect() }
        runCatching { gatt?.close() }
        gatt = null
    }
}
