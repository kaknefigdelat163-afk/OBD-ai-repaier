package ru.obdai.scanner

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

data class SessionStep(
    val number: Int,
    val label: String,
    val result: DiagResult
)

@Composable
fun ResultCards(
    steps: List<SessionStep>,
    busy: Boolean,
    hasAdapter: Boolean,
    onRunNextStep: (NextStepSpec) -> Unit,
    onRunDemoNextStep: (NextStepSpec) -> Unit
) {
    val latest = steps.lastOrNull() ?: return
    var showSummary by remember(latest.number) { mutableStateOf(false) }
    var showNext by remember(latest.number) { mutableStateOf(false) }
    var showHistory by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(
            onClick = { showSummary = !showSummary },
            shape = FieldRadius,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(if (showSummary) "Скрыть предварительный результат" else "Посмотреть предварительный результат")
        }

        if (showSummary) {
            Card(shape = CardRadius, colors = remDocCardColors(), modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(latest.result.summary, style = MaterialTheme.typography.bodyMedium)
                    latest.result.causes.forEach { cause ->
                        Text(cause.title, style = MaterialTheme.typography.titleSmall)
                        Text(cause.text, style = MaterialTheme.typography.bodySmall, color = RemDocColors.Muted)
                    }
                }
            }
        }

        OutlinedButton(
            onClick = { showNext = !showNext },
            shape = FieldRadius,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(if (showNext) "Скрыть дальнейшие инструкции" else "Посмотреть дальнейшие инструкции")
        }

        if (showNext) {
            Card(shape = CardRadius, colors = remDocCardColors(), modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val ns = latest.result.nextStep
                    if (ns.needed) {
                        Text(ns.instruction, style = MaterialTheme.typography.bodyMedium)
                        Button(
                            enabled = !busy,
                            shape = FieldRadius,
                            onClick = { if (hasAdapter) onRunNextStep(ns) else onRunDemoNextStep(ns) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(if (busy) "Идёт запись..." else ns.buttonText)
                        }
                    }
                    if (latest.result.manualChecks.isNotEmpty()) {
                        Text("Что проверить руками", style = MaterialTheme.typography.titleSmall)
                        latest.result.manualChecks.forEachIndexed { idx, line ->
                            Text("${idx + 1}. $line", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }

        if (steps.size > 1) {
            OutlinedButton(
                onClick = { showHistory = !showHistory },
                shape = FieldRadius,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(if (showHistory) "Скрыть историю шагов (${steps.size})" else "История шагов (${steps.size})")
            }
            if (showHistory) {
                Card(shape = CardRadius, colors = remDocCardColors(), modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        steps.forEach { st ->
                            Text("Шаг ${st.number}: ${st.label}", style = MaterialTheme.typography.titleSmall)
                            Text(st.result.summary, style = MaterialTheme.typography.bodySmall, color = RemDocColors.Muted)
                        }
                    }
                }
            }
        }
    }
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
    var noStartMode by remember { mutableStateOf(false) }
    var ignitionSnap by remember { mutableStateOf<JSONObject?>(null) }
    var carInfo by remember { mutableStateOf(prefs.getString("car_info", "") ?: "") }
    var symptom by remember { mutableStateOf(prefs.getString("symptom", "") ?: "") }
    var statusText by remember { mutableStateOf("") }
    var steps by remember { mutableStateOf<List<SessionStep>>(emptyList()) }
    var historyJson by remember { mutableStateOf(JSONArray()) }
    var rawJson by remember { mutableStateOf("") }
    var showLog by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }

    val selected = devices.firstOrNull { it.address == selectedAddress }

    fun loadPaired() {
        val mgr = context.getSystemService(BluetoothManager::class.java)
        val bonded = mgr?.adapter?.bondedDevices?.toList().orEmpty().sortedBy { it.name ?: it.address }
        devices = bonded
        val hints = listOf("OBD", "ELM", "VLINK", "VGATE", "SCAN")
        val chosen = bonded.firstOrNull { it.address == selectedAddress }
            ?: bonded.firstOrNull { dev -> hints.any { (dev.name ?: "").uppercase().contains(it) } }
            ?: bonded.firstOrNull()
        selectedAddress = chosen?.address
        devicesExpanded = chosen == null && bonded.isNotEmpty()
        if (chosen != null) {
            prefs.edit().putString("last_bt_addr", chosen.address).apply()
            statusText = ""
        } else {
            statusText = "Спаренные адаптеры не найдены."
        }
    }

    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) loadPaired() else statusText = "Нужно разрешение Bluetooth."
    }

    fun requestDevices() {
        val need = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) !=
            PackageManager.PERMISSION_GRANTED
        if (need) permLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT) else loadPaired()
    }

    fun sendToAi(label: String, note: String, fallback: String, snap: JSONObject) {
        scope.launch {
            runCatching {
                AiClient.analyze(note + symptom.ifBlank { fallback }, snap, historyJson)
            }.onSuccess { res ->
                val num = steps.size + 1
                steps = steps + SessionStep(num, label, res)
                historyJson = JSONArray(historyJson.toString()).put(
                    JSONObject().put("step", num).put("mode", label).put("summary", res.summary)
                )
                statusText = "Разбор готов (шаг $num)."
            }.onFailure { err ->
                statusText = "Нет связи с сервером (${err.message})."
            }
            busy = false
        }
    }

    if (showWelcome) {
        AlertDialog(
            onDismissRequest = { showWelcome = false },
            title = { Text("Добро пожаловать в RemDoc") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "1. Вставь ELM327 в разъём, включи зажигание и спарь в Bluetooth.\n" +
                            "2. Подключи адаптер и при необходимости включи «Автомобиль не заводится».\n" +
                            "3. Опиши машину и всю историю проблемы своими словами.\n" +
                            "4. Нажми «Проверить автомобиль» и следуй подсказкам.",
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
            title = { Text("Подключение ELM327") },
            text = {
                Text(
                    "1. Вставь адаптер в разъём диагностики и включи зажигание.\n" +
                        "2. В настройках Bluetooth телефона спарь устройство (PIN 1234 или 0000).\n" +
                        "3. Нажми «Подключить» на плашке адаптера.\n" +
                        "4. Закрой другие сканеры, чтобы адаптер не был занят.",
                    style = MaterialTheme.typography.bodySmall
                )
            },
            confirmButton = { Button(onClick = { showConnectHelp = false }) { Text("Понятно") } }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(RemDocColors.Background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("RemDoc", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
            Row {
                TextButton(enabled = !busy, onClick = {
                    busy = true; showLog = false
                    val snap = buildDemoSnapshot(carInfo, 15)
                    rawJson = snap.toString(2)
                    statusText = "Анализирую демо-снимок..."
                    sendToAi("Демо-проверка", "", "раз в неделю P0093", snap)
                }) { Text("Демо") }
                TextButton(onClick = { showConnectHelp = true }) { Text("?") }
            }
        }

        Card(shape = CardRadius, colors = remDocCardColors(), modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(if (selected != null) RemDocColors.OkDot else RemDocColors.Muted)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(selected?.name ?: "Адаптер не выбран", style = MaterialTheme.typography.bodyMedium)
                    }
                    TextButton(onClick = {
                        if (devices.isEmpty()) requestDevices() else devicesExpanded = !devicesExpanded
                    }) { Text(if (selected == null) "Подключить" else "Сменить") }
                }

                if (devicesExpanded) {
                    devices.forEach { dev ->
                        val label = dev.name ?: dev.address
                        OutlinedButton(
                            onClick = {
                                selectedAddress = dev.address
                                devicesExpanded = false
                                prefs.edit().putString("last_bt_addr", dev.address).apply()
                            },
                            shape = FieldRadius,
                            modifier = Modifier.fillMaxWidth()
                        ) { Text(label) }
                    }
                }
            }
        }

        Card(shape = CardRadius, colors = remDocCardColors(), modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = carInfo,
                    onValueChange = { carInfo = it; prefs.edit().putString("car_info", it).apply() },
                    label = { Text("Автомобиль") },
                    placeholder = { Text("Марка, модель, год, мотор, топливо в свободной форме") },
                    shape = FieldRadius,
                    colors = remDocFieldColors(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = symptom,
                    onValueChange = { symptom = it; prefs.edit().putString("symptom", it).apply() },
                    label = { Text("Описание проблемы") },
                    placeholder = { Text("Подробно своими словами: когда началось, условия, ошибки и что уже делали") },
                    shape = FieldRadius,
                    colors = remDocFieldColors(),
                    minLines = 3,
                    maxLines = 6,
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { noStartMode = !noStartMode; ignitionSnap = null },
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Автомобиль не заводится", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = noStartMode, onCheckedChange = { noStartMode = it; ignitionSnap = null })
                }

                if (noStartMode) {
                    Text(
                        "Сначала включи зажигание без прокрутки стартера. Если стартер крутит, следующим шагом программа попросит покрутить 5 секунд.",
                        style = MaterialTheme.typography.bodySmall,
                        color = RemDocColors.Muted
                    )
                }
            }
        }

        if (noStartMode) {
            Button(
                enabled = !busy && selected != null,
                shape = FieldRadius,
                onClick = {
                    val dev = selected ?: return@Button
                    busy = true; rawJson = ""; showLog = false; ignitionSnap = null
                    statusText = "Опрашиваю датчики на зажигании..."
                    scope.launch {
                        runCatching { Elm327Engine(dev).scanIgnitionOnly(carInfo.ifBlank { "не указано" }) }
                            .onSuccess { snap ->
                                ignitionSnap = snap
                                rawJson = snap.toString(2)
                                statusText = "Готово. Выбери действие ниже."
                            }
                            .onFailure { statusText = "Ошибка: ${it.message}" }
                        busy = false
                    }
                },
                modifier = Modifier.fillMaxWidth().height(50.dp)
            ) { Text(if (busy) "Идёт опрос..." else "Опросить на зажигании") }

            ignitionSnap?.let { stage1 ->
                Button(
                    enabled = !busy && selected != null,
                    shape = FieldRadius,
                    onClick = {
                        val dev = selected ?: return@Button
                        busy = true; showLog = false
                        statusText = "Крути стартером 5 секунд..."
                        scope.launch {
                            runCatching {
                                val crank = Elm327Engine(dev).scanCranking(5)
                                JSONObject().put("mode", "no_start_full")
                                    .put("ignition_stage", stage1)
                                    .put("crank_stage", crank)
                            }.onSuccess { combined ->
                                rawJson = combined.toString(2)
                                sendToAi("Прокрутка стартером", "[Не заводится, стартер крутит] ", "не запускается", combined)
                            }.onFailure { statusText = "Ошибка: ${it.message}"; busy = false }
                        }
                    },
                    modifier = Modifier.fillMaxWidth().height(50.dp)
                ) { Text("Покрутить стартером 5 сек") }

                OutlinedButton(
                    enabled = !busy,
                    shape = FieldRadius,
                    onClick = {
                        busy = true; showLog = false; rawJson = stage1.toString(2)
                        statusText = "Анализирую..."
                        sendToAi("Без прокрутки", "[Не заводится, стартер не крутит] ", "нет прокрутки", stage1)
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Стартер не крутит — разобрать") }
            }
        } else {
            Button(
                enabled = !busy && selected != null,
                shape = FieldRadius,
                onClick = {
                    val dev = selected ?: return@Button
                    busy = true; rawJson = ""; showLog = false
                    statusText = "Снимаю параметры (15 сек)..."
                    scope.launch {
                        runCatching { Elm327Engine(dev).scanSnapshot(carInfo.ifBlank { "не указано" }, 15) }
                            .onSuccess { snap ->
                                rawJson = snap.toString(2)
                                sendToAi("Первичная проверка", "", "общая проверка", snap)
                            }
                            .onFailure { statusText = "Ошибка: ${it.message}"; busy = false }
                    }
                },
                modifier = Modifier.fillMaxWidth().height(50.dp)
            ) { Text(if (busy) "Идёт проверка..." else "Проверить автомобиль") }
        }

        if (statusText.isNotEmpty()) {
            Text(statusText, style = MaterialTheme.typography.bodySmall, color = RemDocColors.Muted)
        }

        ResultCards(
            steps = steps,
            busy = busy,
            hasAdapter = selected != null,
            onRunNextStep = { ns ->
                val dev = selected ?: return@ResultCards
                busy = true; showLog = false
                statusText = ns.instruction.ifBlank { "Записываю следующий шаг..." }
                scope.launch {
                    runCatching { Elm327Engine(dev).scanSelectedPids(carInfo.ifBlank { "не указано" }, ns.pids, ns.durationSec) }
                        .onSuccess { snap ->
                            rawJson = snap.toString(2)
                            sendToAi(ns.buttonText, "[Шаг: ${ns.buttonText}] ", "уточнение", snap)
                        }
                        .onFailure { statusText = "Ошибка: ${it.message}"; busy = false }
                }
            },
            onRunDemoNextStep = { ns ->
                busy = true; showLog = false
                val snap = buildDemoSnapshot(carInfo, ns.durationSec)
                rawJson = snap.toString(2)
                statusText = "Выполняю шаг: ${ns.buttonText}..."
                sendToAi(ns.buttonText, "[Шаг: ${ns.buttonText}] ", "уточнение", snap)
            }
        )

        if (rawJson.isNotEmpty()) {
            TextButton(onClick = { showLog = !showLog }, modifier = Modifier.fillMaxWidth()) {
                Text(if (showLog) "Скрыть лог" else "Посмотреть лог")
            }
            if (showLog) {
                Card(shape = CardRadius, colors = remDocCardColors(), modifier = Modifier.fillMaxWidth()) {
                    Text(
                        rawJson,
                        modifier = Modifier.padding(12.dp),
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
                    )
                }
            }
        }
    }
}
