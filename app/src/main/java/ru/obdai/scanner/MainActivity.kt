package ru.obdai.scanner
import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color as AndroidColor
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.speech.RecognizerIntent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
private val CONDITION_TAGS = listOf(
    "На холодную", "На горячую", "Под нагрузкой", "После заправки", "После ремонта/ТО"
)
private val FUEL_TYPES = listOf("Бензин", "Дизель", "Газ / ГБО", "Гибрид")
private data class ScanDraft(
    val stepLabel: String,
    val note: String,
    val fallback: String,
    val isNextStep: Boolean,
    val nextSpec: NextStepSpec?,
    val snapJson: String,
    val summaryLine: String
)
private fun summarizeSnapshot(snap: JSONObject): String {
    val dur = snap.optInt("window_sec", 0)
    val metrics = snap.optJSONArray("metrics")
    var rpmText = ""
    if (metrics != null) {
        for (i in 0 until metrics.length()) {
            val m = metrics.optJSONObject(i) ?: continue
            if (m.optString("pid") == "rpm") {
                val min = m.optDouble("min", 0.0).toInt()
                val max = m.optDouble("max", 0.0).toInt()
                if (max > 0) rpmText = " • обороты $min–$max об/мин"
            }
        }
    }
    return if (dur > 0) "Замер $dur сек$rpmText" else "Снимок датчиков готов"
}
private fun detectFuelFromCarText(car: String): String? {
    val low = car.lowercase()
    val dieselHints = listOf("дизел", "diesel", "tdi", "dci", "cdi", "crdi", "hdi", "jtd", "tdci", "d4d", "d-4d", "yd25", "zd30", "1kd", "2kd", "4d56", "4m40", "4m41", "om642", "om646", "m57", "n47", "b47")
    if (dieselHints.any { it in low }) return "Дизель"
    val gasHints = listOf("газ", "гбо", "lpg", "cng", "пропан", "метан")
    if (gasHints.any { it in low }) return "Газ / ГБО"
    val hybridHints = listOf("гибрид", "hybrid", "prius", "приус", "e-power")
    if (hybridHints.any { it in low }) return "Гибрид"
    val petrolHints = listOf("бенз", "petrol", "tsi", "tfsi", "fsi", "gdi", "mpi", "vtec", "vvti", "vvt-i", "1zz", "2az", "2gr", "k20", "k24", "qr25", "vq35")
    if (petrolHints.any { it in low }) return "Бензин"
    return null
}
private fun validateCarAndFuel(car: String, fuel: String): String? {
    val clean = car.trim()
    if (clean.length < 3) return "Укажите марку, модель и объём или код двигателя (например: Nissan Pathfinder 2.5)."
    val hasWord = Regex("[А-Яа-яA-Za-z]{2,}").containsMatchIn(clean)
    val hasEngine = Regex("""(\d+[.,]\d+)|(\b\d{3,4}\b)|([A-Za-zА-Яа-я]{1,4}\d{1,4}[A-Za-zА-Яа-я0-9]*)""").containsMatchIn(clean)
    if (!hasWord || !hasEngine) {
        return "Укажите объём или индекс двигателя (например: 2.5, 1.6 или YD25)."
    }
    if (fuel.isBlank() && detectFuelFromCarText(clean) == null) {
        return "Выберите тип двигателя кнопкой ниже (Бензин, Дизель, Газ / ГБО или Гибрид)."
    }
    return null
}
private fun currentDateTimeLabel(): String =
    SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault()).format(Date())
@Suppress("DEPRECATION")
private fun triggerVibrate(context: Context, doublePulse: Boolean) {
    runCatching {
        val vib = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        } ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val effect = if (doublePulse) {
                VibrationEffect.createWaveform(longArrayOf(0, 140, 110, 180), -1)
            } else {
                VibrationEffect.createOneShot(130, VibrationEffect.DEFAULT_AMPLITUDE)
            }
            vib.vibrate(effect)
        } else {
            if (doublePulse) vib.vibrate(longArrayOf(0, 140, 110, 180), -1) else vib.vibrate(130)
        }
    }
}
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT)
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
    val deviceId = remember { AiClient.deviceId(context) }
    var activeTab by remember { mutableIntStateOf(0) }
    var showWallet by remember { mutableStateOf(false) }
    var showHistory by remember { mutableStateOf(false) }
    var testerMode by remember { mutableStateOf(prefs.getBoolean("tester_mode", false)) }
    var walletState by remember { mutableStateOf<WalletState?>(null) }
    var showLowBalanceDialog by remember { mutableStateOf(false) }
    var savedHistory by remember {
        mutableStateOf(DiagHistoryStore.load(prefs.getString("diag_history_json", "").orEmpty()))
    }
    var openedHistoryId by remember { mutableStateOf<String?>(null) }
    var showWelcome by remember { mutableStateOf(!prefs.getBoolean("hide_welcome", false)) }
    var dontShowAgain by remember { mutableStateOf(false) }
    var showConnectHelp by remember { mutableStateOf(false) }
    var devices by remember { mutableStateOf<List<BluetoothDevice>>(emptyList()) }
    var selectedAddress by remember { mutableStateOf(prefs.getString("last_bt_addr", null)) }
    var adapterOnline by remember { mutableStateOf<Boolean?>(null) }
    var checkingAdapter by remember { mutableStateOf(false) }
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
    var sessionVin by remember { mutableStateOf(prefs.getString("session_vin", "") ?: "") }
    var vinChangedAlert by remember { mutableStateOf<String?>(null) }
    var carInfo by remember { mutableStateOf(prefs.getString("car_info", "") ?: "") }
    var fuelType by remember { mutableStateOf(prefs.getString("fuel_type", "") ?: "") }
    var fuelAutoDetected by remember { mutableStateOf(false) }
    var carError by remember { mutableStateOf<String?>(null) }
    var symptom by remember { mutableStateOf(prefs.getString("symptom", "") ?: "") }
    var voiceAddedHint by remember { mutableStateOf(false) }
    var voiceUnavailable by remember { mutableStateOf(false) }
    var statusText by remember { mutableStateOf("") }
    var serverOnline by remember { mutableStateOf<Boolean?>(null) }
    var checkingNet by remember { mutableStateOf(false) }
    var sessionId by remember { mutableStateOf(prefs.getString("active_session_id", "")?.ifBlank { null } ?: UUID.randomUUID().toString()) }
    var steps by remember { mutableStateOf<List<SessionStep>>(emptyList()) }
    var latestStepY by remember { mutableFloatStateOf(0f) }
    var historyJson by remember { mutableStateOf(JSONArray()) }
    var rawJson by remember { mutableStateOf("") }
    var showLog by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var analyzing by remember { mutableStateOf(false) }
    var mainTimerSec by remember { mutableIntStateOf(0) }
    var crankTimerSec by remember { mutableIntStateOf(0) }
    var pendingDraft by remember {
        val saved = prefs.getString("saved_draft_json", "").orEmpty()
        val parsed = runCatching {
            if (saved.isBlank()) null else JSONObject(saved).let { o ->
                val ns = if (o.has("next_spec") && !o.isNull("next_spec")) {
                    val n = o.getJSONObject("next_spec")
                    val arr = n.optJSONArray("pids") ?: JSONArray()
                    val pids = buildList { for (i in 0 until arr.length()) add(arr.getString(i)) }
                    NextStepSpec(true, n.optString("button_text", "Запись"), n.optString("instruction"), n.optInt("duration_sec", 15), pids)
                } else null
                ScanDraft(
                    stepLabel = o.getString("step_label"),
                    note = o.getString("note"),
                    fallback = o.getString("fallback"),
                    isNextStep = o.getBoolean("is_next_step"),
                    nextSpec = ns,
                    snapJson = o.getString("snap_json"),
                    summaryLine = o.getString("summary_line")
                )
            }
        }.getOrNull()
        mutableStateOf(parsed)
    }
    val voiceLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            val spoken = res.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.trim().orEmpty()
            if (spoken.isNotEmpty()) {
                val updated = if (symptom.isBlank()) spoken else "${symptom.trimEnd()} $spoken"
                symptom = updated
                prefs.edit().putString("symptom", updated).apply()
                voiceAddedHint = true
            }
        }
    }
    val selected = devices.firstOrNull { it.address == selectedAddress }
    val inputsLocked = steps.isNotEmpty() || pendingDraft != null || busy
    val lowerSymptom = symptom.lowercase()
    val focusLoad = "Под нагрузкой" in selectedTags ||
        listOf("разгон", "тяг", "обгон", "горк", "на ходу").any { it in lowerSymptom }
    DisposableEffect(busy) {
        val win = (context as? Activity)?.window
        if (busy) win?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else win?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { win?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }
    BackHandler(enabled = showWelcome || showConnectHelp || showWallet || showHistory || activeTab != 0) {
        when {
            showWelcome -> showWelcome = false
            showConnectHelp -> showConnectHelp = false
            showWallet -> showWallet = false
            showHistory && openedHistoryId != null -> openedHistoryId = null
            showHistory -> showHistory = false
            activeTab != 0 -> activeTab = 0
        }
    }
    fun persistHistory(updated: List<SavedDiagRecord>) {
        savedHistory = updated.take(30)
        prefs.edit().putString("diag_history_json", DiagHistoryStore.serialize(savedHistory)).apply()
    }
    fun recordSessionStep(sid: String, carLabel: String, vinCode: String, problemText: String, updatedSteps: List<SessionStep>) {
        val existing = savedHistory.firstOrNull { it.sessionId == sid }
        val item = SavedDiagRecord(
            sessionId = sid,
            date = existing?.date ?: currentDateTimeLabel(),
            car = existing?.car?.ifBlank { carLabel } ?: carLabel,
            vin = existing?.vin?.ifBlank { vinCode } ?: vinCode,
            symptom = existing?.symptom?.ifBlank { problemText } ?: problemText,
            steps = updatedSteps
        )
        persistHistory(listOf(item) + savedHistory.filterNot { it.sessionId == sid })
    }
    fun applySnapshotMeta(snap: JSONObject) {
        val detected = snap.optString("ecu_detected_fuel").trim()
        if (detected.isNotEmpty() && fuelType.isBlank() && !inputsLocked) {
            fuelType = detected
            fuelAutoDetected = true
            carError = null
            prefs.edit().putString("fuel_type", detected).apply()
        }
        val vin = snap.optString("vin").trim()
        if (vin.length == 17) {
            if (sessionVin.isNotBlank() && sessionVin != vin && (steps.isNotEmpty() || pendingDraft != null)) {
                vinChangedAlert = vin
            } else if (sessionVin.isBlank()) {
                sessionVin = vin
                prefs.edit().putString("session_vin", vin).apply()
            }
        }
    }
    fun saveDraft(draft: ScanDraft?) {
        pendingDraft = draft
        if (draft == null) {
            prefs.edit().remove("saved_draft_json").apply()
        } else {
            val o = JSONObject()
                .put("step_label", draft.stepLabel)
                .put("note", draft.note)
                .put("fallback", draft.fallback)
                .put("is_next_step", draft.isNextStep)
                .put("snap_json", draft.snapJson)
                .put("summary_line", draft.summaryLine)
            draft.nextSpec?.let { ns ->
                o.put(
                    "next_spec",
                    JSONObject()
                        .put("button_text", ns.buttonText)
                        .put("instruction", ns.instruction)
                        .put("duration_sec", ns.durationSec)
                        .put("pids", JSONArray(ns.pids))
                )
            }
            prefs.edit().putString("saved_draft_json", o.toString()).putString("active_session_id", sessionId).apply()
        }
    }
    suspend fun refreshServerAndWallet() {
        checkingNet = true
        val ok = AiClient.pingServer()
        serverOnline = ok
        checkingNet = false
        if (ok) {
            runCatching { AiClient.fetchWallet(deviceId) }.onSuccess { walletState = it }
        }
    }
    suspend fun verifyAdapter(dev: BluetoothDevice?) {
        if (dev == null) { adapterOnline = null; return }
        checkingAdapter = true
        val ok = Elm327Engine(dev).pingAdapter()
        adapterOnline = ok
        checkingAdapter = false
    }
    LaunchedEffect(Unit) {
        refreshServerAndWallet()
        val pendingJob = prefs.getString("active_job_id", "").orEmpty()
        if (pendingJob.isNotBlank()) {
            busy = true; analyzing = true
            statusText = "Восстанавливаю незавершённый разбор..."
            val savedLabel = prefs.getString("active_job_label", "Разбор").orEmpty()
            val savedSid = prefs.getString("active_job_sid", sessionId).orEmpty()
            val savedCar = prefs.getString("active_job_car", "").orEmpty()
            val savedVin = prefs.getString("active_job_vin", "").orEmpty()
            val savedProb = prefs.getString("active_job_prob", "").orEmpty()
            runCatching { AiClient.resumeJob(pendingJob) }
                .onSuccess { res ->
                    prefs.edit().remove("active_job_id").apply()
                    saveDraft(null)
                    val num = steps.size + 1
                    val updated = steps + SessionStep(num, savedLabel, res)
                    steps = updated
                    recordSessionStep(savedSid, savedCar, savedVin, savedProb, updated)
                    statusText = ""
                    runCatching { AiClient.fetchWallet(deviceId) }.onSuccess { walletState = it }
                }
                .onFailure {
                    prefs.edit().remove("active_job_id").apply()
                    statusText = ""
                }
            analyzing = false; busy = false
        }
    }
    LaunchedEffect(mainTimerSec) {
        if (mainTimerSec > 0) { delay(1000); mainTimerSec -= 1 }
    }
    LaunchedEffect(crankTimerSec) {
        if (crankTimerSec > 0) { delay(1000); crankTimerSec -= 1 }
    }
    LaunchedEffect(steps.size) {
        if (steps.isNotEmpty() && activeTab == 0 && !showWallet && !showHistory) {
            delay(80)
            scrollState.animateScrollTo(latestStepY.toInt().coerceAtLeast(0))
        }
    }

    fun resetSession() {
        steps = emptyList(); historyJson = JSONArray(); selectedTags = emptySet()
        lastSnap = null; ignitionSnap = null; rawJson = ""; showLog = false; statusText = ""
        mainTimerSec = 0; crankTimerSec = 0; latestStepY = 0f; carError = null
        fuelType = ""; fuelAutoDetected = false; sessionVin = ""; vinChangedAlert = null
        voiceAddedHint = false
        sessionId = UUID.randomUUID().toString()
        prefs.edit().putString("active_session_id", sessionId).remove("fuel_type").remove("session_vin").remove("active_job_id").apply()
        saveDraft(null)
    }
    fun fullCarLabel(): String {
        val base = carInfo.trim()
        return if (fuelType.isBlank() || fuelType.lowercase() in base.lowercase()) base else "$base ($fuelType)"
    }
    fun checkCarValid(): Boolean {
        val err = validateCarAndFuel(carInfo, fuelType)
        carError = err
        if (err != null) {
            scope.launch { scrollState.animateScrollTo(0) }
            return false
        }
        return true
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
        if (chosen != null) {
            prefs.edit().putString("last_bt_addr", chosen.address).apply()
            scope.launch { verifyAdapter(chosen) }
        } else {
            adapterOnline = null
            statusText = "Спаренные адаптеры не найдены."
        }
    }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) loadPaired() else statusText = "Нужно разрешение Bluetooth."
    }
    fun requestDevices() {
        val need = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
        if (need) permLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT) else loadPaired()
    }
    fun sendToAi(label: String, note: String, fallback: String, snap: JSONObject, clearDraftOnSuccess: Boolean = false) {
        mainTimerSec = 0; crankTimerSec = 0
        val payload = JSONObject(snap.toString()).apply {
            if (includeErased && erasedArchive.isNotEmpty()) {
                put("erased_before_scan", JSONArray(erasedArchive))
            }
        }
        lastSnap = payload
        analyzing = true
        val activeSid = sessionId
        val activeCar = fullCarLabel()
        val activeVin = snap.optString("vin").ifBlank { sessionVin }
        val activeProblem = symptom.trim()
        val jobId = UUID.randomUUID().toString()
        prefs.edit()
            .putString("active_job_id", jobId)
            .putString("active_job_label", label)
            .putString("active_job_sid", activeSid)
            .putString("active_job_car", activeCar)
            .putString("active_job_vin", activeVin)
            .putString("active_job_prob", activeProblem)
            .apply()
        val fullQuery = buildSymptomPrefix() + note + symptom.ifBlank { fallback }
        scope.launch {
            runCatching { AiClient.analyze(deviceId, activeSid, fullQuery, payload, historyJson, jobId) }
                .onSuccess { res ->
                    prefs.edit().remove("active_job_id").apply()
                    serverOnline = true
                    if (clearDraftOnSuccess) saveDraft(null)
                    val curWallet = walletState
                    if (res.balanceAfter != null || res.isVip) {
                        walletState = WalletState(
                            balance = res.balanceAfter ?: (curWallet?.balance ?: 49),
                            price = curWallet?.price ?: 49,
                            isVip = res.isVip,
                            transferCode = curWallet?.transferCode.orEmpty(),
                            tx = curWallet?.tx.orEmpty()
                        )
                    }
                    val num = steps.size + 1
                    val updatedSteps = steps + SessionStep(num, label, res)
                    steps = updatedSteps
                    recordSessionStep(activeSid, activeCar, activeVin, activeProblem, updatedSteps)
                    historyJson = JSONArray(historyJson.toString()).put(
                        JSONObject().put("step", num).put("mode", label).put("summary", res.summary)
                    )
                    statusText = ""
                    runCatching { AiClient.fetchWallet(deviceId) }.onSuccess { walletState = it }
                }
                .onFailure { err ->
                    prefs.edit().remove("active_job_id").apply()
                    if (err is InsufficientFundsException) {
                        walletState = WalletState(err.currentBalance, walletState?.price ?: 49, false, walletState?.transferCode.orEmpty(), walletState?.tx.orEmpty())
                        showLowBalanceDialog = true
                        statusText = ""
                    } else {
                        statusText = "Не удалось получить разбор: ${err.message}. Данные сохранены, можно отправить повторно."
                    }
                }
            analyzing = false; busy = false
        }
    }

    if (showLowBalanceDialog) {
        AlertDialog(
            onDismissRequest = { showLowBalanceDialog = false },
            title = { Text("Недостаточно средств") },
            text = {
                Text(
                    "На счёте ${walletState?.balance ?: 0} ₽, а для новой диагностики нужно ${walletState?.price ?: 49} ₽. " +
                        "Ваш записанный замер сохранён — откройте кошелёк, пополните баланс или введите промокод и отправьте его без повторного подключения к авто.",
                    style = MaterialTheme.typography.bodySmall
                )
            },
            dismissButton = { TextButton(onClick = { showLowBalanceDialog = false }) { Text("Закрыть") } },
            confirmButton = {
                Button(onClick = {
                    showLowBalanceDialog = false
                    showHistory = false
                    showWallet = true
                }) { Text("Открыть кошелёк") }
            }
        )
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
        busy -> "Идёт обмен..."
        steps.isNotEmpty() -> "Шаг ${steps.size} • готово"
        adapterOnline == true -> "Готов к диагностике"
        else -> "Подключи адаптер ›"
    }
    val isVip = walletState?.isVip == true
    Scaffold(
        containerColor = RemDocColors.Background,
        modifier = Modifier.fillMaxSize().imePadding(),
        topBar = {
            Box(
                Modifier.fillMaxWidth()
                    .clip(RoundedCornerShape(bottomStart = 24.dp, bottomEnd = 24.dp))
                    .background(Brush.horizontalGradient(listOf(Color(0xFF0F172A), Color(0xFF1E3A8A))))
                    .statusBarsPadding()
                    .padding(horizontal = 14.dp, vertical = 12.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f).padding(end = 6.dp)
                        ) {
                            Surface(color = Color.White.copy(alpha = 0.14f), shape = RoundedCornerShape(10.dp)) {
                                Icon(
                                    painterResource(R.drawable.ic_nav_diag),
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.padding(7.dp).size(18.dp)
                                )
                            }
                            Column(Modifier.weight(1f)) {
                                Text(
                                    "RemDoc",
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    subtitleText,
                                    fontSize = 11.sp,
                                    color = if (subtitleText.endsWith("›")) Color(0xFF93C5FD) else Color.White.copy(alpha = 0.78f),
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.clickable { showConnectHelp = true }
                                )
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Surface(
                                color = Color.White.copy(alpha = 0.16f),
                                shape = RoundedCornerShape(50),
                                modifier = Modifier.clickable {
                                    val next = !showWallet
                                    showWallet = next
                                    if (next) showHistory = false
                                }
                            ) {
                                Text(
                                    if (isVip) "VIP" else "${walletState?.balance ?: 49} ₽",
                                    Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    softWrap = false,
                                    color = if (isVip) Color(0xFF4ADE80) else Color(0xFF93C5FD)
                                )
                            }
                            if (!showWallet && !showHistory && activeTab == 0 && (steps.isNotEmpty() || pendingDraft != null)) {
                                Surface(
                                    color = Color.White.copy(alpha = 0.16f),
                                    shape = RoundedCornerShape(50),
                                    modifier = Modifier.clickable(enabled = !busy && !analyzing) { resetSession() }
                                ) {
                                    Text("Новая", Modifier.padding(horizontal = 8.dp, vertical = 5.dp), fontSize = 11.sp, maxLines = 1, softWrap = false, color = Color.White)
                                }
                            } else if (testerMode && !showWallet && !showHistory && activeTab == 0) {
                                Surface(
                                    color = Color.White.copy(alpha = 0.16f),
                                    shape = CircleShape,
                                    modifier = Modifier.clickable(enabled = !busy) {
                                        if (!checkCarValid()) return@clickable
                                        busy = true; showLog = false
                                        val snap = buildDemoSnapshot(fullCarLabel(), if (focusLoad) 20 else 15)
                                        applySnapshotMeta(snap)
                                        rawJson = snap.toString(2)
                                        saveDraft(ScanDraft("Первичная проверка", "", "общая проверка", false, null, snap.toString(), summarizeSnapshot(snap)))
                                        statusText = "Демо-замер записан. Проверьте данные и нажмите «Отправить данные на разбор»."
                                        busy = false
                                    }
                                ) {
                                    Text("Д", Modifier.padding(horizontal = 8.dp, vertical = 5.dp), fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, color = Color.White)
                                }
                            }
                            Surface(
                                color = if (showHistory) Color.White.copy(alpha = 0.30f) else Color.White.copy(alpha = 0.16f),
                                shape = RoundedCornerShape(50),
                                modifier = Modifier.clickable {
                                    val next = !showHistory
                                    showHistory = next
                                    if (next) {
                                        showWallet = false
                                        openedHistoryId = null
                                    }
                                }
                            ) {
                                Text("История", Modifier.padding(horizontal = 8.dp, vertical = 5.dp), fontSize = 11.sp, maxLines = 1, softWrap = false, color = Color.White)
                            }
                        }
                    }
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            val netDot = when {
                                checkingNet -> Color.White.copy(alpha = 0.5f)
                                serverOnline == true -> Color(0xFF4ADE80)
                                serverOnline == false -> Color(0xFFF87171)
                                else -> Color.White.copy(alpha = 0.5f)
                            }
                            val netText = when {
                                checkingNet -> "Проверяю связь с сервером..."
                                serverOnline == true -> "Связь с сервером установлена"
                                serverOnline == false -> "Нет связи с сервером"
                                else -> "Ожидание проверки связи"
                            }
                            Box(Modifier.size(7.dp).clip(CircleShape).background(netDot))
                            Text(netText, fontSize = 11.sp, color = Color.White.copy(alpha = 0.82f))
                        }
                        if (serverOnline == false && !checkingNet) {
                            Text(
                                "Повторить",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                color = Color(0xFF93C5FD),
                                modifier = Modifier.clickable { scope.launch { refreshServerAndWallet() } }
                            )
                        }
                    }
                    if (!showWallet && !showHistory && activeTab != 3) {
                        Surface(color = Color.White.copy(alpha = 0.12f), shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                        val dotColor = when {
                                            checkingAdapter -> Color(0xFFFACC15)
                                            adapterOnline == true -> Color(0xFF4ADE80)
                                            selected != null && adapterOnline == false -> Color(0xFFFB923C)
                                            else -> Color.White.copy(alpha = 0.45f)
                                        }
                                        val adapterLabel = when {
                                            selected == null -> "Адаптер не выбран"
                                            checkingAdapter -> "${selected.name ?: "OBD-II"} • проверка..."
                                            adapterOnline == true -> "${selected.name ?: "OBD-II"} • подключён"
                                            adapterOnline == false -> "${selected.name ?: "OBD-II"} • не в сети"
                                            else -> selected.name ?: selected.address
                                        }
                                        Box(Modifier.size(8.dp).clip(CircleShape).background(dotColor))
                                        Spacer(Modifier.width(8.dp))
                                        Text(adapterLabel, style = MaterialTheme.typography.bodySmall, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
                                if (selected != null && adapterOnline == false && !checkingAdapter) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                        Text(
                                            "Повторить",
                                            fontSize = 11.5.sp,
                                            color = Color(0xFF93C5FD),
                                            modifier = Modifier.clickable { scope.launch { verifyAdapter(selected) } }
                                        )
                                        Text(
                                            "Как подключить",
                                            fontSize = 11.5.sp,
                                            color = Color(0xFFFDE68A),
                                            modifier = Modifier.clickable { showConnectHelp = true }
                                        )
                                    }
                                }
                                if (devicesExpanded) {
                                    devices.forEach { dev ->
                                        OutlinedButton(onClick = {
                                            selectedAddress = dev.address; devicesExpanded = false
                                            prefs.edit().putString("last_bt_addr", dev.address).apply()
                                            scope.launch { verifyAdapter(dev) }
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
                        selected = !showWallet && !showHistory && activeTab == idx,
                        onClick = {
                            showWallet = false
                            showHistory = false
                            openedHistoryId = null
                            activeTab = idx
                        },
                        icon = { Icon(painterResource(iconRes), contentDescription = label) },
                        label = { Text(label, fontSize = 11.sp, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) }
                    )
                }
            }
        }
    ) { innerPadding ->
        Column(
            Modifier.fillMaxSize().padding(innerPadding)
                .verticalScroll(scrollState).padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (showWallet) {
                WalletScreen(
                    deviceId = deviceId,
                    wallet = walletState,
                    savedSessionIds = savedHistory.map { it.sessionId }.toSet(),
                    onOpenSavedSession = { sid ->
                        showWallet = false
                        openedHistoryId = sid
                        showHistory = true
                    },
                    onWalletUpdated = { walletState = it },
                    onBack = { showWallet = false }
                )
            } else if (showHistory) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (openedHistoryId == null) {
                        Row(Modifier.fillMaxWidth(), Arrangement.End) {
                            TextButton(onClick = { showHistory = false }) { Text("Закрыть") }
                        }
                    }
                    HistoryTab(
                        records = savedHistory,
                        openedSessionId = openedHistoryId,
                        onSelectSession = { openedHistoryId = it },
                        onDeleteSession = { delId ->
                            persistHistory(savedHistory.filterNot { it.sessionId == delId })
                        }
                    )
                }
            } else when (activeTab) {
                1 -> LiveParamsTab(
                    device = selected,
                    busy = busy,
                    testerMode = testerMode,
                    fuelType = fuelType,
                    fuelAutoDetected = fuelAutoDetected,
                    fuelLocked = inputsLocked,
                    onFuelTypeChange = { f ->
                        fuelType = f
                        fuelAutoDetected = false
                        carError = null
                        prefs.edit().putString("fuel_type", f).apply()
                    },
                    onFuelAutoDetected = { f ->
                        fuelType = f
                        fuelAutoDetected = true
                        carError = null
                        prefs.edit().putString("fuel_type", f).apply()
                    },
                    onBusyChange = { busy = it }
                )
                2 -> DtcTab(
                    device = selected, busy = busy,
                    testerMode = testerMode,
                    erasedArchive = erasedArchive, includeErased = includeErased,
                    onToggleIncludeErased = { includeErased = it },
                    onArchiveErased = { codes ->
                        val merged = (erasedArchive + codes).distinct().takeLast(20)
                        erasedArchive = merged
                        prefs.edit().putString("erased_dtcs", merged.joinToString(",")).apply()
                    },
                    onBusyChange = { busy = it }
                )
                3 -> MoreTab(
                    deviceId = deviceId,
                    lastRawLog = rawJson,
                    walletBalance = walletState?.balance ?: 49,
                    historyCount = savedHistory.size,
                    testerMode = testerMode,
                    onToggleTesterMode = {
                        val next = !testerMode
                        testerMode = next
                        prefs.edit().putBoolean("tester_mode", next).apply()
                    },
                    onOpenWallet = { showHistory = false; showWallet = true },
                    onOpenHistory = { showWallet = false; openedHistoryId = null; showHistory = true }
                )
                else -> {
                    vinChangedAlert?.let { newVin ->
                        Surface(
                            shape = CardRadius,
                            color = Color(0xFFFFFBEB),
                            border = BorderStroke(1.dp, Color(0xFFFDE68A)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    "Обнаружен другой автомобиль (VIN $newVin). Нажмите «Новая» в шапке, чтобы не смешивать данные двух машин.",
                                    fontSize = 12.5.sp,
                                    lineHeight = 17.sp,
                                    color = Color(0xFF92400E)
                                )
                                TextButton(onClick = { resetSession() }) { Text("Начать новую проверку") }
                            }
                        }
                    }
                    if (steps.isEmpty() && pendingDraft == null) {
                        Surface(
                            shape = CardRadius,
                            color = RemDocColors.Card,
                            border = BorderStroke(1.dp, RemDocColors.Border),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                                Box(Modifier.width(3.dp).fillMaxHeight().background(RemDocColors.Primary))
                                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(
                                        "Глубокая диагностика двигателя в разных режимах",
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = RemDocColors.Ink
                                    )
                                    Text(
                                        "• Сопоставляет датчики, поведение авто и историю ремонтов\n" +
                                            "• Назначает доп. замеры под нагрузкой и на нужных оборотах\n" +
                                            "• Показания датчиков и чтение ошибок — бесплатно",
                                        fontSize = 12.sp,
                                        lineHeight = 17.sp,
                                        color = RemDocColors.Muted
                                    )
                                    Text(
                                        "Как пользоваться программой ›",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = RemDocColors.Primary,
                                        modifier = Modifier.padding(top = 2.dp).clickable { showWelcome = true }
                                    )
                                }
                            }
                        }
                    }
                    Card(shape = CardRadius, colors = remDocCardColors(), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            if (inputsLocked && carInfo.isNotBlank()) {
                                Surface(color = RemDocColors.Background, shape = FieldRadius, modifier = Modifier.fillMaxWidth()) {
                                    Text(fullCarLabel(), Modifier.padding(horizontal = 12.dp, vertical = 10.dp), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                }
                            } else {
                                OutlinedTextField(
                                    value = carInfo, enabled = !inputsLocked,
                                    isError = carError != null,
                                    onValueChange = {
                                        carInfo = it; carError = null
                                        prefs.edit().putString("car_info", it).apply()
                                        val autoFuel = detectFuelFromCarText(it)
                                        if (autoFuel != null && fuelType != autoFuel) {
                                            fuelType = autoFuel
                                            fuelAutoDetected = false
                                            prefs.edit().putString("fuel_type", autoFuel).apply()
                                        }
                                    },
                                    label = { Text("Автомобиль и двигатель") },
                                    placeholder = { Text("Например: Nissan Pathfinder 2011, 2.5 YD25, АКПП") },
                                    shape = FieldRadius, colors = remDocFieldColors(), singleLine = true, modifier = Modifier.fillMaxWidth()
                                )
                                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                                    Text("Тип двигателя", fontSize = 12.5.sp, fontWeight = FontWeight.Medium, color = RemDocColors.Muted)
                                    if (fuelAutoDetected && fuelType.isNotBlank()) {
                                        Text("определено по ЭБУ", fontSize = 11.sp, fontWeight = FontWeight.Medium, color = Color(0xFF16A34A))
                                    }
                                }
                                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    FUEL_TYPES.forEach { fuel ->
                                        FilterChip(
                                            selected = fuelType == fuel,
                                            enabled = !inputsLocked,
                                            onClick = {
                                                fuelType = if (fuelType == fuel) "" else fuel
                                                fuelAutoDetected = false
                                                carError = null
                                                prefs.edit().putString("fuel_type", fuelType).apply()
                                            },
                                            label = { Text(fuel) }
                                        )
                                    }
                                }
                                carError?.let { err ->
                                    Text(err, fontSize = 12.sp, color = Color(0xFFB91C1C))
                                }
                            }
                            Text("Подробное описание проблемы", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = RemDocColors.Ink)
                            OutlinedTextField(
                                value = symptom, enabled = !inputsLocked,
                                onValueChange = { symptom = it; prefs.edit().putString("symptom", it).apply() },
                                placeholder = {
                                    Text(
                                        "Опишите поведение машины своими словами (желательно указать пробег и что меняли недавно)",
                                        fontSize = 13.sp
                                    )
                                },
                                trailingIcon = {
                                    TextButton(
                                        enabled = !inputsLocked,
                                        onClick = {
                                            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                                                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                                                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ru-RU")
                                                putExtra(RecognizerIntent.EXTRA_PROMPT, "Опишите поведение автомобиля голосом")
                                            }
                                            if (intent.resolveActivity(context.packageManager) != null) {
                                                voiceUnavailable = false
                                                voiceLauncher.launch(intent)
                                            } else {
                                                voiceUnavailable = true
                                            }
                                        }
                                    ) { Text("Голос", fontSize = 12.sp) }
                                },
                                shape = FieldRadius, colors = remDocFieldColors(), minLines = 3, maxLines = 6, modifier = Modifier.fillMaxWidth()
                            )
                            if (voiceAddedHint) {
                                Text(
                                    "Текст добавлен. Если есть что дополнить — нажмите на «Голос» снова, новая фраза допишется в конец.",
                                    fontSize = 11.5.sp,
                                    color = Color(0xFF16A34A)
                                )
                            } else if (voiceUnavailable) {
                                Text(
                                    "Голосовой ввод не поддерживается на этом устройстве.",
                                    fontSize = 11.5.sp,
                                    color = RemDocColors.Muted
                                )
                            }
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
                    pendingDraft?.let { draft ->
                        Surface(
                            shape = CardRadius,
                            color = Color(0xFFEFF6FF),
                            border = BorderStroke(1.dp, Color(0xFFBFDBFE)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text("Черновик замера сохранён", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF1E3A8A))
                                Text(
                                    "${draft.summaryLine}. Убедитесь, что замер выполнен по инструкции, и отправьте данные на разбор — или перезапишите заново.",
                                    fontSize = 12.5.sp,
                                    lineHeight = 17.sp,
                                    color = RemDocColors.Ink
                                )
                                Button(
                                    enabled = !busy,
                                    shape = FieldRadius,
                                    onClick = {
                                        val snapObj = runCatching { JSONObject(draft.snapJson) }.getOrNull() ?: return@Button
                                        busy = true; showLog = false
                                        sendToAi(draft.stepLabel, draft.note, draft.fallback, snapObj, clearDraftOnSuccess = true)
                                    },
                                    modifier = Modifier.fillMaxWidth().height(48.dp)
                                ) { Text(if (analyzing) "Отправляю..." else "Отправить данные на разбор") }
                                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(
                                        enabled = !busy && (selected != null || draft.isNextStep),
                                        shape = FieldRadius,
                                        onClick = {
                                            val ns = draft.nextSpec
                                            if (draft.isNextStep && ns != null) {
                                                val dev = selected
                                                if (dev != null) {
                                                    busy = true; showLog = false; statusText = "Перезаписываю контрольный замер..."
                                                    triggerVibrate(context, doublePulse = false)
                                                    scope.launch {
                                                        runCatching { Elm327Engine(dev).scanSelectedPids(fullCarLabel(), ns.pids, ns.durationSec) }
                                                            .onSuccess {
                                                                triggerVibrate(context, doublePulse = true)
                                                                applySnapshotMeta(it)
                                                                rawJson = it.toString(2)
                                                                saveDraft(draft.copy(snapJson = it.toString(), summaryLine = summarizeSnapshot(it)))
                                                                statusText = "Новый контрольный замер сохранён."
                                                            }
                                                            .onFailure { statusText = friendlyObdError(it) }
                                                        busy = false
                                                    }
                                                } else {
                                                    val snap = buildDemoSnapshot(fullCarLabel(), ns.durationSec)
                                                    rawJson = snap.toString(2)
                                                    saveDraft(draft.copy(snapJson = snap.toString(), summaryLine = summarizeSnapshot(snap)))
                                                    statusText = "Демо-замер перезаписан."
                                                }
                                            } else {
                                                val dev = selected ?: return@OutlinedButton
                                                val dur = if (focusLoad) 20 else 15
                                                busy = true; showLog = false; statusText = "Проверяю обороты двигателя..."
                                                scope.launch {
                                                    runCatching {
                                                        val rpm = Elm327Engine(dev).readCurrentRpm()
                                                        if (rpm != null && rpm < 150.0) {
                                                            mainTimerSec = 0
                                                            statusText = "Двигатель не заведён (0 об/мин). Заведите мотор для записи параметров на холостом ходу или включите переключатель «Автомобиль не заводится» выше."
                                                            null
                                                        } else {
                                                            mainTimerSec = dur; statusText = "Перезаписываю параметры ($dur сек)..."
                                                            triggerVibrate(context, doublePulse = false)
                                                            Elm327Engine(dev).scanSnapshot(fullCarLabel(), dur, focusLoad)
                                                        }
                                                    }
                                                        .onSuccess { snap ->
                                                            if (snap != null) {
                                                                triggerVibrate(context, doublePulse = true)
                                                                applySnapshotMeta(snap)
                                                                rawJson = snap.toString(2)
                                                                saveDraft(draft.copy(snapJson = snap.toString(), summaryLine = summarizeSnapshot(snap)))
                                                                statusText = "Новый замер сохранён."
                                                            }
                                                        }
                                                        .onFailure { mainTimerSec = 0; statusText = friendlyObdError(it) }
                                                    busy = false
                                                }
                                            }
                                        },
                                        modifier = Modifier.weight(1f)
                                    ) { Text("Перезаписать") }
                                    TextButton(
                                        enabled = !busy,
                                        onClick = { saveDraft(null); statusText = "Черновик удалён." }
                                    ) { Text("Удалить", color = Color(0xFFB91C1C)) }
                                }
                            }
                        }
                    }
                    if (steps.isEmpty() && pendingDraft == null) {
                        if (noStartMode) {
                            Button(enabled = !busy && selected != null, shape = FieldRadius, onClick = {
                                if (!checkCarValid()) return@Button
                                val dev = selected ?: return@Button
                                busy = true; rawJson = ""; showLog = false; ignitionSnap = null
                                statusText = "Опрашиваю датчики на зажигании..."
                                scope.launch {
                                    runCatching { Elm327Engine(dev).scanIgnitionOnly(fullCarLabel()) }
                                        .onSuccess { applySnapshotMeta(it); ignitionSnap = it; rawJson = it.toString(2); statusText = "Готово. Выбери действие ниже." }
                                        .onFailure { statusText = friendlyObdError(it) }
                                    busy = false
                                }
                            }, modifier = Modifier.fillMaxWidth().height(50.dp)) { Text(if (busy) "Идёт опрос..." else "Опросить на зажигании") }
                            ignitionSnap?.let { stage1 ->
                                Button(enabled = !busy && selected != null, shape = FieldRadius, onClick = {
                                    val dev = selected ?: return@Button
                                    busy = true; crankTimerSec = 5; showLog = false; statusText = "Крути стартером 5 секунд..."
                                    triggerVibrate(context, doublePulse = false)
                                    scope.launch {
                                        runCatching {
                                            JSONObject().put("mode", "no_start_full").put("ignition_stage", stage1)
                                                .put("crank_stage", Elm327Engine(dev).scanCranking(5))
                                        }.onSuccess { c ->
                                            triggerVibrate(context, doublePulse = true)
                                            rawJson = c.toString(2); crankTimerSec = 0
                                            saveDraft(ScanDraft("Прокрутка стартером", "[Не заводится, стартер крутит] ", "не запускается", false, null, c.toString(), "Замер при прокрутке стартером 5 сек"))
                                            statusText = "Данные прокрутки сохранены."
                                        }.onFailure { crankTimerSec = 0; statusText = friendlyObdError(it) }
                                        busy = false
                                    }
                                }, modifier = Modifier.fillMaxWidth().height(50.dp)) {
                                    Text(if (crankTimerSec > 0) "Прокрутка: $crankTimerSec сек" else "Покрутить стартером 5 сек")
                                }
                                OutlinedButton(enabled = !busy, shape = FieldRadius, onClick = {
                                    rawJson = stage1.toString(2)
                                    saveDraft(ScanDraft("Без прокрутки", "[Не заводится, стартер не крутит] ", "нет прокрутки", false, null, stage1.toString(), "Снимок при включённом зажигании"))
                                    statusText = "Данные на зажигании сохранены."
                                }, modifier = Modifier.fillMaxWidth()) { Text("Стартер не крутит — сохранить замер") }
                            }
                        } else {
                            val dur = if (focusLoad) 20 else 15
                            Button(enabled = !busy && selected != null, shape = FieldRadius, onClick = {
                                if (!checkCarValid()) return@Button
                                val dev = selected ?: return@Button
                                busy = true; rawJson = ""; showLog = false; statusText = "Проверяю обороты двигателя..."
                                scope.launch {
                                    runCatching {
                                        val rpm = Elm327Engine(dev).readCurrentRpm()
                                        if (rpm != null && rpm < 150.0) {
                                            mainTimerSec = 0
                                            statusText = "Двигатель не заведён (0 об/мин). Заведите мотор для записи параметров на холостом ходу или включите переключатель «Автомобиль не заводится» выше."
                                            null
                                        } else {
                                            mainTimerSec = dur; statusText = "Снимаю параметры ($dur сек)..."
                                            triggerVibrate(context, doublePulse = false)
                                            Elm327Engine(dev).scanSnapshot(fullCarLabel(), dur, focusLoad)
                                        }
                                    }
                                        .onSuccess { snap ->
                                            if (snap != null) {
                                                triggerVibrate(context, doublePulse = true)
                                                applySnapshotMeta(snap)
                                                rawJson = snap.toString(2); mainTimerSec = 0
                                                saveDraft(ScanDraft("Первичная проверка", "", "общая проверка", false, null, snap.toString(), summarizeSnapshot(snap)))
                                                statusText = ""
                                            }
                                        }
                                        .onFailure { mainTimerSec = 0; statusText = friendlyObdError(it) }
                                    busy = false
                                }
                            }, modifier = Modifier.fillMaxWidth().height(50.dp)) {
                                Text(if (mainTimerSec > 0) "Запись: $mainTimerSec сек" else if (busy) "Идёт запись..." else "Записать параметры ($dur сек)")
                            }
                        }
                    }
                    if (busy && !checkingNet && !checkingAdapter) {
                        AnalysisProgressCard(active = analyzing, fallbackText = statusText)
                    } else if (statusText.isNotEmpty()) {
                        Text(statusText, style = MaterialTheme.typography.bodySmall, color = RemDocColors.Muted)
                    }
                    ResultCards(
                        steps = steps, busy = busy, hasAdapter = selected != null,
                        hasPendingDraft = pendingDraft != null,
                        onShareReport = {
                            val report = buildShareReportText(fullCarLabel(), sessionVin, currentDateTimeLabel(), symptom.trim(), steps)
                            shareDiagReport(context, report)
                        },
                        onLatestStepPositioned = { y -> latestStepY = y },
                        onRecordNextStep = { ns, qs, answer ->
                            val dev = selected ?: return@ResultCards
                            busy = true; showLog = false; statusText = ns.instruction.ifBlank { "Записываю контрольный замер..." }
                            triggerVibrate(context, doublePulse = false)
                            val replyNote = formatReplyNote(qs, answer) + "[Шаг: ${ns.buttonText}] "
                            scope.launch {
                                runCatching { Elm327Engine(dev).scanSelectedPids(fullCarLabel(), ns.pids, ns.durationSec) }
                                    .onSuccess {
                                        triggerVibrate(context, doublePulse = true)
                                        applySnapshotMeta(it)
                                        rawJson = it.toString(2)
                                        saveDraft(ScanDraft("Контрольный замер", replyNote, "уточнение", true, ns, it.toString(), summarizeSnapshot(it)))
                                        statusText = ""
                                    }
                                    .onFailure { statusText = friendlyObdError(it) }
                                busy = false
                            }
                        },
                        onRecordDemoNextStep = { ns, qs, answer ->
                            val replyNote = formatReplyNote(qs, answer) + "[Шаг: ${ns.buttonText}] "
                            val snap = buildDemoSnapshot(fullCarLabel(), ns.durationSec)
                            rawJson = snap.toString(2)
                            saveDraft(ScanDraft("Контрольный замер", replyNote, "уточнение", true, ns, snap.toString(), summarizeSnapshot(snap)))
                            statusText = ""
                        },
                        onSendReply = { qs, answer ->
                            val snap = lastSnap ?: return@ResultCards
                            busy = true; showLog = false; statusText = "Пересматриваю разбор с учётом дополнений..."
                            sendToAi("Дополнение владельца", formatReplyNote(qs, answer), "уточнение", snap)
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
