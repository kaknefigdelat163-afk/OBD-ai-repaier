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
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

private val CONDITION_TAGS = listOf(
    "На холодную", "На горячую", "Под нагрузкой", "После заправки", "После ремонта/ТО"
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { RemDocTheme { ScannerScreen() } }
    }
}

@SuppressLint("MissingPermission")
@Composable
private fun ScannerScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { context.getSharedPreferences("remdoc_prefs", 0) }
    var activeTab by remember { mutableIntStateOf(0) }
    var showWelcome by remember { mutableStateOf(!prefs.getBoolean("hide_welcome", false)) }
    var dontShowAgain by remember { mutableStateOf(false) }
    var showConnectHelp by remember { mutableStateOf(false) }
    var devices by remember { mutableStateOf<List<BluetoothDevice>>(emptyList()) }
    var selectedAddress by remember { mutableStateOf(prefs.getString("last_bt_addr", null)) }
    var devicesExpanded by remember { mutableStateOf(false) }
    var noStartMode by remember { mutableStateOf(false) }
    var selectedTags by remember { mutableStateOf<Set<String>>(emptySet()) }
    var erasedArchive by remember {
        val saved = prefs.getString("erased_dtcs", "").orEmpty()
        mutableStateOf(if (saved.isBlank()) emptyList() else saved.split(",").filter { it.isNotBlank() })
    }
    var includeErased by remember { mutableStateOf(false) }
    var ignitionSnap by remember { mutableStateOf<JSONObject?>(null) }
    var lastSnap by remember { mutableStateOf<JSONObject?>(null) }
    var carInfo by remember { mutableStateOf(prefs.getString("car_info", "") ?: "") }
    var symptom by remember { mutableStateOf(prefs.getString("symptom", "") ?: "") }
    var statusText by remember { mutableStateOf("") }
    var steps by remember { mutableStateOf<List<SessionStep>>(emptyList()) }
    var historyJson by remember { mutableStateOf(JSONArray()) }
    var rawJson by remember { mutableStateOf("") }
    var showLog by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var analyzing by remember { mutableStateOf(false) }
    val selected = devices.firstOrNull { it.address == selectedAddress }
    val inputsLocked = steps.isNotEmpty() || busy
    val lowerSymptom = symptom.lowercase()
    val focusLoad = "Под нагрузкой" in selectedTags ||
        listOf("разгон", "тяг", "обгон", "горк", "на ходу").any { it in lowerSymptom }
    fun resetSession() {
        steps = emptyList(); historyJson = JSONArray(); selectedTags = emptySet()
        lastSnap = null; ignitionSnap = null; rawJson = ""; showLog = false; statusText = ""
    }
    fun buildSymptomPrefix(): String =
        if (selectedTags.isEmpty()) "" else "[Условия: " + selectedTags.joinToString(", ") + "] "
    fun loadPaired() {
        val bonded = context.getSystemService(BluetoothManager::class.java)
            ?.adapter?.bondedDevices?.toList().orEmpty().sortedBy { it.name ?: it.address }
        devices = bonded
        val hints = listOf("OBD", "ELM", "VLINK", "VGATE", "SCAN")
        val chosen = bonded.firstOrNull { it.address == selectedAddress }
            ?: bonded.firstOrNull { d -> hints.any { (d.name ?: "").uppercase().contains(it) } }
            ?: bonded.firstOrNull()
        selectedAddress = chosen?.address
        devicesExpanded = chosen == null && bonded.isNotEmpty()
        if (chosen != null) prefs.edit().putString("last_bt_addr", chosen.address).apply()
        statusText = if (chosen != null) "" else "Спаренные адаптеры не найдены."
    }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) loadPaired() else statusText = "Нужно разрешение Bluetooth."
    }
    fun requestDevices() {
        val need = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
        if (need) permLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT) else loadPaired()
    }
    fun sendToAi(label: String, note: String, fallback: String, snap: JSONObject) {
        val payload = JSONObject(snap.toString()).apply {
            if (includeErased && erasedArchive.isNotEmpty()) {
                put("erased_before_scan", JSONArray(erasedArchive))
            }
        }
        lastSnap = payload
        analyzing = true
        val fullQuery = buildSymptomPrefix() + note + symptom.ifBlank { fallback }
        scope.launch {
            runCatching { AiClient.analyze(fullQuery, payload, historyJson) }
                .onSuccess { res ->
                    val num = steps.size + 1
                    steps = steps + SessionStep(num, label, res)
                    historyJson = JSONArray(historyJson.toString()).put(
                        JSONObject().put("step", num).put("mode", label).put("summary", res.summary)
                    )
                    statusText = "Разбор готов (шаг $num)."
                }
                .onFailure { statusText = "Нет связи с сервером (${it.message})." }
            analyzing = false; busy = false
        }
    }
    if (showWelcome) {
        WelcomeDialog(dontShowAgain, { dontShowAgain = it }, {
            if (dontShowAgain) prefs.edit().putBoolean("hide_welcome", true).apply()
            showWelcome = false
        }, { showWelcome = false })
    }
    if (showConnectHelp) ConnectHelpDialog { showConnectHelp = false }
    val navItems = listOf(
        "Разбор" to R.drawable.ic_nav_diag,
        "Датчики" to R.drawable.ic_nav_params,
        "Ошибки" to R.drawable.ic_nav_dtc,
        "Ещё" to R.drawable.ic_nav_more
    )
    Scaffold(
        containerColor = RemDocColors.Background,
        bottomBar = {
            NavigationBar(containerColor = androidx.compose.ui.graphics.Color.White) {
                navItems.forEachIndexed { idx, (label, iconRes) ->
                    NavigationBarItem(
                        selected = activeTab == idx,
                        onClick = { activeTab = idx },
                        icon = { Icon(painterResource(iconRes), contentDescription = label) },
                        label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    )
                }
            }
        }
    ) { innerPadding ->
        Column(
            Modifier.fillMaxSize().padding(innerPadding)
                .verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Text("RemDoc", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                Row {
                    if (activeTab == 0) {
                        TextButton(enabled = !busy, onClick = {
                            busy = true; showLog = false
                            val snap = buildDemoSnapshot(carInfo, if (focusLoad) 20 else 15)
                            rawJson = snap.toString(2); statusText = "Готовлю демо-снимок..."
                            sendToAi("Демо-проверка", "", "раз в неделю P0093", snap)
                        }) { Text("Демо") }
                    }
                    TextButton(onClick = { showConnectHelp = true }) { Text("?") }
                }
            }
            if (activeTab != 3) {
                Card(shape = CardRadius, colors = remDocCardColors(), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(8.dp).clip(CircleShape).background(if (selected != null) RemDocColors.OkDot else RemDocColors.Muted))
                                Spacer(Modifier.width(8.dp))
                                Text(selected?.name ?: "Адаптер не выбран", style = MaterialTheme.typography.bodyMedium)
                            }
                            TextButton(onClick = { if (devices.isEmpty()) requestDevices() else devicesExpanded = !devicesExpanded }) {
                                Text(if (selected == null) "Подключить" else "Сменить")
                            }
                        }
                        if (devicesExpanded) {
                            devices.forEach { dev ->
                                OutlinedButton(onClick = {
                                    selectedAddress = dev.address; devicesExpanded = false
                                    prefs.edit().putString("last_bt_addr", dev.address).apply()
                                }, shape = FieldRadius, modifier = Modifier.fillMaxWidth()) { Text(dev.name ?: dev.address) }
                            }
                        }
                    }
                }
            }
            when (activeTab) {
                1 -> LiveParamsTab(selected, busy) { busy = it }
                2 -> DtcTab(
                    device = selected, busy = busy,
                    erasedArchive = erasedArchive, includeErased = includeErased,
                    onToggleIncludeErased = { includeErased = it },
                    onArchiveErased = { codes ->
                        val merged = (erasedArchive + codes).distinct().takeLast(20)
                        erasedArchive = merged
                        prefs.edit().putString("erased_dtcs", merged.joinToString(",")).apply()
                    },
                    onBusyChange = { busy = it }
                )
                3 -> MoreTab()
                else -> {
                    Card(shape = CardRadius, colors = remDocCardColors(), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedTextField(
                                value = carInfo, enabled = !inputsLocked,
                                onValueChange = { carInfo = it; prefs.edit().putString("car_info", it).apply() },
                                label = { Text("Автомобиль") },
                                placeholder = { Text("Марка, модель, год, мотор, топливо, КПП") },
                                shape = FieldRadius, colors = remDocFieldColors(), singleLine = true, modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = symptom, enabled = !inputsLocked,
                                onValueChange = { symptom = it; prefs.edit().putString("symptom", it).apply() },
                                label = { Text("Описание проблемы") },
                                placeholder = { Text("Подробно своими словами: когда началось, условия, ошибки и что уже делали") },
                                shape = FieldRadius, colors = remDocFieldColors(), minLines = 3, maxLines = 6, modifier = Modifier.fillMaxWidth()
                            )
                            Row(
                                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                CONDITION_TAGS.forEach { tag ->
                                    FilterChip(
                                        selected = tag in selectedTags, enabled = !inputsLocked,
                                        onClick = { selectedTags = if (tag in selectedTags) selectedTags - tag else selectedTags + tag },
                                        label = { Text(tag) }
                                    )
                                }
                            }
                            Row(
                                Modifier.fillMaxWidth().clickable(enabled = !inputsLocked) { noStartMode = !noStartMode; ignitionSnap = null },
                                Arrangement.SpaceBetween, Alignment.CenterVertically
                            ) {
                                Text("Автомобиль не заводится", style = MaterialTheme.typography.bodyMedium)
                                Switch(checked = noStartMode, enabled = !inputsLocked, onCheckedChange = { noStartMode = it; ignitionSnap = null })
                            }
                            if (noStartMode) {
                                Text(
                                    "Сначала включи зажигание без прокрутки стартера. Если стартер крутит, следующим шагом программа попросит покрутить 5 секунд.",
                                    style = MaterialTheme.typography.bodySmall, color = RemDocColors.Muted
                                )
                            } else if (focusLoad) {
                                Text(
                                    "Запись пойдёт 20 секунд по ключевым датчикам нагрузки: при возможности сделай плавный разгон или держи ровные 2500 об/мин.",
                                    style = MaterialTheme.typography.bodySmall, color = RemDocColors.Muted
                                )
                            }
                        }
                    }
                    if (noStartMode) {
                        Button(enabled = !busy && selected != null, shape = FieldRadius, onClick = {
                            val dev = selected ?: return@Button
                            busy = true; rawJson = ""; showLog = false; ignitionSnap = null
                            statusText = "Опрашиваю датчики на зажигании..."
                            scope.launch {
                                runCatching { Elm327Engine(dev).scanIgnitionOnly(carInfo.ifBlank { "не указано" }) }
                                    .onSuccess { ignitionSnap = it; rawJson = it.toString(2); statusText = "Готово. Выбери действие ниже." }
                                    .onFailure { statusText = "Ошибка: ${it.message}" }
                                busy = false
                            }
                        }, modifier = Modifier.fillMaxWidth().height(50.dp)) { Text(if (busy) "Идёт опрос..." else "Опросить на зажигании") }
                        ignitionSnap?.let { stage1 ->
                            Button(enabled = !busy && selected != null, shape = FieldRadius, onClick = {
                                val dev = selected ?: return@Button
                                busy = true; showLog = false; statusText = "Крути стартером 5 секунд..."
                                scope.launch {
                                    runCatching {
                                        JSONObject().put("mode", "no_start_full").put("ignition_stage", stage1)
                                            .put("crank_stage", Elm327Engine(dev).scanCranking(5))
                                    }.onSuccess { c ->
                                        rawJson = c.toString(2)
                                        sendToAi("Прокрутка стартером", "[Не заводится, стартер крутит] ", "не запускается", c)
                                    }.onFailure { statusText = "Ошибка: ${it.message}"; busy = false }
                                }
                            }, modifier = Modifier.fillMaxWidth().height(50.dp)) { Text("Покрутить стартером 5 сек") }
                            OutlinedButton(enabled = !busy, shape = FieldRadius, onClick = {
                                busy = true; showLog = false; rawJson = stage1.toString(2); statusText = "Готовлю данные..."
                                sendToAi("Без прокрутки", "[Не заводится, стартер не крутит] ", "нет прокрутки", stage1)
                            }, modifier = Modifier.fillMaxWidth()) { Text("Стартер не крутит — разобрать") }
                        }
                    } else {
                        val dur = if (focusLoad) 20 else 15
                        Button(enabled = !busy && selected != null, shape = FieldRadius, onClick = {
                            val dev = selected ?: return@Button
                            busy = true; rawJson = ""; showLog = false; statusText = "Снимаю параметры ($dur сек)..."
                            scope.launch {
                                runCatching { Elm327Engine(dev).scanSnapshot(carInfo.ifBlank { "не указано" }, dur, focusLoad) }
                                    .onSuccess { rawJson = it.toString(2); sendToAi("Первичная проверка", "", "общая проверка", it) }
                                    .onFailure { statusText = "Ошибка: ${it.message}"; busy = false }
                            }
                        }, modifier = Modifier.fillMaxWidth().height(50.dp)) { Text(if (busy) "Идёт проверка..." else "Проверить автомобиль") }
                    }
                    if (steps.isNotEmpty()) {
                        TextButton(enabled = !busy, onClick = { resetSession() }, modifier = Modifier.fillMaxWidth()) {
                            Text("Новая проверка")
                        }
                    }
                    if (busy) {
                        AnalysisProgressCard(active = analyzing, fallbackText = statusText)
                    } else if (statusText.isNotEmpty()) {
                        Text(statusText, style = MaterialTheme.typography.bodySmall, color = RemDocColors.Muted)
                    }
                    ResultCards(
                        steps = steps, busy = busy, hasAdapter = selected != null,
                        onRunNextStep = { ns ->
                            val dev = selected ?: return@ResultCards
                            busy = true; showLog = false; statusText = ns.instruction.ifBlank { "Записываю следующий шаг..." }
                            scope.launch {
                                runCatching { Elm327Engine(dev).scanSelectedPids(carInfo.ifBlank { "не указано" }, ns.pids, ns.durationSec) }
                                    .onSuccess { rawJson = it.toString(2); sendToAi(ns.buttonText, "[Шаг: ${ns.buttonText}] ", "уточнение", it) }
                                    .onFailure { statusText = "Ошибка: ${it.message}"; busy = false }
                            }
                        },
                        onRunDemoNextStep = { ns ->
                            busy = true; showLog = false
                            val snap = buildDemoSnapshot(carInfo, ns.durationSec)
                            rawJson = snap.toString(2); statusText = "Выполняю шаг: ${ns.buttonText}..."
                            sendToAi(ns.buttonText, "[Шаг: ${ns.buttonText}] ", "уточнение", snap)
                        },
                                            onSendReply = { questions, answer ->
                            val snap = lastSnap ?: return@ResultCards
                            busy = true; showLog = false; statusText = "Пересматриваю разбор с учётом дополнений..."
                            val qPart = if (questions.isEmpty()) "" else "Вопросы: " + questions.joinToString("; ") + ". "
                            val qa = qPart + "Возражения и дополнения владельца: " + answer
                            sendToAi("Дополнение владельца", "[$qa] ", "уточнение", snap)
                        }
                                            )
                    if (rawJson.isNotEmpty()) {
                        TextButton(onClick = { showLog = !showLog }, modifier = Modifier.fillMaxWidth()) {
                            Text(if (showLog) "Скрыть лог" else "Посмотреть лог")
                        }
                        if (showLog) {
                            Card(shape = CardRadius, colors = remDocCardColors(), modifier = Modifier.fillMaxWidth()) {
                                Text(rawJson, Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace))
                            }
                        }
                    }
                }
            }
        }
    }
}
