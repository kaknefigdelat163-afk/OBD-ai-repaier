package ru.obdai.scanner

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                ScannerScreen()
            }
        }
    }
}

private fun metricJson(
    pid: String,
    unit: String,
    n: Int,
    min: Double,
    max: Double,
    avg: Double,
    span: Double
): JSONObject = JSONObject()
    .put("pid", pid)
    .put("unit", unit)
    .put("n", n)
    .put("min", min)
    .put("max", max)
    .put("avg", avg)
    .put("span", span)

private fun buildDemoSnapshot(carInfo: String, durationSec: Int): JSONObject {
    val metrics = JSONArray()
        .put(metricJson("rpm", "rpm", 39, 640.5, 721.75, 668.35, 81.25))
        .put(metricJson("load", "%", 39, 11.76, 20.78, 15.8, 9.02))
        .put(metricJson("coolant", "C", 39, 40.0, 40.0, 40.0, 0.0))
        .put(metricJson("iat", "C", 39, 4.0, 4.0, 4.0, 0.0))
        .put(metricJson("map", "kPa", 39, 103.0, 106.0, 104.2, 3.0))
        .put(metricJson("maf", "g/s", 39, 9.85, 18.78, 13.4, 8.93))
        .put(metricJson("rail_press", "kPa", 39, 26870.0, 29370.0, 28292.29, 2500.0))

    return JSONObject()
        .put("car", carInfo.ifBlank { "Nissan Pathfinder R51 2.5 dCi 190 hp" })
        .put("battery", "14.2V")
        .put("window_sec", durationSec)
        .put("dtc_stored", JSONArray())
        .put("dtc_pending", JSONArray().put("P0093"))
        .put("freeze_frame", JSONObject())
        .put("metrics", metrics)
}
@SuppressLint("MissingPermission")
@Composable
private fun ScannerScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { context.getSharedPreferences("remdoc_prefs", 0) }

    var showWelcome by remember { mutableStateOf(!prefs.getBoolean("hide_welcome", false)) }
    var dontShowAgain by remember { mutableStateOf(false) }
    var showConnectHelp by remember { mutableStateOf(false) }

    var devices by remember { mutableStateOf<List<BluetoothDevice>>(emptyList()) }
    var selectedAddress by remember { mutableStateOf(prefs.getString("last_bt_addr", null)) }
    var devicesExpanded by remember { mutableStateOf(false) }
    var durationSec by remember { mutableIntStateOf(prefs.getInt("duration_sec", 15)) }
    var noStartMode by remember { mutableStateOf(false) }
    var ignitionSnap by remember { mutableStateOf<JSONObject?>(null) }
    var carInfo by remember { mutableStateOf(prefs.getString("car_info", "") ?: "") }
    var symptom by remember { mutableStateOf(prefs.getString("symptom", "") ?: "") }
    var output by remember { mutableStateOf("Обнови список ELM327 или нажми «Тест без авто (демо-снимок)».") }
    var rawJson by remember { mutableStateOf("") }
    var showLog by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }

    val selected = devices.firstOrNull { it.address == selectedAddress }

    fun pickDefault(bonded: List<BluetoothDevice>): BluetoothDevice? {
        bonded.firstOrNull { it.address == selectedAddress }?.let { return it }
        val hints = listOf("OBD", "ELM", "VLINK", "VGATE", "SCAN")
        return bonded.firstOrNull { dev ->
            val upper = (dev.name ?: "").uppercase()
            hints.any { upper.contains(it) }
        } ?: bonded.firstOrNull()
    }

    fun loadPaired() {
        val mgr = context.getSystemService(BluetoothManager::class.java)
        val bonded = mgr?.adapter?.bondedDevices?.toList().orEmpty().sortedBy { it.name ?: it.address }
        devices = bonded
        val chosen = pickDefault(bonded)
        selectedAddress = chosen?.address
        devicesExpanded = chosen == null && bonded.isNotEmpty()
        if (chosen != null) {
            prefs.edit().putString("last_bt_addr", chosen.address).apply()
            output = "Выбран: ${chosen.name ?: chosen.address}"
        } else {
            output = "Спаренные Bluetooth-устройства не найдены."
        }
    }

    fun sendToAi(note: String, fallbackSymptom: String, snap: JSONObject, failPrefix: String) {
        scope.launch {
            runCatching {
                AiClient.analyze(note + symptom.ifBlank { fallbackSymptom }, snap)
            }.onSuccess { advice ->
                output = advice
            }.onFailure { err ->
                output = "$failPrefix (${err.message}). Нажми «Посмотреть лог»."
            }
            busy = false
        }
    }

    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) loadPaired() else output = "Нужно разрешение Bluetooth для чтения спаренных устройств."
    }

    if (showWelcome) {
        AlertDialog(
            onDismissRequest = { showWelcome = false },
            title = { Text("Добро пожаловать в RemDoc") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "1. Вставь ELM327 в разъём OBD-II, включи зажигание и спарь адаптер в настройках Bluetooth.\n" +
                            "2. Выбери адаптер и режим проверки (или «Автомобиль не заводится?»).\n" +
                            "3. Опиши машину и всю историю проблемы своими словами.\n" +
                            "4. Запусти проверку и получи план дальнейших действий.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().clickable { dontShowAgain = !dontShowAgain }
                    ) {
                        Checkbox(checked = dontShowAgain, onCheckedChange = { dontShowAgain = it })
                        Text("Больше не показывать", style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (dontShowAgain) prefs.edit().putBoolean("hide_welcome", true).apply()
                    showWelcome = false
                }) { Text("ОК") }
            }
        )
    }

    if (showConnectHelp) {
        AlertDialog(
            onDismissRequest = { showConnectHelp = false },
            title = { Text("Как подключить ELM327") },
            text = {
                Text(
                    "1. Вставь адаптер в разъём OBD-II (обычно под рулём или у левой ноги водителя) и включи зажигание.\n" +
                        "2. Открой Настройки → Bluetooth и спарь устройство (OBDII, ELM327, Vgate). PIN: 1234 или 0000.\n" +
                        "3. Вернись в RemDoc и нажми «Обновить список ELM327».\n" +
                        "4. Закрой Torque / Car Scanner, чтобы адаптер не был занят, и проверь, что это Bluetooth Classic.",
                    style = MaterialTheme.typography.bodySmall
                )
            },
            confirmButton = { Button(onClick = { showConnectHelp = false }) { Text("Понятно") } }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("RemDoc", style = MaterialTheme.typography.headlineSmall)
            TextButton(onClick = { showConnectHelp = true }) { Text("? Как подключить") }
        }

        OutlinedButton(
            onClick = {
                val needPerm = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                    ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) !=
                    PackageManager.PERMISSION_GRANTED
                if (needPerm) permLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT) else loadPaired()
            },
            modifier = Modifier.fillMaxWidth()
        ) { Text("Обновить список ELM327") }

        if (devices.isNotEmpty()) {
            if (!devicesExpanded && selected != null) {
                val label = selected.name ?: selected.address
                Button(onClick = { devicesExpanded = true }, modifier = Modifier.fillMaxWidth()) {
                    Text("✓ $label (сменить)")
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    devices.forEach { dev ->
                        val label = dev.name ?: dev.address
                        val selectAction = {
                            selectedAddress = dev.address
                            devicesExpanded = false
                            prefs.edit().putString("last_bt_addr", dev.address).apply()
                            output = "Выбран: $label (${dev.address})"
                        }
                        if (dev.address == selectedAddress) {
                            Button(onClick = selectAction, modifier = Modifier.fillMaxWidth()) { Text("✓ $label") }
                        } else {
                            OutlinedButton(onClick = selectAction, modifier = Modifier.fillMaxWidth()) { Text(label) }
                        }
                    }
                }
            }
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val pickMode = { sec: Int ->
                noStartMode = false
                ignitionSnap = null
                durationSec = sec
                prefs.edit().putInt("duration_sec", sec).apply()
            }
            val idleActive = !noStartMode && durationSec == 15
            val accelActive = !noStartMode && durationSec == 25
            if (idleActive) {
                Button(onClick = { pickMode(15) }, modifier = Modifier.weight(1f)) { Text("✓ ХХ 15 сек") }
            } else {
                OutlinedButton(onClick = { pickMode(15) }, modifier = Modifier.weight(1f)) { Text("ХХ 15 сек") }
            }
            if (accelActive) {
                Button(onClick = { pickMode(25) }, modifier = Modifier.weight(1f)) { Text("✓ Разгон 25 сек") }
            } else {
                OutlinedButton(onClick = { pickMode(25) }, modifier = Modifier.weight(1f)) { Text("Разгон 25 сек") }
            }
        }

        TextButton(
            onClick = {
                noStartMode = !noStartMode
                ignitionSnap = null
                if (noStartMode) {
                    output = "Режим незапуска: включи зажигание (стартер не крути) и нажми «Этап 1: Опрос на зажигании»."
                }
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(if (noStartMode) "✓ Автомобиль не заводится (скрыть)" else "Автомобиль не заводится?")
        }

        if (noStartMode) {
            Text(
                "1. Включи зажигание без прокрутки стартера — RemDoc считает ошибки, стоп-кадр, АКБ и датчики.\n" +
                    "2. Если стартер крутит, нажми «Этап 2» и покрути двигатель 5 секунд (обороты, давление топлива, дроссель и повторное чтение ошибок ДПРВ/ДПКВ).",
                style = MaterialTheme.typography.bodySmall
            )
        }

        OutlinedTextField(
            value = carInfo,
            onValueChange = {
                carInfo = it
                prefs.edit().putString("car_info", it).apply()
            },
            label = { Text("Автомобиль") },
            placeholder = { Text("Ниссан Патфайндер 2011, 2.5 дизель, 190 л.с., АКПП") },
            supportingText = { Text("В свободной форме: марка, модель, год, мотор, топливо, КПП") },
            modifier = Modifier.fillMaxWidth()
        )

        OutlinedTextField(
            value = symptom,
            onValueChange = {
                symptom = it
                prefs.edit().putString("symptom", it).apply()
            },
            label = { Text("Описание проблемы") },
            placeholder = { Text("Когда началось, условия, ошибки и что уже меняли") },
            supportingText = { Text("Опиши проблему и предысторию максимально полно своими словами") },
            minLines = 3,
            maxLines = 6,
            modifier = Modifier.fillMaxWidth()
        )

        if (noStartMode) {
            Button(
                enabled = !busy && selected != null,
                onClick = {
                    val dev = selected ?: return@Button
                    busy = true; rawJson = ""; showLog = false; ignitionSnap = null
                    output = "Этап 1: опрашиваю ошибки и датчики на зажигании..."
                    scope.launch {
                        runCatching { Elm327Engine(dev).scanIgnitionOnly(carInfo.ifBlank { "не указано" }) }
                            .onSuccess { snap ->
                                ignitionSnap = snap
                                rawJson = snap.toString(2)
                                output = "Этап 1 готов. Если стартер крутит — нажми «Этап 2» и покрути 5 сек."
                            }
                            .onFailure { err -> output = "Ошибка этапа 1: ${err.message}" }
                        busy = false
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text(if (busy) "Идёт опрос..." else "Этап 1: Опрос на зажигании") }

            ignitionSnap?.let { stage1 ->
                Button(
                    enabled = !busy && selected != null,
                    onClick = {
                        val dev = selected ?: return@Button
                        busy = true; showLog = false
                        output = "Крути стартером 5 секунд..."
                        scope.launch {
                            runCatching {
                                val crank = Elm327Engine(dev).scanCranking(5)
                                JSONObject().put("mode", "no_start_full")
                                    .put("ignition_stage", stage1)
                                    .put("crank_stage", crank)
                            }.onSuccess { combined ->
                                rawJson = combined.toString(2)
                                sendToAi("[Не заводится, стартер крутит] ", "не запускается", combined, "Ошибка сети")
                            }.onFailure { err ->
                                output = "Ошибка этапа 2: ${err.message}"
                                busy = false
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Этап 2: Покрутить стартером 5 сек") }

                OutlinedButton(
                    enabled = !busy,
                    onClick = {
                        busy = true; showLog = false; rawJson = stage1.toString(2)
                        output = "Отправляю снимок зажигания..."
                        sendToAi("[Не заводится, стартер не крутит] ", "нет прокрутки", stage1, "Ошибка сети")
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Стартер не крутит — разобрать сейчас") }
            }
        } else {
            Button(
                enabled = !busy && selected != null,
                onClick = {
                    val dev = selected ?: return@Button
                    busy = true; rawJson = ""; showLog = false
                    output = "Снимаю $durationSec сек параметров..."
                    scope.launch {
                        runCatching { Elm327Engine(dev).scanSnapshot(carInfo.ifBlank { "не указано" }, durationSec) }
                            .onSuccess { snap ->
                                rawJson = snap.toString(2)
                                val note = if (durationSec == 25) "[Разгон] " else "[ХХ] "
                                sendToAi(note, "общая проверка", snap, "Снимок снят, но сервер недоступен")
                            }
                            .onFailure { err -> output = "Ошибка: ${err.message}"; busy = false }
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text(if (busy) "Идёт диагностика..." else "Проверить автомобиль") }
        }

        OutlinedButton(
            enabled = !busy,
            onClick = {
                busy = true; showLog = false
                val demoSnap = buildDemoSnapshot(carInfo, durationSec)
                rawJson = demoSnap.toString(2)
                output = "Отправляю демо-снимок..."
                sendToAi("", "раз в неделю P0093", demoSnap, "Сервер анализа недоступен")
            },
            modifier = Modifier.fillMaxWidth()
        ) { Text("Тест без авто (демо-снимок)") }

        Text(output, style = MaterialTheme.typography.bodyMedium)

        if (rawJson.isNotEmpty()) {
            OutlinedButton(onClick = { showLog = !showLog }, modifier = Modifier.fillMaxWidth()) {
                Text(if (showLog) "Скрыть лог" else "Посмотреть лог")
            }
            if (showLog) {
                Text(rawJson, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace))
            }
        }
    }
}
