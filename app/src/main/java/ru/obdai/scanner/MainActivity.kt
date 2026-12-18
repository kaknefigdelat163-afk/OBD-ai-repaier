package ru.obdai.scanner
import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.pm.PackageManager
import android.graphics.Color as AndroidColor
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
private val CONDITION_TAGS = listOf(
    "На холодную", "На горячую", "Под нагрузкой", "После заправки", "После ремонта/ТО"
)
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)
        setContent { RemDocTheme { ScannerScreen() } }
    }
}
@SuppressLint("MissingPermission")
@Composable
private fun ScannerScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val scrollState = rememberScrollState()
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
    var serverOffline by remember { mutableStateOf(false) }
    var checkingNet by remember { mutableStateOf(false) }
    var steps by remember { mutableStateOf<List<SessionStep>>(emptyList()) }
    var latestStepY by remember { mutableFloatStateOf(0f) }
    var historyJson by remember { mutableStateOf(JSONArray()) }
    var rawJson by remember { mutableStateOf("") }
    var showLog by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var analyzing by remember { mutableStateOf(false) }
    var mainTimerSec by remember { mutableIntStateOf(0) }
    var crankTimerSec by remember { mutableIntStateOf(0) }
    val selected = devices.firstOrNull { it.address == selectedAddress }
    val inputsLocked = steps.isNotEmpty() || busy
    val lowerSymptom = symptom.lowercase()
    val focusLoad = "Под нагрузкой" in selectedTags ||
        listOf("разгон", "тяг", "обгон", "горк", "на ходу").any { it in lowerSymptom }
    LaunchedEffect(mainTimerSec) {
        if (mainTimerSec > 0) { delay(1000); mainTimerSec -= 1 }
    }
    LaunchedEffect(crankTimerSec) {
        if (crankTimerSec > 0) { delay(1000); crankTimerSec -= 1 }
    }
    LaunchedEffect(steps.size) {
        if (steps.isNotEmpty() && activeTab == 0) {
            delay(80)
            scrollState.animateScrollTo(latestStepY.toInt().coerceAtLeast(0))
        }
    }
    fun resetSession() {
        steps = emptyList(); historyJson = JSONArray(); selectedTags = emptySet()
        lastSnap = null; ignitionSnap = null; rawJson = ""; showLog = false; statusText = ""
        serverOffline = false; mainTimerSec = 0; crankTimerSec = 0; latestStepY = 0f
    }
    suspend fun ensureServerOnline(): Boolean {
        checkingNet = true
        statusText = "Проверяю связь с сервером..."
        val ok = AiClient.pingServer()
        checkingNet = false
        serverOffline = !ok
        if (!ok) statusText = ""
        return ok
    }
    fun buildSymptomPrefix(): String =
        if (selectedTags.isEmpty()) "" else "[Условия: " + selectedTags.joinToString(", ") + "] "
    fun formatReplyNote(questions: List<String>, answer: String): String {
        val clean = answer.trim()
        if (clean.isEmpty()) return ""
        val qPart = if (questions.isEmpty()) "" else "Вопросы: " + questions.joinToString("; ") + ". "
        return "[" + qPart + "Возражения и дополнения владельца: " + clean + "] "
    }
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
        mainTimerSec = 0; crankTimerSec = 0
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
                    statusText = ""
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
    val subtitleText = when {
        analyzing -> "Анализирую снимок..."
        busy -> "Идёт обмен с адаптером..."
        steps.isNotEmpty() -> "Шаг ${steps.size} • разбор готов"
        selected != null -> "Готов к диагностике"
        else -> "Подключи ELM327 или открой демо"
    }
    Scaffold(
        containerColor = RemDocColors.Background,
        modifier = Modifier.fillMaxSize().imePadding(),
        topBar = {
            Box(
                Modifier.fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(Brush.horizontalGradient(listOf(Color(0xFF0F172A), Color(0xFF1E3A8A))))
                    .padding(14.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Surface(color = Color.White.copy(alpha = 0.14f), shape = RoundedCornerShape(12.dp)) {
                                Icon(
                                    painterResource(R.drawable.ic_nav_diag),
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.padding(8.dp).size(20.dp)
                                )
                            }
                            Column {
                                Text("RemDoc", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, color = Color.White)
                                Text(subtitleText, style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.78f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (activeTab == 0 && steps.isNotEmpty()) {
                                Surface(
                                    color = Color.White.copy(alpha = 0.16f),
                                    shape = RoundedCornerShape(50),
                                    modifier = Modifier.clickable(enabled = !busy) { resetSession() }
                                ) {
                                    Text("Новая проверка", Modifier.padding(horizontal = 10.dp, vertical = 6.dp), style = MaterialTheme.typography.labelSmall, color = Color.White, maxLines = 1)
                                }
                            } else if (activeTab == 0) {
                                Surface(
                                    color = Color.White.copy(alpha = 0.16f),
                                    shape = RoundedCornerShape(50),
                                    modifier = Modifier.clickable(enabled = !busy) {
                                        busy = true; showLog = false
                                        scope.launch {
                                            if (!ensureServerOnline()) { busy = false; return@launch }
                                            val snap = buildDemoSnapshot(carInfo, if (focusLoad) 20 else 15)
                                            rawJson = snap.toString(2); statusText = "Готовлю демо-снимок..."
                                            sendToAi("Первичная проверка", "", "раз в неделю P0093", snap)
                                        }
                                    }
                                ) {
                                    Text("Демо", Modifier.padding(horizontal = 12.dp, vertical = 6.dp), style = MaterialTheme.typography.labelMedium, color = Color.White)
                                }
                            }
                            Surface(
                                color = Color.White.copy(alpha = 0.16f),
                                shape = RoundedCornerShape(50),
                                modifier = Modifier.clickable { showConnectHelp = true }
                            ) {
                                Text("?", Modifier.padding(horizontal = 11.dp, vertical = 6.dp), style = MaterialTheme.typography.labelMedium, color = Color.White)
                            }
                        }
                    }
                    if (activeTab != 3) {
                        Surface(color = Color.White.copy(alpha = 0.12f), shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                        Box(Modifier.size(8.dp).clip(CircleShape).background(if (selected != null) Color(0xFF4ADE80) else Color.White.copy(alpha = 0.45f)))
                                        Spacer(Modifier.width(8.dp))
                                        Text(selected?.name ?: "Адаптер не выбран", style = MaterialTheme.typography.bodySmall, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                    Text(
                                        if (selected == null) "Подключить" else "Сменить",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = Color(0xFF93C5FD),
                                        modifier = Modifier.clickable {
                                            if (devices.isEmpty()) requestDevices() else devicesExpanded = !devicesExpanded
                                        }.padding(start = 10.dp, top = 2.dp, bottom = 2.dp)
                                    )
                                }
                                if (devicesExpanded) {
                                    devices.forEach { dev ->
                                        OutlinedButton(onClick = {
                                            selectedAddress = dev.address; devicesExpanded = false
                                            prefs.edit().putString("last_bt_addr", dev.address).apply()
                                        }, shape = FieldRadius, modifier = Modifier.fillMaxWidth()) {
                                            Text(dev.name ?: dev.address, color = Color.White)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        bottomBar = {
            NavigationBar(containerColor = Color.White) {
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
                .verticalScroll(scrollState).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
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
                            if (inputsLocked && carInfo.isNotBlank()) {
                                Surface(color = RemDocColors.Background, shape = FieldRadius, modifier = Modifier.fillMaxWidth()) {
                                    Text(carInfo, Modifier.padding(horizontal = 12.dp, vertical = 10.dp), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                }
                            } else {
                                OutlinedTextField(
                                    value = carInfo, enabled = !inputsLocked,
                                    onValueChange = { carInfo = it; prefs.edit().putString("car_info", it).apply() },
                                    label = { Text("Автомобиль") },
                                    placeholder = { Text("Марка, модель, год, мотор, топливо, КПП") },
                                    shape = FieldRadius, colors = remDocFieldColors(), singleLine = true, modifier = Modifier.fillMaxWidth()
                                )
                            }
                            OutlinedTextField(
                                value = symptom, enabled = !inputsLocked,
                                onValueChange = { symptom = it; prefs.edit().putString("symptom", it).apply() },
                                label = { Text("Описание проблемы") },
                                placeholder = { Text("Подробно своими словами: когда началось, условия, ошибки и что уже делали") },
                                shape = FieldRadius, colors = remDocFieldColors(), minLines = 3, maxLines = 6, modifier = Modifier.fillMaxWidth()
                            )
                            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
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
                                Text("Сначала включи зажигание без прокрутки стартера. Если стартер крутит, следующим шагом программа попросит покрутить 5 секунд.", style = MaterialTheme.typography.bodySmall, color = RemDocColors.Muted)
                            } else if (focusLoad) {
                                Text("Запись пойдёт 20 секунд по ключевым датчикам нагрузки: при возможности сделай плавный разгон или держи ровные 2500 об/мин.", style = MaterialTheme.typography.bodySmall, color = RemDocColors.Muted)
                            }
                        }
                    }
                    if (serverOffline) {
                        Surface(
                            shape = CardRadius,
                            color = Color(0xFFFEF2F2),
                            border = BorderStroke(1.dp, Color(0xFFFECACA)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Нет связи с сервером анализа", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF991B1B))
                                Text("Проверьте мобильный интернет, Wi-Fi или сетевые настройки подключения и попробуйте снова.", fontSize = 12.5.sp, lineHeight = 17.sp, color = Color(0xFF7F1D1D))
                                OutlinedButton(
                                    enabled = !busy && !checkingNet,
                                    shape = FieldRadius,
                                    onClick = { scope.launch { if (ensureServerOnline()) statusText = "Связь с сервером восстановлена." } },
                                    modifier = Modifier.fillMaxWidth()
                                ) { Text(if (checkingNet) "Проверяю..." else "Проверить связь") }
                            }
                        }
                    }
                    if (steps.isEmpty()) {
                        if (noStartMode) {
                            Button(enabled = !busy && selected != null, shape = FieldRadius, onClick = {
                                val dev = selected ?: return@Button
                                busy = true; rawJson = ""; showLog = false; ignitionSnap = null
                                scope.launch {
                                    if (!ensureServerOnline()) { busy = false; return@launch }
                                    statusText = "Опрашиваю датчики на зажигании..."
                                    runCatching { Elm327Engine(dev).scanIgnitionOnly(carInfo.ifBlank { "не указано" }) }
                                        .onSuccess { ignitionSnap = it; rawJson = it.toString(2); statusText = "Готово. Выбери действие ниже." }
                                        .onFailure { statusText = "Ошибка: ${it.message}" }
                                    busy = false
                                }
                            }, modifier = Modifier.fillMaxWidth().height(50.dp)) { Text(if (busy) "Идёт опрос..." else "Опросить на зажигании") }
                            ignitionSnap?.let { stage1 ->
                                Button(enabled = !busy && selected != null, shape = FieldRadius, onClick = {
                                    val dev = selected ?: return@Button
                                    busy = true; showLog = false
                                    scope.launch {
                                        if (!ensureServerOnline()) { busy = false; return@launch }
                                        crankTimerSec = 5; statusText = "Крути стартером 5 секунд..."
                                        runCatching {
                                            JSONObject().put("mode", "no_start_full").put("ignition_stage", stage1)
                                                .put("crank_stage", Elm327Engine(dev).scanCranking(5))
                                        }.onSuccess { c ->
                                            rawJson = c.toString(2)
                                            sendToAi("Прокрутка стартером", "[Не заводится, стартер крутит] ", "не запускается", c)
                                        }.onFailure { crankTimerSec = 0; statusText = "Ошибка: ${it.message}"; busy = false }
                                    }
                                }, modifier = Modifier.fillMaxWidth().height(50.dp)) {
                                    Text(if (crankTimerSec > 0) "Прокрутка: $crankTimerSec сек" else "Покрутить стартером 5 сек")
                                }
                                OutlinedButton(enabled = !busy, shape = FieldRadius, onClick = {
                                    busy = true; showLog = false; rawJson = stage1.toString(2)
                                    scope.launch {
                                        if (!ensureServerOnline()) { busy = false; return@launch }
                                        statusText = "Готовлю данные..."
                                        sendToAi("Без прокрутки", "[Не заводится, стартер не крутит] ", "нет прокрутки", stage1)
                                    }
                                }, modifier = Modifier.fillMaxWidth()) { Text("Стартер не крутит — разобрать") }
                            }
                        } else {
                            val dur = if (focusLoad) 20 else 15
                            Button(enabled = !busy && selected != null, shape = FieldRadius, onClick = {
                                val dev = selected ?: return@Button
                                busy = true; rawJson = ""; showLog = false
                                scope.launch {
                                    if (!ensureServerOnline()) { busy = false; return@launch }
                                    mainTimerSec = dur; statusText = "Снимаю параметры ($dur сек)..."
                                    runCatching { Elm327Engine(dev).scanSnapshot(carInfo.ifBlank { "не указано" }, dur, focusLoad) }
                                        .onSuccess { rawJson = it.toString(2); sendToAi("Первичная проверка", "", "общая проверка", it) }
                                        .onFailure { mainTimerSec = 0; statusText = "Ошибка: ${it.message}"; busy = false }
                                }
                            }, modifier = Modifier.fillMaxWidth().height(50.dp)) {
                                Text(if (mainTimerSec > 0) "Запись: $mainTimerSec сек" else if (busy) "Идёт проверка..." else "Проверить автомобиль")
                            }
                        }
                    }
                    if (busy && !checkingNet) {
                        AnalysisProgressCard(active = analyzing, fallbackText = statusText)
                    } else if (statusText.isNotEmpty()) {
                        Text(statusText, style = MaterialTheme.typography.bodySmall, color = RemDocColors.Muted)
                    }
                    ResultCards(
                        steps = steps, busy = busy, hasAdapter = selected != null,
                        onLatestStepPositioned = { y -> latestStepY = y },
                        onRunNextStep = { ns, qs, answer ->
                            val dev = selected ?: return@ResultCards
                            busy = true; showLog = false
                            val replyNote = formatReplyNote(qs, answer)
                            scope.launch {
                                if (!ensureServerOnline()) { busy = false; return@launch }
                                statusText = ns.instruction.ifBlank { "Записываю контрольный замер..." }
                                runCatching { Elm327Engine(dev).scanSelectedPids(carInfo.ifBlank { "не указано" }, ns.pids, ns.durationSec) }
                                    .onSuccess { rawJson = it.toString(2); sendToAi("Контрольный замер", replyNote + "[Шаг: ${ns.buttonText}] ", "уточнение", it) }
                                    .onFailure { statusText = "Ошибка: ${it.message}"; busy = false }
                            }
                        },
                        onRunDemoNextStep = { ns, qs, answer ->
                            busy = true; showLog = false
                            val replyNote = formatReplyNote(qs, answer)
                            scope.launch {
                                if (!ensureServerOnline()) { busy = false; return@launch }
                                val snap = buildDemoSnapshot(carInfo, ns.durationSec)
                                rawJson = snap.toString(2); statusText = "Выполняю шаг: ${ns.buttonText}..."
                                sendToAi("Контрольный замер", replyNote + "[Шаг: ${ns.buttonText}] ", "уточнение", snap)
                            }
                        },
                        onSendReply = { qs, answer ->
                            val snap = lastSnap ?: return@ResultCards
                            busy = true; showLog = false
                            scope.launch {
                                if (!ensureServerOnline()) { busy = false; return@launch }
                                statusText = "Пересматриваю разбор с учётом дополнений..."
                                sendToAi("Дополнение владельца", formatReplyNote(qs, answer), "уточнение", snap)
                            }
                        }
                    )
                    if (rawJson.isNotEmpty()) {
                        Text(
                            if (showLog) "Скрыть лог" else "Посмотреть лог",
                            fontSize = 12.sp,
                            color = RemDocColors.Muted,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().clickable { showLog = !showLog }.padding(vertical = 6.dp)
                        )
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
