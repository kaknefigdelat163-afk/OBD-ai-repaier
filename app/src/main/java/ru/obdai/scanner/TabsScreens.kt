package ru.obdai.scanner

import android.bluetooth.BluetoothDevice
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

private val ENGINE_FUEL_OPTIONS = listOf("Бензин", "Дизель", "Газ / ГБО", "Гибрид")

private fun guidelineForPid(pid: String, fuelType: String): String? {
    val isDiesel = fuelType == "Дизель"
    return when (pid) {
        "rpm" -> "Прогретый ХХ: 650–900 об/мин (на холодную выше)"
        "coolant" -> "Рабочая зона: 80–102 °C (тревога > 108 °C)"
        "load" -> "Справочно (зависит от потребителей)"
        "ctrl_mod_v", "battery_v" -> "На заведённом авто: 13.4–14.8 В (тревога < 12.5 / > 15.2 В)"
        "stft_b1", "stft_b2" -> if (isDiesel) "Не применяется на дизеле"
        else "Ориентир: -10 … +10 % (тревога за ±20 %)"
        "ltft_b1", "ltft_b2" -> if (isDiesel) "Не применяется на дизеле"
        else "Ориентир: -10 … +10 % (тревога за ±20 %)"
        "map" -> if (isDiesel) "Ориентир ХХ: 0.70–1.05 бар (зависит от EGR/заслонки)"
        else "Ориентир ХХ: 0.25–0.45 бар"
        "baro" -> "Справочно (зависит от погоды и высоты)"
        "maf" -> "Бензин ~1.2–1.5 г/с на 1 л; дизель 6–25 г/с (зависит от объёма и EGR)"
        "rail_press" -> if (isDiesel) "Справочно (зависит от системы Common Rail)"
        else "Справочно (зависит от модификации GDI/TSI)"
        "fuel_press" -> if (isDiesel) "Не применяется на дизеле"
        else "Справочно (низкий контур)"
        "throttle" -> "Справочно (зависит от типа дросселя и EGR)"
        "timing" -> if (isDiesel) "Не применяется на дизеле"
        else "Справочно (меняется на ХХ для стабилизации)"
        "iat" -> "Справочно (зависит от погоды; тревога > 70 °C)"
        "fuel_lvl" -> "Справочно"
        "speed" -> "Справочно (0 км/ч на стоянке)"
        else -> null
    }
}

private fun isEmergencyValue(pid: String, valueStr: String, fuelType: String): Boolean {
    val num = valueStr.replace(",", ".").toDoubleOrNull() ?: return false
    val isDiesel = fuelType == "Дизель"
    return when (pid) {
        "coolant" -> num > 108.0
        "iat" -> num > 70.0
        "ctrl_mod_v", "battery_v" -> num < 12.5 || num > 15.2
        "stft_b1", "stft_b2", "ltft_b1", "ltft_b2" -> !isDiesel && (num < -20.0 || num > 20.0)
        else -> false
    }
}

@Composable
private fun FreeBadge(text: String) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = Color(0xFFECFDF5),
        border = BorderStroke(1.dp, Color(0xFFA7F3D0)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = text,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = Color(0xFF065F46),
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
        )
    }
}

@Composable
private fun DiagPromoCard(text: String, onClick: () -> Unit) {
    Surface(
        shape = CardRadius,
        color = RemDocColors.Card,
        border = BorderStroke(1.dp, RemDocColors.Border),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)
    ) {
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
            Box(Modifier.width(3.dp).fillMaxHeight().background(RemDocColors.Primary))
            Text(
                text = text,
                fontSize = 12.5.sp,
                lineHeight = 18.sp,
                color = RemDocColors.Ink,
                modifier = Modifier.padding(12.dp)
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LiveParamsTab(
    device: BluetoothDevice?,
    busy: Boolean,
    streaming: Boolean,
    rows: List<LivePidRow>,
    status: String,
    testerMode: Boolean,
    fuelType: String,
    fuelAutoDetected: Boolean,
    fuelLocked: Boolean,
    onFuelTypeChange: (String) -> Unit,
    onToggleStream: () -> Unit,
    onShowDemo: () -> Unit,
    onGoToDiag: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        FreeBadge("Показания датчиков в реальном времени • бесплатно")

        Card(shape = CardRadius, colors = remDocCardColors(), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    Arrangement.SpaceBetween,
                    Alignment.CenterVertically
                ) {
                    Text(
                        "Выберите тип двигателя",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = RemDocColors.Ink,
                        modifier = Modifier.weight(1f)
                    )
                    if (fuelLocked) {
                        Text("Зафиксировано", fontSize = 11.sp, color = RemDocColors.Muted)
                    } else if (fuelAutoDetected && fuelType.isNotBlank()) {
                        Text(
                            "определено по ЭБУ",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            color = RemDocColors.OkDot
                        )
                    }
                }
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ENGINE_FUEL_OPTIONS.forEach { fuel ->
                        FilterChip(
                            selected = fuelType == fuel,
                            enabled = !fuelLocked,
                            colors = remDocChipColors(),
                            onClick = { onFuelTypeChange(if (fuelType == fuel) "" else fuel) },
                            label = { Text(fuel, fontSize = 12.5.sp, maxLines = 1, softWrap = false) }
                        )
                    }
                }
                if (fuelType.isBlank()) {
                    Text(
                        "Выберите тип двигателя вручную или подключите адаптер — приложение попробует определить его по ЭБУ автоматически.",
                        fontSize = 11.5.sp,
                        lineHeight = 16.sp,
                        color = RemDocColors.Muted
                    )
                }
            }
        }

        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Button(
                enabled = (!busy || streaming) && device != null,
                shape = FieldRadius,
                colors = if (streaming) {
                    ButtonDefaults.buttonColors(containerColor = RemDocColors.Danger, contentColor = Color.White)
                } else {
                    ButtonDefaults.buttonColors()
                },
                onClick = onToggleStream,
                modifier = Modifier.weight(1f).height(48.dp)
            ) {
                Text(
                    if (streaming) "Остановить поток" else "Поток (Live)",
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (testerMode) {
                OutlinedButton(
                    enabled = !busy || streaming,
                    shape = CircleShape,
                    contentPadding = PaddingValues(0.dp),
                    onClick = onShowDemo,
                    modifier = Modifier.size(48.dp)
                ) { Text("Д", fontWeight = FontWeight.Bold) }
            }
        }

        if (status.isNotBlank()) {
            Text(status, style = MaterialTheme.typography.bodySmall, color = RemDocColors.Muted)
        }

        if (rows.isNotEmpty()) {
            Card(shape = CardRadius, colors = remDocCardColors(), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    rows.forEachIndexed { index, row ->
                        if (index > 0) HorizontalDivider(color = RemDocColors.Border)
                        val hint = guidelineForPid(row.pid, fuelType)
                        val emergency = isEmergencyValue(row.pid, row.value, fuelType)
                        val valueColor = if (emergency) RemDocColors.Danger else RemDocColors.Primary
                        Row(
                            Modifier.fillMaxWidth(),
                            Arrangement.SpaceBetween,
                            Alignment.CenterVertically
                        ) {
                            Column(
                                Modifier.weight(1f).padding(end = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    row.label,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = RemDocColors.Ink
                                )
                                if (hint != null) {
                                    Text(
                                        hint,
                                        fontSize = 11.5.sp,
                                        lineHeight = 15.sp,
                                        color = if (emergency) RemDocColors.Danger else RemDocColors.Muted
                                    )
                                }
                            }
                            val formatted = if (row.unit.isNotBlank()) "${row.value} ${row.unit}" else row.value
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = valueColor.copy(alpha = 0.10f)
                            ) {
                                Text(
                                    formatted,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = valueColor,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                )
                            }
                        }
                    }
                }
            }

            DiagPromoCard(
                text = "Нормы зависят от объёма, наддува и прошивки ЭБУ. Точные эталонные значения именно под ваш двигатель и поиск скрытых отклонений доступны в разделе Глубокая диагностика ›",
                onClick = onGoToDiag
            )
        }
    }
}

@Composable
fun DtcTab(
    device: BluetoothDevice?,
    busy: Boolean,
    testerMode: Boolean,
    stored: List<String>,
    pending: List<String>,
    status: String,
    erasedArchive: List<String>,
    includeErased: Boolean,
    onToggleIncludeErased: (Boolean) -> Unit,
    onReadDtcs: () -> Unit,
    onClearDtcs: () -> Unit,
    onShowDemo: () -> Unit,
    onGoToDiag: () -> Unit
) {
    var askClear by remember { mutableStateOf(false) }

    if (askClear) {
        AlertDialog(
            onDismissRequest = { askClear = false },
            containerColor = RemDocColors.Card,
            title = { Text("Сбросить ошибки ЭБУ?") },
            text = {
                Text(
                    "Коды будут очищены из памяти блока, а текущий список сохранится ниже как архив. " +
                        "Сбрасывать лучше при включённом зажигании и заглушённом двигателе, только после фиксации причин.",
                    style = MaterialTheme.typography.bodySmall
                )
            },
            dismissButton = { TextButton(onClick = { askClear = false }) { Text("Отмена") } },
            confirmButton = {
                Button(onClick = {
                    askClear = false
                    onClearDtcs()
                }) { Text("Сбросить") }
            }
        )
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        FreeBadge("Чтение и сброс кодов неисправностей • бесплатно")

        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Button(
                enabled = !busy && device != null,
                shape = FieldRadius,
                contentPadding = PaddingValues(horizontal = 12.dp),
                onClick = onReadDtcs,
                modifier = Modifier.weight(1f).height(48.dp)
            ) { Text("Прочитать", maxLines = 1, softWrap = false) }
            OutlinedButton(
                enabled = !busy && (device != null || testerMode) && (stored.isNotEmpty() || pending.isNotEmpty()),
                shape = FieldRadius,
                contentPadding = PaddingValues(horizontal = 12.dp),
                onClick = { askClear = true },
                modifier = Modifier.height(48.dp)
            ) { Text("Сбросить", maxLines = 1, softWrap = false) }
            if (testerMode) {
                OutlinedButton(
                    enabled = !busy,
                    shape = CircleShape,
                    contentPadding = PaddingValues(0.dp),
                    onClick = onShowDemo,
                    modifier = Modifier.size(48.dp)
                ) { Text("Д", fontWeight = FontWeight.Bold) }
            }
        }

        if (status.isNotBlank()) {
            Text(status, style = MaterialTheme.typography.bodySmall, color = RemDocColors.Muted)
        }

        DtcGroupCard("Активные (сохранённые)", stored)
        DtcGroupCard("Ожидающие (неподтверждённые)", pending)

        if (stored.isNotEmpty() || pending.isNotEmpty()) {
            DiagPromoCard(
                text = "Код ошибки указывает только на узел, но не называет виновника. Проверить датчики в работе и найти точную причину — Перейти в Разбор ›",
                onClick = onGoToDiag
            )
        }

        if (erasedArchive.isNotEmpty()) {
            Card(shape = CardRadius, colors = remDocCardColors(), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Сброшенные перед диагностикой",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = RemDocColors.Ink
                    )
                    Text(
                        erasedArchive.joinToString(", "),
                        style = MaterialTheme.typography.bodyMedium,
                        color = RemDocColors.Primary
                    )
                    Row(
                        Modifier.fillMaxWidth(),
                        Arrangement.SpaceBetween,
                        Alignment.CenterVertically
                    ) {
                        Text(
                            "Передать их в разбор",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f)
                        )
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
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
                        Column(
                            Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                code,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = RemDocColors.DeepBlue
                            )
                            Text(
                                DtcDictionary.describe(code),
                                fontSize = 12.5.sp,
                                lineHeight = 17.sp,
                                color = RemDocColors.Ink
                            )
                        }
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
    isVip: Boolean = false,
    historyCount: Int,
    testerMode: Boolean,
    onToggleTesterMode: () -> Unit,
    onOpenWallet: () -> Unit,
    onOpenHistory: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var feedbackOpen by remember { mutableStateOf(false) }
    var feedbackText by remember { mutableStateOf("") }
    var includeLog by remember { mutableStateOf(true) }
    var sending by remember { mutableStateOf(false) }
    var feedbackStatus by remember { mutableStateOf("") }
    var aboutTapCount by remember { mutableIntStateOf(0) }
    var testerNotice by remember { mutableStateOf("") }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Card(shape = CardRadius, colors = remDocCardColors(), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Кошелёк и балансы", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = RemDocColors.Ink)
                Text(
                    if (isVip) {
                        "Статус: Безлимит (VIP) • остаток счёта: $walletBalance ₽\nПросмотр датчиков и кодов ошибок — бесплатно."
                    } else {
                        "Текущий остаток: $walletBalance ₽\n1 глубокая диагностика с полным разбором и доп. проверками = 49 ₽. Просмотр датчиков и кодов ошибок — бесплатно."
                    },
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                    color = RemDocColors.Muted
                )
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
                    OutlinedButton(
                        onClick = { feedbackOpen = true; feedbackStatus = "" },
                        shape = FieldRadius,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Сообщить о проблеме") }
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
                            Text(
                                "Прикрепить технический лог последнего замера",
                                fontSize = 12.5.sp,
                                modifier = Modifier.weight(1f)
                            )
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
                    Text(feedbackStatus, fontSize = 12.5.sp, color = RemDocColors.OkDot)
                }
            }
        }

        Card(shape = CardRadius, colors = remDocCardColors(), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    "О приложении RemDoc",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = RemDocColors.Ink,
                    modifier = Modifier.clickable {
                        aboutTapCount += 1
                        if (aboutTapCount >= 5) {
                            aboutTapCount = 0
                            val nextState = !testerMode
                            onToggleTesterMode()
                            testerNotice = if (nextState) "Режим тестировщика включён (кнопки Д активны)." else "Режим тестировщика выключен."
                        }
                    }
                )
                if (testerNotice.isNotEmpty()) {
                    Text(testerNotice, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = RemDocColors.Primary)
                }
                Text(
                    "Глубокая диагностика двигателя по OBD-II в разных режимах с пошаговым планом проверки.",
                    fontSize = 13.sp,
                    color = RemDocColors.Muted
                )
                Text(
                    "Приложение автоматически отправляет обезличенные технические отчёты о сбоях связи с диагностическим адаптером для повышения стабильности работы.",
                    fontSize = 11.5.sp,
                    lineHeight = 16.sp,
                    color = RemDocColors.Muted
                )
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
