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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.launch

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

@SuppressLint("MissingPermission")
@Composable
private fun ScannerScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { context.getSharedPreferences("obd_ai", 0) }

    var devices by remember { mutableStateOf<List<BluetoothDevice>>(emptyList()) }
    var selectedAddress by remember { mutableStateOf(prefs.getString("last_bt_addr", null)) }
    var carInfo by remember { mutableStateOf(prefs.getString("car_info", "") ?: "") }
    var symptom by remember { mutableStateOf(prefs.getString("symptom", "") ?: "") }
    var apiKey by remember { mutableStateOf(prefs.getString("api_key", "") ?: "") }
    var output by remember { mutableStateOf("Спарь ELM327 в настройках Bluetooth и нажми «Обновить список».") }
    var rawJson by remember { mutableStateOf("") }
    var showLog by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }

    val selected = devices.firstOrNull { it.address == selectedAddress }

    fun pickDefault(bonded: List<BluetoothDevice>): BluetoothDevice? {
        bonded.firstOrNull { it.address == selectedAddress }?.let { return it }
        val obdHints = listOf("OBD", "ELM", "VLINK", "VGATE", "SCAN")
        return bonded.firstOrNull { dev ->
            val upper = (dev.name ?: "").uppercase()
            obdHints.any { upper.contains(it) }
        } ?: bonded.firstOrNull()
    }

    fun loadPaired() {
        val mgr = context.getSystemService(BluetoothManager::class.java)
        val bonded = mgr?.adapter?.bondedDevices
            ?.toList()
            .orEmpty()
            .sortedBy { it.name ?: it.address }
        devices = bonded
        val chosen = pickDefault(bonded)
        selectedAddress = chosen?.address
        if (chosen != null) {
            prefs.edit().putString("last_bt_addr", chosen.address).apply()
            output = "Выбран: ${chosen.name ?: chosen.address}"
        } else {
            output = "Спаренные Bluetooth-устройства не найдены."
        }
    }

    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) loadPaired() else output = "Нужно разрешение Bluetooth для чтения спаренных устройств."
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
        Text("OBD-II AI Сканер", style = MaterialTheme.typography.headlineSmall)

        OutlinedButton(
            onClick = {
                val needPerm = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                    ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) !=
                    PackageManager.PERMISSION_GRANTED
                if (needPerm) permLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT) else loadPaired()
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Обновить список ELM327")
        }

        if (devices.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                devices.forEach { dev ->
                    val label = dev.name ?: dev.address
                    val isSelected = dev.address == selectedAddress
                    val selectAction = {
                        selectedAddress = dev.address
                        prefs.edit().putString("last_bt_addr", dev.address).apply()
                        output = "Выбран: $label (${dev.address})"
                    }
                    if (isSelected) {
                        Button(
                            onClick = selectAction,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("✓ $label")
                        }
                    } else {
                        OutlinedButton(
                            onClick = selectAction,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(label)
                        }
                    }
                }
            }
        }

        OutlinedTextField(
            value = carInfo,
            onValueChange = {
                carInfo = it
                prefs.edit().putString("car_info", it).apply()
            },
            label = { Text("Авто (марка, год, мотор, топливо)") },
            modifier = Modifier.fillMaxWidth()
        )

        OutlinedTextField(
            value = symptom,
            onValueChange = {
                symptom = it
                prefs.edit().putString("symptom", it).apply()
            },
            label = { Text("Что беспокоит") },
            modifier = Modifier.fillMaxWidth()
        )

        OutlinedTextField(
            value = apiKey,
            onValueChange = {
                apiKey = it
                prefs.edit().putString("api_key", it).apply()
            },
            label = { Text("DeepSeek API Key") },
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth()
        )

        Button(
            enabled = !busy && selected != null,
            onClick = {
                val dev = selected ?: return@Button
                busy = true
                rawJson = ""
                showLog = false
                output = "Подключаюсь к ${dev.name ?: dev.address} и снимаю 15 секунд параметров..."
                scope.launch {
                    runCatching {
                        val snap = Elm327Engine(dev).scanSnapshot(carInfo.ifBlank { "не указано" })
                        val formattedJson = snap.toString(2)
                        val text = if (apiKey.isBlank()) {
                            "Снимок снят. Добавь API-ключ для разбора ИИ или нажми «Посмотреть лог»."
                        } else {
                            AiClient.analyze(
                                apiKey.trim(),
                                symptom.ifBlank { "общая проверка" },
                                snap
                            )
                        }
                        text to formattedJson
                    }.onSuccess { (text, json) ->
                        output = text
                        rawJson = json
                    }.onFailure {
                        output = "Ошибка: ${it.message}"
                    }
                    busy = false
                }
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(if (busy) "Идёт опрос..." else "Снять снимок и разобрать с ИИ")
        }

        Text(output, style = MaterialTheme.typography.bodyMedium)

        if (rawJson.isNotEmpty()) {
            OutlinedButton(
                onClick = { showLog = !showLog },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(if (showLog) "Скрыть лог" else "Посмотреть лог")
            }

            if (showLog) {
                Text(
                    text = rawJson,
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
                )
            }
        }
    }
}
