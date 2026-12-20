package ru.obdai.scanner
import android.bluetooth.BluetoothDevice
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
private val ENGINE_FUEL_OPTIONS = listOf("Бензин", "Дизель", "Газ / ГБО", "Гибрид")
private data class IdleNormSpec(
    val rangeLabel: String,
    val min: Double? = null,
    val max: Double? = null
)
private fun idleNormForPid(pid: String, fuelType: String): IdleNormSpec? {
    val isDiesel = fuelType == "Дизель"
    return when (pid) {
        "rpm" -> if (isDiesel) IdleNormSpec("700–900 об/мин (прогретый ХХ)", 650.0, 950.0)
        else IdleNormSpec("650–850 об/мин (прогретый ХХ)", 600.0, 950.0)
        "coolant" -> if (isDiesel) IdleNormSpec("80–95 °C (рабочая температура)", 75.0, 102.0)
        else IdleNormSpec("85–102 °C (рабочая температура)", 80.0, 106.0)
        "load" -> if (isDiesel) IdleNormSpec("15–30 % (без потребителей)", 10.0, 38.0)
        else IdleNormSpec("15–28 % (без потребителей)", 10.0, 35.0)
        "ctrl_mod_v" -> IdleNormSpec("13.6–14.5 В (на заведённом авто)", 13.4, 14.8)
        "stft_b1", "stft_b2" -> if (isDiesel) IdleNormSpec("Не применяется на дизеле")
        else IdleNormSpec("-7 … +7 % (атмо и турбо)", -10.0, 10.0)
        "ltft_b1", "ltft_b2" -> if (isDiesel) IdleNormSpec("Не применяется на дизеле")
        else IdleNormSpec("-8 … +8 % (атмо и турбо)", -10.0, 10.0)
        "map" -> if (isDiesel) IdleNormSpec("0.95–1.05 бар (атмо и турбо на ХХ)", 0.90, 1.12)
        else IdleNormSpec("0.28–0.42 бар (атмо и турбо на ХХ)", 0.24, 0.48)
        "baro" -> IdleNormSpec("0.96–1.03 бар (атмосферное)", 0.92, 1.05)
        "maf" -> if (isDiesel) IdleNormSpec("8.0–18.0 г/с (зависит от EGR и объёма)", 5.0, 24.0)
        else IdleNormSpec("1.8–4.5 г/с (~1.3 г/с на 1 л объёма)", 1.3, 6.5)
        "rail_press" -> if (isDiesel) IdleNormSpec("230–350 бар (Common Rail на ХХ)", 200.0, 400.0)
        else IdleNormSpec("30–50 бар (прямой впрыск GDI/TSI)", 25.0, 65.0)
        "fuel_press" -> if (isDiesel) IdleNormSpec("Не применяется на дизеле")
        else IdleNormSpec("3.0–4.2 бар (низкий контур)", 2.8, 4.6)
        "throttle" -> if (isDiesel) IdleNormSpec("0–5 % или 80–100 % (заслонка открыта)")
        else IdleNormSpec("10–18 % (электронный дроссель)", 2.0, 22.0)
        "timing" -> if (isDiesel) IdleNormSpec("Не применяется на дизеле")
        else IdleNormSpec("+5 … +15 ° (атмо и турбо на ХХ)", 2.0, 20.0)
        "iat" -> IdleNormSpec("+15 … +55 °C (зависит от погоды)", -30.0, 65.0)
        "fuel_lvl" -> IdleNormSpec("10–100 % (справочно)", 8.0, 100.0)
        "speed" -> IdleNormSpec("0 км/ч (на стоящем авто)", 0.0, 0.0)
        else -> null
    }
}
private fun evaluateIdleState(valueStr: String, spec: IdleNormSpec?): Boolean? {
    val min = spec?.min ?: return null
    val max = spec.max ?: return null
    val num = valueStr.replace(",", ".").toDoubleOrNull() ?: return null
    return num in min..max
}
@Composable
fun LiveParamsTab(
    device: BluetoothDevice?,
    busy: Boolean,
    testerMode: Boolean,
    fuelType: String,
    fuelAutoDetected: Boolean,
    fuelLocked: Boolean,
    onFuelTypeChange: (String) -> Unit,
    onFuelAutoDetected: (String) -> Unit,
    onBusyChange: (Boolean) -> Unit
) {
    val scope = rememberCoroutineScope()
    var rows by remember { mutableStateOf<List<LivePidRow>>(emptyList()) }
    var status by remember { mutableStateOf("Нажми «Обновить датчики», чтобы считать текущие показатели.") }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Card(shape = CardRadius, colors = remDocCardColors(), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Text("Выберите тип двигателя", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = RemDocColors.Ink)
                    if (fuelLocked) {
                        Text("Зафиксировано в сессии", fontSize = 11.sp, color = RemDocColors.Muted)
                    } else if (fuelAutoDetected && fuelType.isNotBlank()) {
                        Text("определено по ЭБУ", fontSize = 11.sp, fontWeight = FontWeight.Medium, color = Color(0xFF16A34A))
                    }
                }
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ENGINE_FUEL_OPTIONS.forEach { fuel ->
                        FilterChip(
                            selected = fuelType == fuel,
                            enabled = !fuelLocked,
                            onClick = { onFuelTypeChange(if (fuelType == fuel) "" else fuel) },
                            label = { Text(fuel) }
                        )
                    }
                }
                if (fuelType.isBlank()) {
                    Text(
                        "Выберите тип двигателя вручную или нажмите «Обновить датчики» — приложение попробует определить его по ЭБУ автоматически.",
                        fontSize = 11.5.sp,
                        lineHeight = 16.sp,
                        color = RemDocColors.Muted
                    )
                }
            }
        }
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Button(
                enabled = !busy && device != null,
                shape = FieldRadius,
                onClick = {
                    val dev = device ?: return@Button
                    onBusyChange(true); status = "Читаю датчики..."
                    scope.launch {
                        runCatching { Elm327Engine(dev).readLiveTable() }
                            .onSuccess { res ->
                                rows = res.rows
                                if (fuelType.isBlank() && !fuelLocked && !res.detectedFuel.isNullOrBlank()) {
                                    onFuelAutoDetected(res.detectedFuel)
                                }
                                status = if (res.rows.isEmpty()) "Датчики не ответили." else "Показания обновлены (ориентиры нормы указаны для прогретого ХХ)."
                            }
                            .onFailure { status = friendlyObdError(it) }
                        onBusyChange(false)
                    }
                },
                modifier = Modifier.weight(1f).height(48.dp)
            ) { Text("Обновить датчики") }
            if (testerMode) {
                OutlinedButton(
                    enabled = !busy,
                    shape = CircleShape,
                    contentPadding = PaddingValues(0.dp),
                    onClick = {
                        val isD = fuelType == "Дизель"
                        rows = if (isD) {
                            listOf(
                                LivePidRow("rpm", "Обороты двигателя", "760", "об/мин"),
                                LivePidRow("coolant", "Температура ОЖ", "86", "°C"),
                                LivePidRow("rail_press", "Давление в топливной рампе", "285", "бар"),
                                LivePidRow("map", "Давление во впуске MAP", "1.01", "бар"),
                                LivePidRow("maf", "Расход воздуха MAF", "13.4", "г/с"),
                                LivePidRow("ctrl_mod_v", "Напряжение модуля ЭБУ", "14.1", "В")
                            )
                        } else {
                            listOf(
                                LivePidRow("rpm", "Обороты двигателя", "740", "об/мин"),
                                LivePidRow("coolant", "Температура ОЖ", "90", "°C"),
                                LivePidRow("ltft_b1", "Долгосроч. коррекция Б1", "11.8", "%"),
                                LivePidRow("stft_b1", "Краткосроч. коррекция Б1", "2.4", "%"),
                                LivePidRow("map", "Давление во впуске MAP", "0.33", "бар"),
                                LivePidRow("ctrl_mod_v", "Напряжение модуля ЭБУ", "14.0", "В")
                            )
                        }
                        status = "Показаны демо-датчики (режим тестировщика)."
                    },
                    modifier = Modifier.size(48.dp)
                ) { Text("Д", fontWeight = FontWeight.Bold) }
            }
        }
        Text(status, style = MaterialTheme.typography.bodySmall, color = RemDocColors.Muted)
        if (rows.isNotEmpty()) {
            Card(shape = CardRadius, colors = remDocCardColors(), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    rows.forEachIndexed { index, row ->
                        if (index > 0) HorizontalDivider(color = RemDocColors.Border)
                        val norm = idleNormForPid(row.pid, fuelType)
                        val inRange = if (fuelType.isNotBlank()) evaluateIdleState(row.value, norm) else null
                        val valueColor = when (inRange) {
                            true -> Color(0xFF16A34A)
                            false -> Color(0xFFD97706)
                            null -> RemDocColors.Primary
                        }
                        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                            Column(Modifier.weight(1f).padding(end = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(row.label, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = RemDocColors.Ink)
                                if (norm != null) {
                                    Text(
                                        "Норма ХХ: ${norm.rangeLabel}",
                                        fontSize = 11.5.sp,
                                        lineHeight = 15.sp,
                                        color = RemDocColors.Muted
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
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                )
                            }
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
    testerMode: Boolean,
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
                    val before = (stored + pending).distinct()
                    val dev = device
                    if (dev == null) {
                        if (before.isNotEmpty()) onArchiveErased(before)
                        stored = emptyList(); pending = emptyList()
                        status = "Демо-ошибки сброшены и перенесены в архив ниже."
                        return@Button
                    }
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
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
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
                enabled = !busy && (device != null || testerMode) && (stored.isNotEmpty() || pending.isNotEmpty()),
                shape = FieldRadius,
                onClick = { askClear = true },
                modifier = Modifier.height(48.dp)
            ) { Text("Сбросить") }
            if (testerMode) {
                OutlinedButton(
                    enabled = !busy,
                    shape = CircleShape,
                    contentPadding = PaddingValues(0.dp),
                    onClick = {
                        stored = listOf("P0171", "P0300")
                        pending = listOf("P0420")
                        status = "Показаны демо-ошибки (режим тестировщика)."
                    },
                    modifier = Modifier.size(48.dp)
                ) { Text("Д", fontWeight = FontWeight.Bold) }
            }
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
                        Text("Передать их в разбор", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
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
                    "Текущий остаток: $walletBalance ₽\n1 глубокая диагностика с полным разбором и доп. проверками = 49 ₽. Просмотр датчиков и кодов ошибок — бесплатно.",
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
                Text("Глубокая диагностика двигателя по OBD-II в разных режимах с пошаговым планом проверки.", fontSize = 13.sp, color = RemDocColors.Muted)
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
