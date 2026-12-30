package ru.obdai.scanner

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.util.Locale

@SuppressLint("MissingPermission")
@Composable
fun AdapterPickerDialog(
    currentAdapter: ElmAdapterRef?,
    btEnabled: Boolean,
    onSelect: (ElmAdapterRef) -> Unit,
    onRequestClassicPermissions: () -> Unit,
    onRequestBlePermissions: () -> Unit,
    onOpenHelp: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var activeTab by remember { mutableStateOf(currentAdapter?.type ?: ElmAdapterType.CLASSIC) }
    var showAllClassic by remember { mutableStateOf(false) }
    var classicList by remember(showAllClassic, btEnabled) {
        mutableStateOf(
            if (btEnabled && hasBtConnectPermission(context)) {
                loadPairedClassicAdapters(context, showAll = showAllClassic)
            } else {
                emptyList()
            }
        )
    }

    var showAllBle by remember { mutableStateOf(false) }
    var bleScanning by remember { mutableStateOf(false) }
    var bleError by remember { mutableStateOf("") }
    var bleResults by remember { mutableStateOf<Map<String, Pair<ElmAdapterRef, Boolean>>>(emptyMap()) }

    var wifiHost by remember {
        mutableStateOf(
            if (currentAdapter?.type == ElmAdapterType.WIFI) currentAdapter.host else "192.168.0.10"
        )
    }
    var wifiPort by remember {
        mutableStateOf(
            if (currentAdapter?.type == ElmAdapterType.WIFI) currentAdapter.port.toString() else "35000"
        )
    }

    val bleScanner = remember(btEnabled) {
        runCatching {
            context.getSystemService(BluetoothManager::class.java)?.adapter?.bluetoothLeScanner
        }.getOrNull()
    }

    val scanCallback = remember {
        object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val dev = result.device ?: return
                val addr = dev.address ?: return
                val rawName = runCatching {
                    result.scanRecord?.deviceName ?: if (hasBtConnectPermission(context)) dev.name else null
                }.getOrNull().orEmpty().trim()
                val svcMatch = result.scanRecord?.serviceUuids.orEmpty().any { p ->
                    p.uuid.toString().lowercase(Locale.ROOT) in KNOWN_BLE_OBD_SERVICE_UUIDS
                }
                val likelyObd = svcMatch || isLikelyObdName(rawName)
                val ref = ElmAdapterRef(
                    type = ElmAdapterType.BLE,
                    name = rawName.ifBlank { "BLE-устройство" },
                    address = addr
                )
                val prev = bleResults[addr]
                val mergedName = if (rawName.isNotBlank()) rawName else (prev?.first?.name ?: "BLE-устройство")
                val mergedLikely = likelyObd || (prev?.second == true)
                bleResults = bleResults + (addr to (ref.copy(name = mergedName) to mergedLikely))
            }

            override fun onScanFailed(errorCode: Int) {
                bleScanning = false
                bleError = "Ошибка BLE-сканирования (код $errorCode). Проверьте, что Bluetooth включён."
            }
        }
    }

    fun stopBleScan() {
        if (bleScanning) {
            runCatching { bleScanner?.stopScan(scanCallback) }
            bleScanning = false
        }
    }

    fun startBleScan() {
        bleError = ""
        if (!hasBleScanPermission(context)) {
            onRequestBlePermissions()
            return
        }
        if (!Elm327Engine.isBluetoothEnabled(context)) {
            bleError = "Bluetooth на телефоне выключен. Включите Bluetooth и повторите поиск."
            return
        }
        val scanner = bleScanner
        if (scanner == null) {
            bleError = "BLE-сканер недоступен на этом телефоне."
            return
        }
        bleResults = emptyMap()
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()
        val started = runCatching {
            scanner.startScan(null, settings, scanCallback)
            true
        }.getOrElse { e ->
            bleError = e.message ?: "Не удалось запустить поиск BLE."
            false
        }
        bleScanning = started
    }

    LaunchedEffect(bleScanning) {
        if (bleScanning) {
            delay(7_000L)
            stopBleScan()
        }
    }

    LaunchedEffect(activeTab) {
        if (activeTab != ElmAdapterType.BLE) stopBleScan()
    }

    DisposableEffect(Unit) {
        onDispose { stopBleScan() }
    }

    AlertDialog(
        onDismissRequest = {
            stopBleScan()
            onDismiss()
        },
        containerColor = RemDocColors.Card,
        title = {
            Text(
                "Выбор OBD-II адаптера",
                color = RemDocColors.Ink,
                fontWeight = FontWeight.SemiBold,
                fontSize = 17.sp
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(
                        ElmAdapterType.CLASSIC to "Classic BT",
                        ElmAdapterType.BLE to "BLE",
                        ElmAdapterType.WIFI to "Wi-Fi"
                    ).forEach { (tab, title) ->
                        val selected = activeTab == tab
                        Surface(
                            color = if (selected) RemDocColors.SoftBlue else RemDocColors.InputFill,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, if (selected) RemDocColors.Primary else RemDocColors.Border),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 38.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { activeTab = tab }
                        ) {
                            Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 6.dp, vertical = 6.dp)) {
                                Text(
                                    text = title,
                                    color = if (selected) RemDocColors.DeepBlue else RemDocColors.Ink,
                                    fontSize = 12.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                when (activeTab) {
                    ElmAdapterType.CLASSIC -> {
                        if (!hasBtConnectPermission(context)) {
                            Text(
                                "Нужно разрешение на доступ к Bluetooth для списка сопряжённых адаптеров.",
                                color = RemDocColors.Muted,
                                fontSize = 12.5.sp
                            )
                            Button(
                                onClick = onRequestClassicPermissions,
                                shape = FieldRadius,
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("Разрешить Bluetooth") }
                        } else if (!btEnabled) {
                            Text(
                                "Bluetooth на телефоне выключен. Включите его для выбора Classic BT адаптера.",
                                color = RemDocColors.Danger,
                                fontSize = 12.5.sp
                            )
                        } else if (classicList.isEmpty()) {
                            Text(
                                "Подходящие адаптеры не найдены. Выполните сопряжение с ELM327 в настройках Bluetooth телефона.",
                                color = RemDocColors.Muted,
                                fontSize = 12.5.sp
                            )
                        } else {
                            classicList.forEach { ref ->
                                val picked = currentAdapter?.keyId() == ref.keyId()
                                AdapterOptionRow(
                                    title = ref.displayLabel(),
                                    subtitle = ref.address,
                                    selected = picked,
                                    onClick = { onSelect(ref) }
                                )
                            }
                        }
                        HorizontalDivider(color = RemDocColors.Border)
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            TextButton(onClick = {
                                showAllClassic = !showAllClassic
                                if (btEnabled && hasBtConnectPermission(context)) {
                                    classicList = loadPairedClassicAdapters(context, showAll = showAllClassic)
                                }
                            }) {
                                Text(if (showAllClassic) "Только OBD" else "Показать все", color = RemDocColors.Primary, fontSize = 12.5.sp)
                            }
                            TextButton(onClick = { openBluetoothSettings(context) }) {
                                Text("Настройки BT", color = RemDocColors.DeepBlue, fontSize = 12.5.sp)
                            }
                        }
                    }

                    ElmAdapterType.BLE -> {
                        Text(
                            "Для Vgate iCar Pro BLE, vLinker, Viecar, Carista и аналогов. Сопряжение в настройках телефона обычно не требуется.",
                            color = RemDocColors.Muted,
                            fontSize = 12.sp,
                            lineHeight = 16.sp
                        )
                        Button(
                            onClick = { if (bleScanning) stopBleScan() else startBleScan() },
                            shape = FieldRadius,
                            colors = if (bleScanning) {
                                ButtonDefaults.buttonColors(containerColor = RemDocColors.Danger, contentColor = Color.White)
                            } else {
                                ButtonDefaults.buttonColors(containerColor = RemDocColors.Primary, contentColor = Color.White)
                            },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 42.dp)
                        ) {
                            if (bleScanning) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = Color.White)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Поиск... Остановить", fontSize = 13.sp)
                            } else {
                                Text("Найти BLE-адаптеры", fontSize = 13.sp)
                            }
                        }
                        if (bleError.isNotBlank()) {
                            Text(bleError, color = RemDocColors.Danger, fontSize = 12.sp)
                        }
                        val allBle = bleResults.values.toList()
                        val shownBle = if (showAllBle) allBle else allBle.filter { it.second }
                        if (shownBle.isEmpty()) {
                            Text(
                                text = when {
                                    bleScanning -> "Ищу BLE-адаптеры рядом…"
                                    allBle.isNotEmpty() -> "OBD-адаптеры не определены по имени. Нажмите «Показать все»."
                                    else -> "Нажмите «Найти BLE-адаптеры», убедившись что адаптер вставлен в разъём."
                                },
                                color = RemDocColors.Muted,
                                fontSize = 12.sp
                            )
                        } else {
                            shownBle
                                .sortedWith(compareByDescending<Pair<ElmAdapterRef, Boolean>> { it.second }.thenBy { it.first.name.lowercase(Locale.ROOT) })
                                .forEach { (ref, _) ->
                                    AdapterOptionRow(
                                        title = ref.displayLabel(),
                                        subtitle = "BLE • ${ref.address}",
                                        selected = currentAdapter?.keyId() == ref.keyId(),
                                        onClick = {
                                            stopBleScan()
                                            onSelect(ref)
                                        }
                                    )
                                }
                        }
                        if (allBle.isNotEmpty()) {
                            TextButton(onClick = { showAllBle = !showAllBle }) {
                                Text(if (showAllBle) "Только OBD" else "Показать все (${allBle.size})", color = RemDocColors.Primary, fontSize = 12.5.sp)
                            }
                        }
                    }

                    ElmAdapterType.WIFI -> {
                        Surface(
                            color = RemDocColors.TintBlue,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, Color(0xFFBFDBFE))
                        ) {
                            Text(
                                "Сначала подключите телефон к Wi-Fi сети адаптера (обычно WIFI_OBDII или V-LINK). " +
                                    "На части Android-смартфонов при этом пропадает мобильный интернет — " +
                                    "перед отправкой замера на разбор временно отключитесь от Wi-Fi адаптера.",
                                color = RemDocColors.DeepBlue,
                                fontSize = 12.sp,
                                lineHeight = 16.sp,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = wifiHost,
                                onValueChange = { wifiHost = it.trim() },
                                label = { Text("IP-адрес") },
                                singleLine = true,
                                colors = remDocFieldColors(),
                                shape = FieldRadius,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = wifiPort,
                                onValueChange = { wifiPort = it.filter { ch -> ch.isDigit() }.take(5) },
                                label = { Text("Порт") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                colors = remDocFieldColors(),
                                shape = FieldRadius,
                                modifier = Modifier.width(96.dp)
                            )
                        }
                        OutlinedButton(
                            onClick = { openWifiSettings(context) },
                            shape = FieldRadius,
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Открыть настройки Wi-Fi") }
                        Button(
                            enabled = wifiHost.isNotBlank() && (wifiPort.toIntOrNull() in 1..65535),
                            onClick = {
                                val portInt = wifiPort.toIntOrNull()?.coerceIn(1, 65535) ?: 35000
                                onSelect(
                                    ElmAdapterRef(
                                        type = ElmAdapterType.WIFI,
                                        name = "Wi-Fi $wifiHost:$portInt",
                                        host = wifiHost,
                                        port = portInt
                                    )
                                )
                            },
                            shape = FieldRadius,
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Выбрать Wi-Fi адаптер") }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                stopBleScan()
                onOpenHelp()
            }) { Text("Помощь", color = RemDocColors.DeepBlue) }
        },
        dismissButton = {
            TextButton(onClick = {
                stopBleScan()
                onDismiss()
            }) { Text("Закрыть", color = RemDocColors.Muted) }
        }
    )
}

@Composable
private fun AdapterOptionRow(
    title: String,
    subtitle: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        color = if (selected) RemDocColors.TintBlue else RemDocColors.InputFill,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, if (selected) RemDocColors.Primary else RemDocColors.Border),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)) {
            Text(title, color = RemDocColors.Ink, fontSize = 13.5.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, color = RemDocColors.Muted, fontSize = 11.sp, maxLines = 1)
        }
    }
}
