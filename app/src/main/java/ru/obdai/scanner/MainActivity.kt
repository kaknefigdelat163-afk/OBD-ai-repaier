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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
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
    var selected by remember { mutableStateOf<BluetoothDevice?>(null) }
    var carInfo by remember { mutableStateOf("") }
    var symptom by remember { mutableStateOf("") }
    var apiKey by remember { mutableStateOf(prefs.getString("api_key", "") ?: "") }
    var output by remember { mutableStateOf("Спарь ELM327 в настройках Bluetooth и нажми «Обновить список».") }
    var busy by remember { mutableStateOf(false) }

    fun loadPaired() {
        val mgr = context.getSystemService(BluetoothManager::class.java)
        val bonded = mgr?.adapter?.bondedDevices?.toList().orEmpty()
        devices = bonded
        if (selected == null) selected = bonded.firstOrNull()
        output = if (bonded.isEmpty()) "Спаренные Bluetooth-устройства не найдены." else "Выбран: ${selected?.name}"
    }

    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) loadPaired() else output = "Нужно разрешение Bluetooth для чтения спаренных устройств."
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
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
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                devices.take(3).forEach { dev ->
                    OutlinedButton(onClick = { selected = dev }) {
                        Text(dev.name ?: dev.address)
                    }
                }
            }
        }

        OutlinedTextField(
            value = carInfo,
            onValueChange = { carInfo = it },
            label = { Text("Авто (марка, год, мотор, топливо)") },
            modifier = Modifier.fillMaxWidth()
        )

        OutlinedTextField(
            value = symptom,
            onValueChange = { symptom = it },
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
                output = "Подключаюсь к ${dev.name} и снимаю 15 секунд параметров..."
                scope.launch {
                    runCatching {
                        val snap = Elm327Engine(dev).scanSnapshot(carInfo.ifBlank { "не указано" })
                        if (apiKey.isBlank()) {
                            "Снимок снят (добавь API-ключ для разбора ИИ):\n$snap"
                        } else {
                            val advice = AiClient.analyze(
                                apiKey.trim(),
                                symptom.ifBlank { "общая проверка" },
                                snap
                            )
                            "$advice\n\n---\nJSON:\n$snap"
                        }
                    }.onSuccess {
                        output = it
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
    }
}
