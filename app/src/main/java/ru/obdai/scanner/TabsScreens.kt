package ru.obdai.scanner

import android.bluetooth.BluetoothDevice
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

@Composable
fun LiveParamsTab(device: BluetoothDevice?, busy: Boolean, onBusyChange: (Boolean) -> Unit) {
    val scope = rememberCoroutineScope()
    var rows by remember { mutableStateOf<List<Triple<String, String, String>>>(emptyList()) }
    var status by remember { mutableStateOf("Нажми «Обновить датчики», чтобы считать текущие показатели.") }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Button(
            enabled = !busy && device != null,
            shape = FieldRadius,
            onClick = {
                val dev = device ?: return@Button
                onBusyChange(true); status = "Читаю датчики..."
                scope.launch {
                    runCatching { Elm327Engine(dev).readLiveTable() }
                        .onSuccess { rows = it; status = if (it.isEmpty()) "Датчики не ответили." else "Показания обновлены." }
                        .onFailure { status = friendlyObdError(it) }
                    onBusyChange(false)
                }
            },
            modifier = Modifier.fillMaxWidth().height(48.dp)
        ) { Text("Обновить датчики") }
        Text(status, style = MaterialTheme.typography.bodySmall, color = RemDocColors.Muted)
        if (rows.isNotEmpty()) {
            Card(shape = CardRadius, colors = remDocCardColors(), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    rows.forEachIndexed { index, (label, value, unit) ->
                        if (index > 0) HorizontalDivider(color = RemDocColors.Border)
                        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                            Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                            val formatted = if (unit.isNotBlank()) "$value $unit" else value
                            Text(formatted, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = RemDocColors.Primary)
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
    var status by remember { mutableStateOf("Нажми «Прочитать ошибки» при включённом зажигании.") }
    var askClear by remember { mutableStateOf(false) }

    if (askClear) {
        AlertDialog(
            onDismissRequest = { askClear = false },
            title = { Text("Сбросить ошибки ЭБУ?") },
            text = {
                Text(
                    "Коды будут очищены из памяти блока, а текущий список сохранится ниже как архив. " +
                        "Сбрасывайте ошибки только после фиксации причин.",
                    style = MaterialTheme.typography.bodySmall
                )
            },
            dismissButton = { TextButton(onClick = { askClear = false }) { Text("Отмена") } },
            confirmButton = {
                Button(onClick = {
                    askClear = false
                    val dev = device ?: return@Button
                    val before = (stored + pending).distinct()
                    onBusyChange(true); status = "Сбрасываю ошибки..."
                    scope.launch {
                        runCatching { Elm327Engine(dev).clearDtcs() }
                            .onSuccess {
                                if (before.isNotEmpty()) onArchiveErased(before)
                                stored = emptyList(); pending = emptyList()
                                status = "Коды сброшены. Предыдущие сохранены в архив ниже."
                            }
                            .onFailure { status = friendlyObdError(it) }
                        onBusyChange(false)
                    }
                }) { Text("Сбросить") }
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
                    onBusyChange(true); status = "Читаю коды неисправностей..."
                    scope.launch {
                        runCatching { Elm327Engine(dev).readDtcLists() }
                            .onSuccess { (s, p) ->
                                stored = s; pending = p
                                status = if (s.isEmpty() && p.isEmpty()) "Активных и ожидающих ошибок нет." else "Чтение завершено."
                            }
                            .onFailure { status = friendlyObdError(it) }
                        onBusyChange(false)
                    }
                },
                modifier = Modifier.weight(1f).height(48.dp)
            ) { Text("Прочитать ошибки") }
            OutlinedButton(
                enabled = !busy && device != null && (stored.isNotEmpty() || pending.isNotEmpty()),
                shape = FieldRadius,
                onClick = { askClear = true },
                modifier = Modifier.height(48.dp)
            ) { Text("Сбросить") }
        }
        Text(status, style = MaterialTheme.typography.bodySmall, color = RemDocColors.Muted)
        DtcGroupCard("Активные (сохранённые)", stored)
        DtcGroupCard("Ожидающие (неподтверждённые)", pending)
        if (erasedArchive.isNotEmpty()) {
            Card(shape = CardRadius, colors = remDocCardColors(), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Сброшенные перед диагностикой", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = RemDocColors.Ink)
                    Text(erasedArchive.joinToString(", "), style = MaterialTheme.typography.bodyMedium, color = RemDocColors.Primary)
                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                        Text("Передать их в ИИ-разбор", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        Switch(checked = includeErased, onCheckedChange = onToggleIncludeErased)
                    }
                }
            }
        }
    }
}
@Composable
private fun DtcGroupCard(title: String, codes: List<String>) {
    Card(shape = CardRadius, colors = remDocCardColors(), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = RemDocColors.Ink)
            if (codes.isEmpty()) {
                Text("Нет кодов", style = MaterialTheme.typography.bodySmall, color = RemDocColors.Muted)
            } else {
                codes.forEach { code ->
                    Surface(
                        shape = FieldRadius,
                        color = RemDocColors.InputFill,
                        border = BorderStroke(1.dp, RemDocColors.Border),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(code, Modifier.padding(horizontal = 12.dp, vertical = 8.dp), fontWeight = FontWeight.SemiBold, color = RemDocColors.Ink)
                    }
                }
            }
        }
    }
}

@Composable
fun MoreTab(
    deviceId: String,
    lastRawLog: String,
    walletBalance: Int,
    historyCount: Int,
    onOpenWallet: () -> Unit,
    onOpenHistory: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var feedbackOpen by remember { mutableStateOf(false) }
    var feedbackText by remember { mutableStateOf("") }
    var includeLog by remember { mutableStateOf(true) }
    var sending by remember { mutableStateOf(false) }
    var feedbackStatus by remember { mutableStateOf("") }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Card(shape = CardRadius, colors = remDocCardColors(), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Кошелёк и балансы", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = RemDocColors.Ink)
                Text("Текущий остаток: $walletBalance ₽ • стоимость 1 диагностики: 49 ₽", fontSize = 13.sp, color = RemDocColors.Muted)
                Button(onClick = onOpenWallet, shape = FieldRadius, modifier = Modifier.fillMaxWidth()) {
                    Text("Открыть кошелёк и тарифы")
                }
            }
        }
        Card(shape = CardRadius, colors = remDocCardColors(), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("История диагностик", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = RemDocColors.Ink)
                Text(
                    if (historyCount > 0) "Сохранено разборов на устройстве: $historyCount"
                    else "Здесь сохраняются все выполненные разборы со всеми шагами и рекомендациями.",
                    fontSize = 13.sp,
                    color = RemDocColors.Muted
                )
                OutlinedButton(onClick = onOpenHistory, shape = FieldRadius, modifier = Modifier.fillMaxWidth()) {
                    Text("Открыть историю диагностик")
                }
            }
        }
        Card(shape = CardRadius, colors = remDocCardColors(), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Поддержка и обратная связь", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = RemDocColors.Ink)
                Text(
                    "Если сканер не подключился, параметры прочитались неверно или ответ показался странным — напишите нам.",
                    fontSize = 12.5.sp,
                    lineHeight = 17.sp,
                    color = RemDocColors.Muted
                )
                if (!feedbackOpen) {
                    OutlinedButton(onClick = { feedbackOpen = true; feedbackStatus = "" }, shape = FieldRadius, modifier = Modifier.fillMaxWidth()) {
                        Text("Сообщить о проблеме")
                    }
                } else {
                    OutlinedTextField(
                        value = feedbackText,
                        onValueChange = { feedbackText = it },
                        placeholder = { Text("Опишите, что пошло не так, и укажите марку авто", fontSize = 13.sp) },
                        shape = FieldRadius,
                        colors = remDocFieldColors(),
                        minLines = 3,
                        maxLines = 5,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (lastRawLog.isNotEmpty()) {
                        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                            Text("Прикрепить технический лог последнего замера", fontSize = 12.5.sp, modifier = Modifier.weight(1f))
                            Switch(checked = includeLog, onCheckedChange = { includeLog = it })
                        }
                    }
                    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
                        Button(
                            enabled = !sending && feedbackText.isNotBlank(),
                            shape = FieldRadius,
                            onClick = {
                                sending = true; feedbackStatus = ""
                                scope.launch {
                                    val ok = AiClient.sendFeedback(deviceId, feedbackText.trim(), if (includeLog) lastRawLog else "")
                                    sending = false
                                    if (ok) {
                                        feedbackText = ""
                                        feedbackOpen = false
                                        feedbackStatus = "Сообщение отправлено. Спасибо за помощь в улучшении RemDoc!"
                                    } else {
                                        feedbackStatus = "Не удалось отправить — проверьте интернет и повторите."
                                    }
                                }
                            },
                            modifier = Modifier.weight(1f)
                        ) { Text(if (sending) "Отправляю..." else "Отправить") }
                        TextButton(enabled = !sending, onClick = { feedbackOpen = false }) { Text("Отмена") }
                    }
                }
                if (feedbackStatus.isNotEmpty()) {
                    Text(feedbackStatus, fontSize = 12.5.sp, color = Color(0xFF16A34A))
                }
            }
        }
        Card(shape = CardRadius, colors = remDocCardColors(), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("О приложении RemDoc", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = RemDocColors.Ink)
                Text("Диагностика автомобиля по OBD-II с ИИ-разбором причин и пошаговым планом проверки.", fontSize = 13.sp, color = RemDocColors.Muted)
                Text(
                    "Рекомендации носят справочный характер и не заменяют очную диагностику. Все упоминания стандартов и совместимости используются исключительно в информационных целях.",
                    fontSize = 11.5.sp,
                    lineHeight = 16.sp,
                    color = RemDocColors.Muted
                )
            }
        }
    }
}
