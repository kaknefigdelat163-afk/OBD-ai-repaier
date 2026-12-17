package ru.obdai.scanner

import android.bluetooth.BluetoothDevice
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

@Composable
fun LiveParamsTab(device: BluetoothDevice?, busy: Boolean, onBusyChange: (Boolean) -> Unit) {
    val scope = rememberCoroutineScope()
    var rows by remember { mutableStateOf<List<Triple<String, String, String>>>(emptyList()) }
    var note by remember { mutableStateOf("Нажми «Обновить», чтобы прочитать поддерживаемые датчики.") }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
            Button(
                enabled = !busy && device != null,
                shape = FieldRadius,
                onClick = {
                    val dev = device ?: return@Button
                    onBusyChange(true); note = "Опрашиваю датчики..."
                    scope.launch {
                        runCatching { Elm327Engine(dev).readLiveTable() }
                            .onSuccess { rows = it; note = "Прочитано параметров: ${it.size}." }
                            .onFailure { note = "Ошибка: ${it.message}" }
                        onBusyChange(false)
                    }
                },
                modifier = Modifier.weight(1f)
            ) { Text("Обновить") }
            OutlinedButton(
                enabled = !busy,
                shape = FieldRadius,
                onClick = {
                    rows = listOf(
                        Triple("Напряжение АКБ", "14.2", "В"),
                        Triple("Обороты двигателя", "668.35", "об/мин"),
                        Triple("Температура ОЖ", "40.0", "°C"),
                        Triple("Температура на впуске", "4.0", "°C"),
                        Triple("Давление во впуске", "104.2", "кПа"),
                        Triple("Расход воздуха (MAF)", "13.4", "г/с"),
                        Triple("Давление в рампе", "282.92", "бар")
                    )
                    note = "Показаны демо-значения."
                }
            ) { Text("Демо") }
        }
        Text(note, style = MaterialTheme.typography.bodySmall, color = RemDocColors.Muted)
        if (rows.isNotEmpty()) {
            Card(shape = CardRadius, colors = remDocCardColors(), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth()) {
                        Text("Название", Modifier.weight(1.7f), style = MaterialTheme.typography.labelMedium, color = RemDocColors.Muted)
                        Text("Значение", Modifier.weight(0.8f), style = MaterialTheme.typography.labelMedium, color = RemDocColors.Muted)
                        Text("Ед.", Modifier.weight(0.6f), style = MaterialTheme.typography.labelMedium, color = RemDocColors.Muted)
                    }
                    HorizontalDivider()
                    rows.forEach { (name, value, unit) ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(name, Modifier.weight(1.7f), style = MaterialTheme.typography.bodySmall)
                            Text(value, Modifier.weight(0.8f), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                            Text(unit, Modifier.weight(0.6f), style = MaterialTheme.typography.bodySmall, color = RemDocColors.Muted)
                        }
                    }
                }
            }
        }
    }
}
