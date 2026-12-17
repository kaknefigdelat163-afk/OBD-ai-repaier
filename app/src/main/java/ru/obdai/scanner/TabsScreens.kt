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
@Composable
fun DtcTab(
    device: BluetoothDevice?,
    busy: Boolean,
    erasedArchive: List<String>,
    includeErased: Boolean,
    onToggleIncludeErased: (Boolean) -> Unit,
    onArchiveErased: (List<String>) -> Unit,
    onBusyChange: (Boolean) -> Unit
) {
    val scope = rememberCoroutineScope()
    var stored by remember { mutableStateOf<List<String>>(emptyList()) }
    var pending by remember { mutableStateOf<List<String>>(emptyList()) }
    var confirmClear by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf("Нажми «Прочитать ошибки» при включённом зажигании.") }
    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Стереть ошибки?") },
            text = {
                Text(
                    "Стирать лучше при включённом зажигании и заглушённом двигателе. " +
                        "Коды сохранятся в локальный архив ниже, но не будут автоматически добавляться в разбор ИИ.",
                    style = MaterialTheme.typography.bodySmall
                )
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Отмена") } },
            confirmButton = {
                Button(onClick = {
                    val dev = device ?: return@Button
                    confirmClear = false; onBusyChange(true); note = "Стираю ошибки..."
                    val all = (stored + pending).distinct()
                    scope.launch {
                        runCatching { Elm327Engine(dev).clearDtcs() }
                            .onSuccess { ok ->
                                if (ok) {
                                    if (all.isNotEmpty()) onArchiveErased(all)
                                    stored = emptyList(); pending = emptyList()
                                    note = "Команда сброса принята. Коды перенесены в архив."
                                } else note = "Блок не подтвердил сброс (заглуши двигатель и оставь зажигание)."
                            }
                            .onFailure { note = "Ошибка: ${it.message}" }
                        onBusyChange(false)
                    }
                }) { Text("Стереть") }
            }
        )
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
            Button(
                enabled = !busy && device != null,
                shape = FieldRadius,
                onClick = {
                    val dev = device ?: return@Button
                    onBusyChange(true); note = "Читаю коды ошибок..."
                    scope.launch {
                        runCatching { Elm327Engine(dev).readDtcLists() }
                            .onSuccess { (s, p) ->
                                stored = s; pending = p
                                note = if (s.isEmpty() && p.isEmpty()) "Ошибок в памяти нет." else "Чтение завершено."
                            }
                            .onFailure { note = "Ошибка: ${it.message}" }
                        onBusyChange(false)
                    }
                },
                modifier = Modifier.weight(1f)
            ) { Text("Прочитать ошибки") }
            OutlinedButton(
                enabled = !busy && device != null,
                shape = FieldRadius,
                onClick = { confirmClear = true }
            ) { Text("Стереть") }
        }
        Text(note, style = MaterialTheme.typography.bodySmall, color = RemDocColors.Muted)
        Card(shape = CardRadius, colors = remDocCardColors(), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Подтверждённые (режим 03)", style = MaterialTheme.typography.titleSmall)
                Text(if (stored.isEmpty()) "Нет" else stored.joinToString(", "), style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(4.dp))
                Text("Ожидающие (режим 07)", style = MaterialTheme.typography.titleSmall)
                Text(if (pending.isEmpty()) "Нет" else pending.joinToString(", "), style = MaterialTheme.typography.bodySmall)
            }
        }
        if (erasedArchive.isNotEmpty()) {
            Card(shape = CardRadius, colors = remDocCardColors(), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Архив стёртых ошибок", style = MaterialTheme.typography.titleSmall)
                    Text(erasedArchive.joinToString(", "), style = MaterialTheme.typography.bodySmall, color = RemDocColors.Muted)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = includeErased, onCheckedChange = onToggleIncludeErased)
                        Text("Учитывать в разборе ИИ", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

@Composable
fun MoreTab() {
    Card(shape = CardRadius, colors = remDocCardColors(), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("RemDoc", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text("Версия сборки: 0.3", style = MaterialTheme.typography.bodySmall, color = RemDocColors.Muted)
            HorizontalDivider()
            Text("Условия и безопасность", style = MaterialTheme.typography.titleSmall)
            Text(
                "Рекомендации носят справочный характер и не заменяют очную диагностику. " +
                    "Любые работы с автомобилем выполняй только при наличии опыта и с соблюдением мер безопасности, " +
                    "а при сомнениях обратись на СТО.",
                style = MaterialTheme.typography.bodySmall,
                color = RemDocColors.Muted
            )
            HorizontalDivider()
            Text("Подписка и оплата", style = MaterialTheme.typography.titleSmall)
            Text("Раздел готовится к запуску.", style = MaterialTheme.typography.bodySmall, color = RemDocColors.Muted)
        }
    }
}
