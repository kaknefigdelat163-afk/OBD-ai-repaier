package ru.obdai.scanner

import android.bluetooth.BluetoothDevice
import android.content.Context
import android.content.SharedPreferences
import android.graphics.Color as AndroidColor
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.PrintWriter
import java.io.StringWriter
import java.util.UUID

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        installCrashGuard()
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
        )
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val appDeviceId = AiClient.deviceId(applicationContext)
        setContent {
            RemDocTheme {
                RemDocApp(
                    lifecycleOwner = this@MainActivity,
                    prefs = prefs,
                    appDeviceId = appDeviceId
                )
            }
        }
    }

    private fun installCrashGuard() {
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                val sw = StringWriter()
                throwable.printStackTrace(PrintWriter(sw))
                val obj = JSONObject()
                    .put("stage", "app_crash")
                    .put("error", "${throwable.javaClass.simpleName}: ${throwable.message.orEmpty()}".take(300))
                    .put("log", "thread=${thread.name}\n${sw.toString().take(1800)}")
                getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putString(KEY_PENDING_CRASH_JSON, obj.toString())
                    .commit()
            }
            prev?.uncaughtException(thread, throwable)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RemDocApp(
    lifecycleOwner: LifecycleOwner,
    prefs: SharedPreferences,
    appDeviceId: String
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val diagScrollState = rememberScrollState()

    var currentTab by remember { mutableStateOf(MainTab.DIAG) }
    var subScreen by remember { mutableStateOf(SubScreen.NONE) }
    var showWelcome by remember { mutableStateOf(false) }
    var hideWelcome by remember { mutableStateOf(prefs.getBoolean(KEY_HIDE_WELCOME, false)) }
    var onboardingStep by remember {
        mutableIntStateOf(if (prefs.getBoolean(KEY_ONBOARDING_DONE, false)) 0 else 1)
    }
    var navBarHeightDp by remember { mutableStateOf(80.dp) }
    var showConnectHelp by remember { mutableStateOf(false) }
    var showDevicePicker by remember { mutableStateOf(false) }
    var showAllBtDevices by remember { mutableStateOf(false) }
    var showResetConfirm by remember { mutableStateOf(false) }

    var btEnabled by remember { mutableStateOf(Elm327Engine.isBluetoothEnabled(context)) }
    var pairedDevices by remember { mutableStateOf(loadPairedDevices(context, showAll = false)) }
    var selectedDevice by remember {
        val lastAddr = prefs.getString(KEY_LAST_BT_ADDR, null)
        val initial = if (!lastAddr.isNullOrBlank()) {
            loadPairedDevices(context, showAll = true).firstOrNull { it.address == lastAddr }
        } else {
            null
        }
        mutableStateOf(initial)
    }
    var activeEngine by remember { mutableStateOf<Elm327Engine?>(null) }
    var activeWorkJob by remember { mutableStateOf<Job?>(null) }
    var activeLiveJob by remember { mutableStateOf<Job?>(null) }
    var lastRawLog by remember { mutableStateOf("") }

    var carInfo by remember { mutableStateOf(prefs.getString(KEY_CAR_INFO, "") ?: "") }
    var carEngine by remember { mutableStateOf(prefs.getString(KEY_CAR_ENGINE, "") ?: "") }
    var carYear by remember { mutableStateOf(prefs.getString(KEY_CAR_YEAR, "") ?: "") }
    val savedFuel = remember { normalizeSavedFuel(prefs.getString(KEY_FUEL_TYPE, "Авто")) }
    var fuelType by remember { mutableStateOf(savedFuel) }
    var fuelLocked by remember { mutableStateOf(savedFuel != "Авто") }
    var fuelAutoDetected by remember { mutableStateOf(detectFuelFromCarText("$carInfo $carEngine")) }
    var fuelExpanded by remember { mutableStateOf(savedFuel == "Газ / ГБО" || savedFuel == "Гибрид") }
    var symptom by remember { mutableStateOf(prefs.getString(KEY_SYMPTOM, "") ?: "") }
    var selectedTags by remember { mutableStateOf(setOf<String>()) }
    var tagsExpanded by remember { mutableStateOf(false) }
    var noStartMode by remember { mutableStateOf(false) }
    var engineRunningDetected by remember { mutableStateOf(false) }

    var sessionId by remember {
        mutableStateOf(
            prefs.getString(KEY_ACTIVE_SESSION_ID, "")?.takeIf { it.isNotBlank() }
                ?: UUID.randomUUID().toString()
        )
    }
    var sessionVin by remember { mutableStateOf(prefs.getString(KEY_SESSION_VIN, "") ?: "") }
    var savedDraftJson by remember { mutableStateOf(loadJsonObjectOrNull(prefs.getString(KEY_SAVED_DRAFT_JSON, null))) }
    var steps by remember { mutableStateOf(deserializeStepsJson(prefs.getString(KEY_ACTIVE_STEPS_JSON, null))) }
    var historyJson by remember { mutableStateOf(loadJsonArrayOrEmpty(prefs.getString(KEY_ACTIVE_HISTORY_JSON, null))) }
    var lastSnapJson by remember { mutableStateOf(loadJsonObjectOrNull(prefs.getString(KEY_ACTIVE_LAST_SNAP_JSON, null))) }
    var step1Expanded by remember { mutableStateOf(steps.isEmpty()) }
    var diagViewportRootY by remember { mutableFloatStateOf(0f) }
    var latestStepY by remember { mutableFloatStateOf(0f) }
    var draftCardY by remember { mutableFloatStateOf(0f) }
    var scrollToDraftTrigger by remember { mutableIntStateOf(0) }
    var scrollToStepTrigger by remember { mutableIntStateOf(0) }
    var pendingCaptureNote by remember { mutableStateOf("") }

    var historyRecords by remember {
        mutableStateOf(DiagHistoryStore.load(prefs.getString(KEY_DIAG_HISTORY_JSON, "") ?: ""))
    }
    var openedHistorySessionId by remember { mutableStateOf<String?>(null) }
    var testerMode by remember { mutableStateOf(prefs.getBoolean(KEY_TESTER_MODE, false)) }

    var walletHasSpent by remember { mutableStateOf(prefs.getBoolean(KEY_CACHED_WALLET_HAS_SPENT, false)) }
    var walletState by remember {
        mutableStateOf(
            WalletState(
                balance = prefs.getInt(KEY_CACHED_WALLET_BALANCE, DEFAULT_SESSION_PRICE),
                price = DEFAULT_SESSION_PRICE,
                isVip = prefs.getBoolean(KEY_CACHED_WALLET_VIP, false),
                transferCode = prefs.getString(KEY_CACHED_TRANSFER_CODE, "") ?: "",
                tx = emptyList(),
                message = ""
            )
        )
    }

    var liveStreaming by remember { mutableStateOf(false) }
    var liveRows by remember { mutableStateOf<List<LivePidRow>>(emptyList()) }
    var liveStatus by remember { mutableStateOf("Подключите адаптер и нажмите «Поток (Live)».") }

    var dtcStored by remember { mutableStateOf<List<String>>(emptyList()) }
    var dtcPending by remember { mutableStateOf<List<String>>(emptyList()) }
    var dtcStatus by remember { mutableStateOf("Нажмите «Прочитать», чтобы проверить коды ошибок.") }
    var erasedArchive by remember { mutableStateOf(loadStringList(prefs, KEY_ERASED_DTCS)) }
    var includeErased by remember { mutableStateOf(false) }

    var busyScan by remember { mutableStateOf(false) }
    var scanSecondsLeft by remember { mutableIntStateOf(0) }
    var busyAnalyze by remember { mutableStateOf(false) }
    var scanStatus by remember { mutableStateOf("") }
    var analyzeStatus by remember { mutableStateOf("") }
    var errorBanner by remember { mutableStateOf("") }
    var softBanner by remember { mutableStateOf("") }
    val anyBusy = busyScan || busyAnalyze

    val voiceController = rememberContinuousVoice { spoken ->
        val chunk = spoken.trim()
        if (chunk.isNotEmpty()) {
            symptom = if (symptom.isBlank()) chunk else "${symptom.trimEnd()} $chunk"
            prefs.edit().putString(KEY_SYMPTOM, symptom).apply()
        }
    }

    LaunchedEffect(busyScan, scanSecondsLeft) {
        if (busyScan && scanSecondsLeft > 0) {
            delay(1000L)
            if (busyScan && scanSecondsLeft > 0) {
                scanSecondsLeft -= 1
            }
        }
    }

    LaunchedEffect(anyBusy) {
        if (anyBusy && voiceController.isListening) voiceController.stop()
    }

    DisposableEffect(busyScan, liveStreaming) {
        val window = (context as? ComponentActivity)?.window
        if (busyScan || liveStreaming) {
            window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }

    fun finishOnboarding() {
        onboardingStep = 0
        prefs.edit().putBoolean(KEY_ONBOARDING_DONE, true).apply()
    }

    fun persistWalletCache(state: WalletState, spentNow: Boolean = false) {
        val becameSpent = walletHasSpent || spentNow || (!state.isVip && state.balance < DEFAULT_SESSION_PRICE)
        walletHasSpent = becameSpent
        prefs.edit()
            .putInt(KEY_CACHED_WALLET_BALANCE, state.balance)
            .putBoolean(KEY_CACHED_WALLET_VIP, state.isVip)
            .putString(KEY_CACHED_TRANSFER_CODE, state.transferCode)
            .putBoolean(KEY_CACHED_WALLET_HAS_SPENT, becameSpent)
            .apply()
    }

    fun persistActiveSession() {
        prefs.edit()
            .putString(KEY_ACTIVE_SESSION_ID, sessionId)
            .putString(KEY_SESSION_VIN, sessionVin)
            .putString(KEY_ACTIVE_STEPS_JSON, serializeStepsJson(steps))
            .putString(KEY_ACTIVE_HISTORY_JSON, historyJson.toString())
            .putString(KEY_ACTIVE_LAST_SNAP_JSON, lastSnapJson?.toString() ?: "")
            .apply()
    }

    fun persistDraft(draft: JSONObject?) {
        savedDraftJson = draft
        prefs.edit().putString(KEY_SAVED_DRAFT_JSON, draft?.toString() ?: "").apply()
    }

    fun clearActiveJobPrefs() {
        prefs.edit()
            .remove(KEY_ACTIVE_JOB_ID)
            .remove(KEY_ACTIVE_JOB_LABEL)
            .remove(KEY_ACTIVE_JOB_SID)
            .remove(KEY_ACTIVE_JOB_CAR)
            .remove(KEY_ACTIVE_JOB_VIN)
            .remove(KEY_ACTIVE_JOB_PROB)
            .apply()
    }

    fun saveOrUpdateHistoryRecord(sid: String, car: String, vin: String, prob: String, recSteps: List<SessionStep>) {
        if (recSteps.isEmpty()) return
        val newRec = SavedDiagRecord(sid, currentDateText(), car.ifBlank { "Автомобиль не указан" }, vin, prob, recSteps)
        val updated = (listOf(newRec) + historyRecords.filterNot { it.sessionId == sid }).take(MAX_HISTORY_RECORDS)
        historyRecords = updated
        prefs.edit().putString(KEY_DIAG_HISTORY_JSON, DiagHistoryStore.serialize(updated)).apply()
    }

    fun refreshBluetoothState() {
        btEnabled = Elm327Engine.isBluetoothEnabled(context)
        val list = loadPairedDevices(context, showAll = showAllBtDevices)
        pairedDevices = list
        val lastAddr = prefs.getString(KEY_LAST_BT_ADDR, null)
        if (selectedDevice == null && !lastAddr.isNullOrBlank()) {
            selectedDevice = loadPairedDevices(context, showAll = true).firstOrNull { it.address == lastAddr }
        } else if (selectedDevice != null && list.none { it.address == selectedDevice?.address }) {
            selectedDevice = loadPairedDevices(context, showAll = true).firstOrNull { it.address == selectedDevice?.address }
        }
    }

    fun stopLiveStream() {
        liveStreaming = false
        activeLiveJob?.cancel()
        activeLiveJob = null
        activeEngine?.cancel()
        activeEngine = null
    }

    fun cancelActiveWork() {
        activeEngine?.cancel()
        activeWorkJob?.cancel()
        activeWorkJob = null
        stopLiveStream()
        busyScan = false
        scanSecondsLeft = 0
        scanStatus = "Операция прервана."
    }

    fun reportObdIncidentBg(stage: String, err: Throwable, log: String) {
        if (isCancellationError(err)) return
        val carLabel = buildCarLabel(carInfo, carYear, carEngine)
        val adapterName = safeDeviceName(context, selectedDevice)
        val msg = err.message ?: err.javaClass.simpleName
        scope.launch(Dispatchers.IO) {
            runCatching { AiClient.reportAutoIncident(appDeviceId, carLabel, adapterName, stage, msg, log) }
        }
    }

    fun refreshWalletBg() {
        scope.launch(Dispatchers.IO) {
            runCatching { AiClient.fetchWallet(appDeviceId) }.onSuccess { fresh ->
                withContext(Dispatchers.Main) {
                    walletState = fresh
                    persistWalletCache(fresh)
                }
            }
        }
    }

    fun handleAnalysisSuccess(res: DiagResult, label: String, sid: String, car: String, vin: String, prob: String) {
        val updatedSteps = steps + SessionStep(steps.size + 1, label, res)
        steps = updatedSteps
        historyJson = appendHistoryEntry(historyJson, "assistant", res.summary)
        step1Expanded = false
        persistDraft(null)
        pendingCaptureNote = ""
        persistActiveSession()
        clearActiveJobPrefs()
        saveOrUpdateHistoryRecord(sid, car, vin, prob, updatedSteps)

        val newBal = res.balanceAfter
        if (newBal != null || res.isVip != walletState.isVip) {
            val prevBal = walletState.balance
            val merged = walletState.copy(balance = newBal ?: walletState.balance, isVip = res.isVip)
            walletState = merged
            persistWalletCache(merged, spentNow = !merged.isVip && newBal != null && newBal < prevBal)
        }
        refreshWalletBg()
        scrollToStepTrigger += 1
    }

    fun resumePendingJobIfAny() {
        val jobId = prefs.getString(KEY_ACTIVE_JOB_ID, null)?.trim().orEmpty()
        if (jobId.isEmpty() || busyAnalyze) return
        val label = prefs.getString(KEY_ACTIVE_JOB_LABEL, "Ответ диагноста") ?: "Ответ диагноста"
        val sid = prefs.getString(KEY_ACTIVE_JOB_SID, sessionId) ?: sessionId
        val car = prefs.getString(KEY_ACTIVE_JOB_CAR, buildCarLabel(carInfo, carYear, carEngine)) ?: ""
        val vin = prefs.getString(KEY_ACTIVE_JOB_VIN, sessionVin) ?: ""
        val prob = prefs.getString(KEY_ACTIVE_JOB_PROB, symptom) ?: ""
        busyAnalyze = true
        analyzeStatus = "Восстанавливаю ранее отправленный разбор…"
        errorBanner = ""
        scope.launch {
            try {
                val res = withContext(Dispatchers.IO) { AiClient.resumeJob(jobId) }
                handleAnalysisSuccess(res, label, sid, car, vin, prob)
                analyzeStatus = ""
            } catch (e: InsufficientFundsException) {
                clearActiveJobPrefs()
                walletState = walletState.copy(balance = e.currentBalance).also { persistWalletCache(it) }
                errorBanner = "Недостаточно средств на балансе. Пополните кошелёк для продолжения."
                subScreen = SubScreen.WALLET
            } catch (e: Throwable) {
                clearActiveJobPrefs()
                errorBanner = "Не удалось восстановить ответ: ${e.message ?: "нет связи с сервером"}. Черновик сохранён."
            } finally {
                busyAnalyze = false
            }
        }
    }

    fun sendDraftToAi(snapshot: JSONObject, stepLabel: String, userMessageText: String? = null) {
        if (busyAnalyze || busyScan) return
        keyboard?.hide()
        focusManager.clearFocus()
        errorBanner = ""
        softBanner = ""
        val carLabel = buildCarLabel(carInfo, carYear, carEngine)
        val combinedSymptom = buildCombinedSymptom(symptom, selectedTags)
        val noteOverride = userMessageText?.trim()?.takeIf { it.isNotEmpty() }
            ?: pendingCaptureNote.trim().takeIf { it.isNotEmpty() }
        val effectiveSymptom = noteOverride ?: combinedSymptom
        val vinNow = extractVinFromSnapshot(snapshot).ifBlank { sessionVin }
        if (vinNow.isNotBlank()) sessionVin = vinNow
        if (noteOverride != null) {
            historyJson = appendHistoryEntry(historyJson, "user", noteOverride)
        } else if (historyJson.length() == 0 && combinedSymptom.isNotBlank()) {
            historyJson = appendHistoryEntry(historyJson, "user", combinedSymptom)
        }
        lastSnapJson = snapshot
        persistActiveSession()

        val jobId = UUID.randomUUID().toString()
        prefs.edit()
            .putString(KEY_ACTIVE_JOB_ID, jobId)
            .putString(KEY_ACTIVE_JOB_LABEL, stepLabel)
            .putString(KEY_ACTIVE_JOB_SID, sessionId)
            .putString(KEY_ACTIVE_JOB_CAR, carLabel)
            .putString(KEY_ACTIVE_JOB_VIN, vinNow)
            .putString(KEY_ACTIVE_JOB_PROB, combinedSymptom)
            .apply()
        busyAnalyze = true
        analyzeStatus = "Сопоставляю параметры и историю проверок…"
        scope.launch {
            try {
                val res = withContext(Dispatchers.IO) {
                    AiClient.analyze(appDeviceId, sessionId, effectiveSymptom, snapshot, historyJson, jobId)
                }
                handleAnalysisSuccess(res, stepLabel, sessionId, carLabel, vinNow, combinedSymptom)
                analyzeStatus = ""
            } catch (e: InsufficientFundsException) {
                clearActiveJobPrefs()
                walletState = walletState.copy(balance = e.currentBalance).also { persistWalletCache(it) }
                errorBanner = "Недостаточно средств на балансе. Пополните кошелёк для продолжения."
                subScreen = SubScreen.WALLET
            } catch (e: Throwable) {
                var recovered = false
                if (!isCancellationError(e)) {
                    analyzeStatus = "Связь прервалась, проверяю готовность ответа…"
                    runCatching { withContext(Dispatchers.IO) { AiClient.resumeJob(jobId) } }
                        .onSuccess { res ->
                            handleAnalysisSuccess(res, stepLabel, sessionId, carLabel, vinNow, combinedSymptom)
                            analyzeStatus = ""
                            recovered = true
                        }
                }
                if (!recovered) {
                    clearActiveJobPrefs()
                    errorBanner = "Ошибка связи: ${e.message ?: "проверьте мобильный интернет, Wi-Fi или сетевые настройки подключения"}. Черновик сохранён."
                }
            } finally {
                busyAnalyze = false
            }
        }
    }

    fun sendFollowUpReply(questions: List<String>, replyText: String) {
        val clean = replyText.trim()
        if (clean.isEmpty() || anyBusy) return
        val fullNote = if (questions.isNotEmpty()) {
            "Вопросы: ${questions.joinToString("; ")}\nОтвет владельца: $clean"
        } else {
            clean
        }
        val snap = savedDraftJson ?: lastSnapJson ?: JSONObject().put("car", buildCarLabel(carInfo, carYear, carEngine))
        sendDraftToAi(snap, "Уточнение владельца", fullNote)
    }

    fun handleFuelSelection(newFuel: String) {
        val normalized = normalizeSavedFuel(newFuel)
        fuelType = normalized
        fuelLocked = normalized != "Авто"
        prefs.edit().putString(KEY_FUEL_TYPE, normalized).apply()
    }

    val effectiveFuelForEngine = when {
        fuelLocked && fuelType != "Авто" -> normalizeFuelForEngine(fuelType)
        fuelAutoDetected != null -> normalizeFuelForEngine(fuelAutoDetected!!)
        else -> ""
    }

    fun ensureBtReady(): BluetoothDevice? {
        if (!hasBtConnectPermission(context)) {
            errorBanner = "Разрешите доступ к Bluetooth в настройках приложения."
            return null
        }
        btEnabled = Elm327Engine.isBluetoothEnabled(context)
        if (!btEnabled) {
            errorBanner = "Bluetooth на телефоне выключен. Включите Bluetooth и повторите попытку."
            return null
        }
        return selectedDevice ?: run { showDevicePicker = true; null }
    }

    fun startPrimaryScan(durationSec: Int = 20) {
        if (anyBusy) return
        errorBanner = ""
        softBanner = ""
        val validation = validateCarAndFuel(carInfo, carYear, fuelType)
        if (validation.blockingError != null) { errorBanner = validation.blockingError; return }
        if (validation.softWarning != null) softBanner = validation.softWarning
        val dev = ensureBtReady() ?: return
        stopLiveStream()
        keyboard?.hide()
        focusManager.clearFocus()

        val carLabel = buildCarLabel(carInfo, carYear, carEngine)
        val engineFuel = effectiveFuelForEngine
        busyScan = true
        scanSecondsLeft = if (noStartMode) 10 else durationSec
        scanStatus = if (noStartMode) "Проверяю прокрутку стартером…" else "Записываю датчики…"
        activeWorkJob = scope.launch {
            val engine = Elm327Engine(dev)
            activeEngine = engine
            try {
                val snap: JSONObject
                val completeness: Int
                if (noStartMode) {
                    snap = withContext(Dispatchers.IO) { engine.scanCranking(10, engineFuel) }
                    completeness = if (metricsCount(snap) > 0) 100 else 50
                } else {
                    val scanRes = withContext(Dispatchers.IO) {
                        engine.scanSnapshot(
                            carLabel = carLabel,
                            durationSec = durationSec,
                            focusLoad = "Под нагрузкой" in selectedTags,
                            fuelType = engineFuel,
                            priorityKeys = emptyList()
                        ) { extraSec ->
                            scope.launch(Dispatchers.Main) {
                                scanSecondsLeft += extraSec
                                scanStatus = "Медленный адаптер, добавлено +$extraSec сек…"
                            }
                        }
                    }
                    snap = scanRes.snapshot
                    completeness = scanRes.completenessPct
                }
                lastRawLog = engine.lastLog
                val ecuFuel = snap.optString("ecu_detected_fuel", "")
                if (ecuFuel.isNotBlank() && !fuelLocked) fuelAutoDetected = ecuFuel
                val maxRpm = extractMaxRpmFromSnapshot(snap)
                if (!noStartMode && maxRpm != null && maxRpm > 500.0) {
                    engineRunningDetected = true
                }
                if (!noStartMode && maxRpm != null && maxRpm < 50.0) {
                    engineRunningDetected = false
                    if (engineFuel == "Гибрид") {
                        softBanner = "Для проверки ДВС на гибриде нажмите педаль газа на стоянке, чтобы запустился бензиновый мотор."
                    } else {
                        errorBanner = "Двигатель не заведён (0 об/мин). Заведите мотор для записи на холостом ходу или выберите «Нет» в вопросе «Авто заводится?»."
                        return@launch
                    }
                }
                appendDtcsToSnapshot(snap, dtcStored, dtcPending, erasedArchive, includeErased)
                extractVinFromSnapshot(snap).takeIf { it.isNotBlank() }?.let { sessionVin = it }
                val prevChunks = savedDraftJson?.optInt("composite_chunks", 0) ?: 0
                val merged = if (prevChunks in 1 until MAX_COMPOSITE_CHUNKS) {
                    mergeCompositeSnapshots(savedDraftJson, snap, pendingCaptureNote.ifBlank { "Дозапись части ${prevChunks + 1}" })
                } else {
                    snap.apply { put("composite_chunks", 1) }
                }
                persistDraft(merged)
                persistActiveSession()
                triggerDoubleVibration(context)
                scanStatus = "Запись завершена (полнота: $completeness%). Проверьте черновик."
                scrollToDraftTrigger += 1
            } catch (_: CancellationException) {
                scanStatus = "Запись прервана пользователем."
            } catch (e: Throwable) {
                lastRawLog = engine.lastLog
                errorBanner = friendlyObdError(e)
                if (btEnabled) reportObdIncidentBg("primary_scan", e, engine.lastLog)
            } finally {
                activeEngine = null
                activeWorkJob = null
                busyScan = false
                scanSecondsLeft = 0
            }
        }
    }

    fun startNextStepScan(ns: NextStepSpec, questions: List<String>, note: String) {
        if (anyBusy) return
        val dev = ensureBtReady() ?: return
        stopLiveStream()
        keyboard?.hide()
        focusManager.clearFocus()
        errorBanner = ""
        softBanner = ""
        if (note.isNotBlank()) {
            val formatted = if (questions.isNotEmpty()) {
                "Вопросы: ${questions.joinToString("; ")}\nКомментарий владельца: $note"
            } else {
                note
            }
            pendingCaptureNote = formatted
        }
        val dur = ns.durationSec.coerceIn(5, 60)
        val pids = ns.pids
        val mode = inferStepMode(ns)
        val carLabel = buildCarLabel(carInfo, carYear, carEngine)
        val engineFuel = effectiveFuelForEngine
        val stepNote = note.ifBlank { "Доп. замер ($dur сек)" }
        busyScan = true
        scanSecondsLeft = dur
        scanStatus = "Идёт доп. замер…"
        activeWorkJob = scope.launch {
            val engine = Elm327Engine(dev)
            activeEngine = engine
            try {
                val snap: JSONObject = withContext(Dispatchers.IO) {
                    when (mode) {
                        "crank" -> engine.scanCranking(dur, engineFuel)
                        "ignition" -> engine.scanIgnitionOnly(carLabel, engineFuel)
                        else -> if (pids.isNotEmpty()) {
                            engine.scanSelectedPids(carLabel, pids, dur, engineFuel, pids) { extraSec ->
                                scope.launch(Dispatchers.Main) {
                                    scanSecondsLeft += extraSec
                                    scanStatus = "Медленный обмен, добавлено +$extraSec сек…"
                                }
                            }.snapshot
                        } else {
                            engine.scanSnapshot(carLabel, dur, mode == "load", engineFuel, emptyList()) { extraSec ->
                                scope.launch(Dispatchers.Main) {
                                    scanSecondsLeft += extraSec
                                    scanStatus = "Медленный обмен, добавлено +$extraSec сек…"
                                }
                            }.snapshot
                        }
                    }
                }
                lastRawLog = engine.lastLog
                extractMaxRpmFromSnapshot(snap)?.let { rpm ->
                    if (rpm > 500.0) {
                        engineRunningDetected = true
                        noStartMode = false
                    }
                }
                appendDtcsToSnapshot(snap, dtcStored, dtcPending, erasedArchive, includeErased)
                extractVinFromSnapshot(snap).takeIf { it.isNotBlank() }?.let { sessionVin = it }
                persistDraft(mergeCompositeSnapshots(savedDraftJson, snap, stepNote))
                persistActiveSession()
                triggerDoubleVibration(context)
                scanStatus = "Дополнительный замер записан. Можно отправить на разбор."
                scrollToDraftTrigger += 1
            } catch (_: CancellationException) {
                scanStatus = "Замер прерван пользователем."
            } catch (e: Throwable) {
                lastRawLog = engine.lastLog
                errorBanner = friendlyObdError(e)
                if (btEnabled) reportObdIncidentBg("next_step_scan", e, engine.lastLog)
            } finally {
                activeEngine = null
                activeWorkJob = null
                busyScan = false
                scanSecondsLeft = 0
            }
        }
    }

    fun recordDemoSnapshot(durationSec: Int = 20, note: String = "") {
        if (anyBusy) return
        errorBanner = ""
        if (note.isNotBlank()) pendingCaptureNote = note
        val demo = buildDemoSnapshot(buildCarLabel(carInfo, carYear, carEngine).ifBlank { "Демо-автомобиль 2.0" }, durationSec)
        val merged = mergeCompositeSnapshots(savedDraftJson, demo, note.ifBlank { "Демонстрационный замер" })
        persistDraft(merged)
        scanStatus = "Сформирован демонстрационный черновик."
        scrollToDraftTrigger += 1
    }
    fun toggleLiveStream() {
        if (liveStreaming) {
            stopLiveStream()
            liveStatus = "Поток остановлен."
            return
        }
        val dev = ensureBtReady() ?: run { liveStatus = errorBanner.ifBlank { "Выберите адаптер." }; return }
        if (busyScan) return
        liveStreaming = true
        liveStatus = "Подключаюсь к датчикам…"
        activeLiveJob = scope.launch {
            val engine = Elm327Engine(dev)
            activeEngine = engine
            try {
                withContext(Dispatchers.IO) {
                    engine.streamLiveTable(effectiveFuelForEngine) { table: LiveTableResult ->
                        scope.launch(Dispatchers.Main) {
                            liveRows = table.rows
                            val rpmVal = table.rows.firstOrNull { it.pid == "rpm" }?.value?.replace(",", ".")?.toDoubleOrNull()
                            if (rpmVal != null && rpmVal > 500.0) {
                                engineRunningDetected = true
                                noStartMode = false
                            }
                            if (!table.detectedFuel.isNullOrBlank() && !fuelLocked) {
                                fuelAutoDetected = table.detectedFuel
                            }
                            liveStatus = "Обновление в реальном времени (${table.rows.size} парам.)"
                        }
                    }
                }
            } catch (_: CancellationException) {
                liveStatus = "Поток остановлен."
            } catch (e: Throwable) {
                lastRawLog = engine.lastLog
                liveStatus = friendlyObdError(e)
                if (btEnabled) reportObdIncidentBg("live_stream", e, engine.lastLog)
            } finally {
                activeEngine = null
                activeLiveJob = null
                liveStreaming = false
            }
        }
    }

    fun readDtcsAction() {
        if (anyBusy) return
        val dev = ensureBtReady() ?: run { dtcStatus = errorBanner.ifBlank { "Выберите адаптер." }; return }
        stopLiveStream()
        busyScan = true
        scanSecondsLeft = 0
        dtcStatus = "Читаю коды ошибок из ЭБУ…"
        activeWorkJob = scope.launch {
            val engine = Elm327Engine(dev)
            activeEngine = engine
            try {
                val (st, pd) = withContext(Dispatchers.IO) { engine.readDtcLists() }
                lastRawLog = engine.lastLog
                dtcStored = st
                dtcPending = pd
                dtcStatus = if (st.isEmpty() && pd.isEmpty()) {
                    "Активных и ожидающих ошибок не обнаружено."
                } else {
                    "Найдено: активных — ${st.size}, ожидающих — ${pd.size}."
                }
            } catch (_: CancellationException) {
                dtcStatus = "Чтение отменено."
            } catch (e: Throwable) {
                lastRawLog = engine.lastLog
                dtcStatus = friendlyObdError(e)
                if (btEnabled) reportObdIncidentBg("read_dtc", e, engine.lastLog)
            } finally {
                activeEngine = null
                activeWorkJob = null
                busyScan = false
            }
        }
    }

    fun clearDtcsConfirmed() {
        if (anyBusy) return
        val dev = ensureBtReady() ?: return
        stopLiveStream()
        busyScan = true
        scanSecondsLeft = 0
        dtcStatus = "Сбрасываю коды ошибок…"
        activeWorkJob = scope.launch {
            val engine = Elm327Engine(dev)
            activeEngine = engine
            try {
                val arch = (dtcStored + dtcPending + erasedArchive).distinct()
                withContext(Dispatchers.IO) { engine.clearDtcs() }
                lastRawLog = engine.lastLog
                erasedArchive = arch
                saveStringList(prefs, KEY_ERASED_DTCS, arch)
                dtcStored = emptyList()
                dtcPending = emptyList()
                dtcStatus = "Коды сброшены. Прежние коды сохранены в локальный архив."
            } catch (_: CancellationException) {
                dtcStatus = "Сброс отменён."
            } catch (e: Throwable) {
                lastRawLog = engine.lastLog
                dtcStatus = friendlyObdError(e)
                if (btEnabled) reportObdIncidentBg("clear_dtc", e, engine.lastLog)
            } finally {
                activeEngine = null
                activeWorkJob = null
                busyScan = false
            }
        }
    }

    fun resetSessionConfirmed() {
        cancelActiveWork()
        sessionId = UUID.randomUUID().toString()
        sessionVin = ""
        steps = emptyList()
        historyJson = JSONArray()
        lastSnapJson = null
        persistDraft(null)
        pendingCaptureNote = ""
        carInfo = ""
        carEngine = ""
        carYear = ""
        fuelType = "Авто"
        fuelLocked = false
        fuelAutoDetected = null
        fuelExpanded = false
        symptom = ""
        selectedTags = emptySet()
        tagsExpanded = false
        noStartMode = false
        engineRunningDetected = false
        dtcStored = emptyList()
        dtcPending = emptyList()
        includeErased = false
        step1Expanded = true
        errorBanner = ""
        softBanner = ""
        scanStatus = ""
        analyzeStatus = ""
        clearActiveJobPrefs()
        prefs.edit()
            .remove(KEY_CAR_INFO)
            .remove(KEY_CAR_ENGINE)
            .remove(KEY_CAR_YEAR)
            .remove(KEY_FUEL_TYPE)
            .remove(KEY_SYMPTOM)
            .remove(KEY_SAVED_DRAFT_JSON)
            .remove(KEY_ACTIVE_STEPS_JSON)
            .remove(KEY_ACTIVE_HISTORY_JSON)
            .remove(KEY_ACTIVE_LAST_SNAP_JSON)
            .remove(KEY_SESSION_VIN)
            .putString(KEY_ACTIVE_SESSION_ID, sessionId)
            .apply()
        Toast.makeText(context, "Начата новая сессия.", Toast.LENGTH_SHORT).show()
    }

    val btPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        refreshBluetoothState()
        if (btEnabled) showDevicePicker = true
    }

    fun openAdapterPicker() {
        if (!hasBtConnectPermission(context)) {
            btPermLauncher.launch(requiredBtPermissions())
            return
        }
        refreshBluetoothState()
        if (!btEnabled) {
            openBluetoothSettings(context)
            return
        }
        showDevicePicker = true
    }

    LaunchedEffect(Unit) {
        prefs.getString(KEY_PENDING_CRASH_JSON, null)?.takeIf { it.isNotBlank() }?.let { raw ->
            scope.launch(Dispatchers.IO) {
                runCatching {
                    val o = JSONObject(raw)
                    AiClient.reportAutoIncident(
                        appDeviceId,
                        buildCarLabel(carInfo, carYear, carEngine),
                        safeDeviceName(context, selectedDevice),
                        o.optString("stage", "app_crash"),
                        o.optString("error", "Crash"),
                        o.optString("log", "")
                    )
                    prefs.edit().remove(KEY_PENDING_CRASH_JSON).apply()
                }
            }
        }
        scope.launch(Dispatchers.IO) { runCatching { AiClient.pingServer() } }
        refreshWalletBg()
        resumePendingJobIfAny()
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> refreshBluetoothState()
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> {
                    if (liveStreaming) stopLiveStream()
                    if (voiceController.isListening) voiceController.stop()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(currentTab, subScreen) {
        if ((currentTab != MainTab.LIVE || subScreen != SubScreen.NONE) && liveStreaming) {
            stopLiveStream()
        }
    }
    LaunchedEffect(scrollToDraftTrigger) {
        if (scrollToDraftTrigger > 0) {
            delay(140L)
            val target = (diagScrollState.value + (draftCardY - diagViewportRootY) - 12f).toInt().coerceAtLeast(0)
            diagScrollState.animateScrollTo(target)
        }
    }
    LaunchedEffect(scrollToStepTrigger) {
        if (scrollToStepTrigger > 0) {
            delay(340L)
            val target = (diagScrollState.value + (latestStepY - diagViewportRootY) - 12f).toInt().coerceAtLeast(0)
            diagScrollState.animateScrollTo(target)
        }
    }

    BackHandler(enabled = onboardingStep in 1..3 || subScreen != SubScreen.NONE || currentTab != MainTab.DIAG) {
        when {
            onboardingStep in 1..3 -> finishOnboarding()
            subScreen != SubScreen.NONE -> subScreen = SubScreen.NONE
            else -> currentTab = MainTab.DIAG
        }
    }

    val balanceBadgeText = when {
        walletState.isVip -> "VIP"
        !walletHasSpent && walletState.balance == DEFAULT_SESSION_PRICE -> "1 разбор"
        else -> "${walletState.balance} ₽"
    }
    val connectedLabel = remember(selectedDevice, btEnabled) {
        when {
            !btEnabled -> "Bluetooth выключен"
            selectedDevice == null -> "Подключи адаптер ›"
            else -> safeDeviceName(context, selectedDevice)
        }
    }
    val isTourActive = onboardingStep in 1..3 && subScreen == SubScreen.NONE
    val tourTargetTab = when (onboardingStep) {
        1 -> MainTab.DTC
        2 -> MainTab.LIVE
        3 -> MainTab.DIAG
        else -> null
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            modifier = Modifier.fillMaxSize().background(RemDocColors.Background),
            containerColor = RemDocColors.Background,
            topBar = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(RemDocColors.DeepBlue)
                        .statusBarsPadding()
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                ) {
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "RemDoc",
                                color = Color.White,
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "Диагностика двигателя",
                                color = Color(0xFFD6E4FF),
                                fontSize = 11.sp,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Surface(
                            color = Color(0xFF234680),
                            shape = RoundedCornerShape(999.dp),
                            border = BorderStroke(1.dp, Color(0xFF4769A6)),
                            modifier = Modifier
                                .heightIn(min = 44.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .clickable {
                                    subScreen = if (subScreen == SubScreen.WALLET) SubScreen.NONE else SubScreen.WALLET
                                    refreshWalletBg()
                                }
                        ) {
                            Box(modifier = Modifier.padding(horizontal = 11.dp), contentAlignment = Alignment.Center) {
                                Text(
                                    text = balanceBadgeText,
                                    color = Color.White,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        Surface(
                            color = if (subScreen == SubScreen.HISTORY) RemDocColors.Primary else Color(0xFF1A3666),
                            shape = RoundedCornerShape(999.dp),
                            border = BorderStroke(1.dp, Color(0xFF4769A6)),
                            modifier = Modifier
                                .heightIn(min = 44.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .clickable {
                                    openedHistorySessionId = null
                                    subScreen = if (subScreen == SubScreen.HISTORY) SubScreen.NONE else SubScreen.HISTORY
                                }
                        ) {
                            Box(modifier = Modifier.padding(horizontal = 11.dp), contentAlignment = Alignment.Center) {
                                Text(
                                    text = "История",
                                    color = Color.White,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 44.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { openAdapterPicker() }
                                .padding(end = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(
                                        when {
                                            !btEnabled -> RemDocColors.Danger
                                            selectedDevice != null -> RemDocColors.OkDot
                                            else -> RemDocColors.Warn
                                        }
                                    )
                            )
                            Spacer(modifier = Modifier.width(7.dp))
                            Text(
                                text = connectedLabel,
                                color = Color.White,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (savedDraftJson != null || steps.isNotEmpty() || carInfo.isNotBlank() || carEngine.isNotBlank() || symptom.isNotBlank()) {
                            TextButton(
                                onClick = { showResetConfirm = true },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                modifier = Modifier.heightIn(min = 44.dp)
                            ) {
                                Text("Новая", color = Color(0xFFD6E4FF), fontSize = 13.sp, maxLines = 1, softWrap = false)
                            }
                        }
                    }
                }
            },
            bottomBar = {
                NavigationBar(
                    containerColor = RemDocColors.Card,
                    tonalElevation = 0.dp,
                    modifier = Modifier
                        .onGloballyPositioned { coords ->
                            navBarHeightDp = with(density) { coords.size.height.toDp() }
                        }
                        .navigationBarsPadding()
                ) {
                    MainTab.entries.forEach { tab ->
                        val selected = if (isTourActive) {
                            tourTargetTab == tab
                        } else {
                            subScreen == SubScreen.NONE && currentTab == tab
                        }
                        NavigationBarItem(
                            selected = selected,
                            alwaysShowLabel = true,
                            onClick = {
                                if (isTourActive) finishOnboarding()
                                subScreen = SubScreen.NONE
                                currentTab = tab
                            },
                            icon = {
                                Icon(
                                    painter = painterResource(tab.iconRes),
                                    contentDescription = tab.title,
                                    modifier = Modifier.size(22.dp)
                                )
                            },
                            label = { Text(tab.title, fontSize = 11.sp, maxLines = 1, softWrap = false) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = RemDocColors.Primary,
                                selectedTextColor = RemDocColors.Primary,
                                indicatorColor = RemDocColors.SoftBlue,
                                unselectedIconColor = RemDocColors.Muted,
                                unselectedTextColor = RemDocColors.Muted
                            )
                        )
                    }
                }
            }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .imePadding()
                    .onGloballyPositioned { coords ->
                        if (subScreen == SubScreen.NONE && currentTab == MainTab.DIAG) {
                            diagViewportRootY = coords.positionInRoot().y
                        }
                    }
            ) {
                when (subScreen) {
                    SubScreen.WALLET -> Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 14.dp, vertical = 12.dp)
                    ) {
                        WalletScreen(
                            deviceId = appDeviceId,
                            wallet = walletState,
                            savedSessionIds = historyRecords.map { it.sessionId }.toSet(),
                            onOpenSavedSession = { sid ->
                                openedHistorySessionId = sid
                                subScreen = SubScreen.HISTORY
                            },
                            onWalletUpdated = { updated ->
                                walletState = updated
                                persistWalletCache(updated)
                            },
                            onBack = { subScreen = SubScreen.NONE }
                        )
                    }

                    SubScreen.HISTORY -> Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 14.dp, vertical = 12.dp)
                    ) {
                        HistoryTab(
                            records = historyRecords,
                            openedSessionId = openedHistorySessionId,
                            onSelectSession = { sid -> openedHistorySessionId = sid },
                            onDeleteSession = { sid ->
                                val updated = historyRecords.filterNot { it.sessionId == sid }
                                historyRecords = updated
                                if (openedHistorySessionId == sid) openedHistorySessionId = null
                                prefs.edit().putString(KEY_DIAG_HISTORY_JSON, DiagHistoryStore.serialize(updated)).apply()
                                Toast.makeText(context, "Разбор удалён с устройства.", Toast.LENGTH_SHORT).show()
                            }
                        )
                    }

                    SubScreen.NONE -> when (currentTab) {
                        MainTab.DIAG -> Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(diagScrollState)
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Surface(
                                color = RemDocColors.TintBlue,
                                shape = CardRadius,
                                border = BorderStroke(1.dp, Color(0xFFBFDBFE)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                                    Box(
                                        modifier = Modifier
                                            .width(4.dp)
                                            .fillMaxHeight()
                                            .background(RemDocColors.Primary)
                                    )
                                    Column(
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(7.dp)
                                        ) {
                                            Icon(
                                                painter = painterResource(R.drawable.ic_nav_diag),
                                                contentDescription = null,
                                                tint = RemDocColors.Primary,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Text(
                                                text = "Возможности приложения:",
                                                color = RemDocColors.DeepBlue,
                                                fontSize = 14.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                        Text(
                                            text = buildAnnotatedString {
                                                append("Приложение проанализирует автомобиль ")
                                                withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = RemDocColors.DeepBlue)) {
                                                    append("в разных режимах")
                                                }
                                                append(" и подробно опишет ")
                                                withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = RemDocColors.DeepBlue)) {
                                                    append("возможные неисправности")
                                                }
                                                append(".")
                                            },
                                            color = RemDocColors.Ink,
                                            fontSize = 13.5.sp,
                                            lineHeight = 19.sp
                                        )
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .heightIn(min = 44.dp)
                                                .clip(RoundedCornerShape(8.dp))
                                                .clickable { showWelcome = true }
                                                .padding(vertical = 6.dp),
                                            contentAlignment = Alignment.CenterStart
                                        ) {
                                            Text(
                                                text = buildAnnotatedString {
                                                    append("(Для глубокого анализа следуйте ")
                                                    withStyle(
                                                        SpanStyle(
                                                            color = RemDocColors.Primary,
                                                            fontWeight = FontWeight.Bold,
                                                            textDecoration = TextDecoration.Underline
                                                        )
                                                    ) {
                                                        append("ИНСТРУКЦИИ")
                                                    }
                                                    append(")")
                                                },
                                                color = RemDocColors.Muted,
                                                fontSize = 12.5.sp,
                                                lineHeight = 17.sp
                                            )
                                        }
                                    }
                                }
                            }

                            if (errorBanner.isNotBlank()) {
                                Surface(
                                    color = RemDocColors.DangerBg,
                                    shape = FieldRadius,
                                    border = BorderStroke(1.dp, RemDocColors.Danger.copy(alpha = 0.35f))
                                ) {
                                    Text(
                                        errorBanner,
                                        color = RemDocColors.Danger,
                                        fontSize = 13.sp,
                                        modifier = Modifier.fillMaxWidth().padding(12.dp)
                                    )
                                }
                            }
                            if (softBanner.isNotBlank()) {
                                Surface(
                                    color = RemDocColors.TintBlue,
                                    shape = FieldRadius,
                                    border = BorderStroke(1.dp, RemDocColors.SoftBlue)
                                ) {
                                    Text(
                                        softBanner,
                                        color = RemDocColors.DeepBlue,
                                        fontSize = 13.sp,
                                        modifier = Modifier.fillMaxWidth().padding(12.dp)
                                    )
                                }
                            }
                            Card(
                                colors = remDocCardColors(),
                                shape = CardRadius,
                                border = BorderStroke(1.dp, RemDocColors.Border)
                            ) {
                                Column(modifier = Modifier.padding(14.dp)) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 44.dp)
                                            .clickable { step1Expanded = !step1Expanded },
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "ШАГ 1 • Данные авто и запись",
                                            color = RemDocColors.Ink,
                                            fontSize = 13.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f).padding(end = 8.dp)
                                        )
                                        Text(
                                            text = if (step1Expanded) "⌄" else "›",
                                            color = RemDocColors.Primary,
                                            fontSize = 22.sp,
                                            fontWeight = FontWeight.Medium
                                        )
                                    }

                                    AnimatedVisibility(visible = step1Expanded) {
                                        Column(
                                            verticalArrangement = Arrangement.spacedBy(10.dp),
                                            modifier = Modifier.padding(top = 6.dp)
                                        ) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                verticalAlignment = Alignment.Top
                                            ) {
                                                OutlinedTextField(
                                                    value = carInfo,
                                                    onValueChange = { v ->
                                                        carInfo = v
                                                        prefs.edit().putString(KEY_CAR_INFO, v).apply()
                                                        if (!fuelLocked) fuelAutoDetected = detectFuelFromCarText("$v $carEngine")
                                                    },
                                                    label = { Text("Авто") },
                                                    placeholder = { Text("Марка и модель") },
                                                    singleLine = true,
                                                    colors = remDocFieldColors(),
                                                    shape = FieldRadius,
                                                    modifier = Modifier.weight(1f)
                                                )
                                                OutlinedTextField(
                                                    value = carYear,
                                                    onValueChange = { v ->
                                                        val d = v.filter { it.isDigit() }.take(4)
                                                        carYear = d
                                                        prefs.edit().putString(KEY_CAR_YEAR, d).apply()
                                                    },
                                                    label = { Text("Год") },
                                                    placeholder = { Text("2016") },
                                                    singleLine = true,
                                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                                    colors = remDocFieldColors(),
                                                    shape = FieldRadius,
                                                    modifier = Modifier.width(88.dp)
                                                )
                                            }
                                            OutlinedTextField(
                                                value = carEngine,
                                                onValueChange = { v ->
                                                    carEngine = v
                                                    prefs.edit().putString(KEY_CAR_ENGINE, v).apply()
                                                    if (!fuelLocked) fuelAutoDetected = detectFuelFromCarText("$carInfo $v")
                                                },
                                                label = { Text("Двигатель") },
                                                placeholder = { Text("Объём или код (напр. 1.6, CFNA)") },
                                                singleLine = true,
                                                colors = remDocFieldColors(),
                                                shape = FieldRadius,
                                                modifier = Modifier.fillMaxWidth()
                                            )

                                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                                Text(
                                                    text = if (!fuelLocked && fuelAutoDetected != null) {
                                                        "Тип топлива (определено: $fuelAutoDetected)"
                                                    } else {
                                                        "Тип топлива"
                                                    },
                                                    color = RemDocColors.Muted,
                                                    fontSize = 12.sp
                                                )
                                                val visibleFuels = if (fuelExpanded) {
                                                    FUEL_OPTIONS
                                                } else {
                                                    listOf("Авто", "Бензин", "Дизель") +
                                                        if (fuelType == "Газ / ГБО" || fuelType == "Гибрид") listOf(fuelType) else emptyList()
                                                }
                                                FlowRow(
                                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                                ) {
                                                    visibleFuels.forEach { option ->
                                                        CompactChip(
                                                            text = option,
                                                            selected = fuelType == option,
                                                            onClick = { handleFuelSelection(option) }
                                                        )
                                                    }
                                                    if (!fuelExpanded) {
                                                        CompactChip(
                                                            text = "Ещё",
                                                            selected = false,
                                                            onClick = { fuelExpanded = true }
                                                        )
                                                    }
                                                }
                                                if (fuelExpanded) {
                                                    Text(
                                                        text = "Скрыть",
                                                        color = RemDocColors.Primary,
                                                        fontSize = 12.sp,
                                                        modifier = Modifier
                                                            .clip(RoundedCornerShape(6.dp))
                                                            .clickable { fuelExpanded = false }
                                                            .padding(horizontal = 4.dp, vertical = 2.dp)
                                                    )
                                                }
                                            }

                                            if (!engineRunningDetected) {
                                                Row(
                                                    modifier = Modifier.fillMaxWidth().heightIn(min = 40.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                                ) {
                                                    Text(
                                                        text = "Авто заводится?",
                                                        color = RemDocColors.Muted,
                                                        fontSize = 13.sp,
                                                        fontWeight = FontWeight.Medium,
                                                        maxLines = 1,
                                                        softWrap = false,
                                                        overflow = TextOverflow.Ellipsis,
                                                        modifier = Modifier.weight(1f)
                                                    )
                                                    CompactChip(
                                                        text = "Да",
                                                        selected = !noStartMode,
                                                        onClick = { noStartMode = false }
                                                    )
                                                    CompactChip(
                                                        text = "Нет",
                                                        selected = noStartMode,
                                                        onClick = { noStartMode = true }
                                                    )
                                                }
                                            }

                                            HorizontalDivider(color = RemDocColors.Border)

                                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Column(modifier = Modifier.weight(1f)) {
                                                        Text(
                                                            "Что с автомобилем?",
                                                            color = RemDocColors.Ink,
                                                            fontSize = 14.5.sp,
                                                            fontWeight = FontWeight.SemiBold
                                                        )
                                                        Text(
                                                            "Опишите проблему своими словами (можно голосовым →)",
                                                            color = RemDocColors.Muted,
                                                            fontSize = 11.5.sp,
                                                            lineHeight = 15.sp
                                                        )
                                                    }
                                                    Spacer(modifier = Modifier.width(8.dp))
                                                    VoiceMicButton(
                                                        controller = voiceController,
                                                        enabled = !anyBusy,
                                                        modifier = Modifier.size(44.dp)
                                                    )
                                                }
                                                if (voiceController.isListening && voiceController.partialText.isNotBlank()) {
                                                    Text("Слышу: ${voiceController.partialText}", color = RemDocColors.Primary, fontSize = 12.sp)
                                                } else if (voiceController.hintText.isNotBlank()) {
                                                    Text(
                                                        voiceController.hintText,
                                                        color = if (voiceController.isError) RemDocColors.Danger else RemDocColors.Muted,
                                                        fontSize = 12.sp
                                                    )
                                                }
                                                OutlinedTextField(
                                                    value = symptom,
                                                    onValueChange = {
                                                        symptom = it
                                                        prefs.edit().putString(KEY_SYMPTOM, it).apply()
                                                    },
                                                    placeholder = { Text("Например: троит на холодную, не тянет в горку, менял свечи") },
                                                    minLines = 3,
                                                    maxLines = 6,
                                                    colors = remDocFieldColors(),
                                                    shape = FieldRadius,
                                                    modifier = Modifier.fillMaxWidth()
                                                )
                                            }

                                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                                Text("Когда проявляется (по желанию)", color = RemDocColors.Muted, fontSize = 12.sp)
                                                val visibleTags = if (tagsExpanded) {
                                                    CONDITION_TAGS
                                                } else {
                                                    val base = listOf("На холодную", "Под нагрузкой")
                                                    (base + selectedTags.filterNot { it in base }).distinct()
                                                }
                                                FlowRow(
                                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                                ) {
                                                    visibleTags.forEach { tag ->
                                                        val picked = tag in selectedTags
                                                        CompactChip(
                                                            text = tag,
                                                            selected = picked,
                                                            onClick = {
                                                                selectedTags = if (picked) selectedTags - tag else selectedTags + tag
                                                            }
                                                        )
                                                    }
                                                    if (!tagsExpanded) {
                                                        CompactChip(
                                                            text = "Ещё",
                                                            selected = false,
                                                            onClick = { tagsExpanded = true }
                                                        )
                                                    }
                                                }
                                                if (tagsExpanded) {
                                                    Text(
                                                        text = "Скрыть",
                                                        color = RemDocColors.Primary,
                                                        fontSize = 12.sp,
                                                        modifier = Modifier
                                                            .clip(RoundedCornerShape(6.dp))
                                                            .clickable { tagsExpanded = false }
                                                            .padding(horizontal = 4.dp, vertical = 2.dp)
                                                    )
                                                }
                                            }

                                            if (dtcStored.isNotEmpty() || dtcPending.isNotEmpty()) {
                                                Surface(
                                                    color = RemDocColors.TintBlue,
                                                    shape = RoundedCornerShape(10.dp),
                                                    border = BorderStroke(1.dp, RemDocColors.SoftBlue)
                                                ) {
                                                    Text(
                                                        text = "Подхвачены коды текущей сессии: ${(dtcStored + dtcPending).distinct().joinToString(", ")}",
                                                        color = RemDocColors.DeepBlue,
                                                        fontSize = 12.sp,
                                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp)
                                                    )
                                                }
                                            }

                                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                Button(
                                                    onClick = { startPrimaryScan(20) },
                                                    enabled = !anyBusy,
                                                    colors = ButtonDefaults.buttonColors(containerColor = RemDocColors.Primary, contentColor = Color.White),
                                                    shape = FieldRadius,
                                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                                                ) {
                                                    Text(
                                                        text = when {
                                                            busyScan && scanSecondsLeft > 0 -> "Запись: $scanSecondsLeft сек"
                                                            busyScan -> "Запись..."
                                                            noStartMode -> "Записать запуск"
                                                            else -> "Записать датчики"
                                                        },
                                                        fontWeight = FontWeight.SemiBold,
                                                        maxLines = 1,
                                                        softWrap = false
                                                    )
                                                }
                                                if (busyScan) {
                                                    OutlinedButton(
                                                        onClick = { cancelActiveWork() },
                                                        shape = FieldRadius,
                                                        border = BorderStroke(1.dp, RemDocColors.Danger),
                                                        modifier = Modifier.heightIn(min = 48.dp)
                                                    ) {
                                                        Text("Прервать", color = RemDocColors.Danger, maxLines = 1, softWrap = false)
                                                    }
                                                } else if (testerMode) {
                                                    OutlinedButton(
                                                        onClick = { recordDemoSnapshot(20) },
                                                        enabled = !anyBusy,
                                                        shape = FieldRadius,
                                                        border = BorderStroke(1.dp, RemDocColors.Border),
                                                        modifier = Modifier.heightIn(min = 48.dp)
                                                    ) {
                                                        Text("Демо", color = RemDocColors.DeepBlue, maxLines = 1, softWrap = false)
                                                    }
                                                }
                                            }

                                            if (scanStatus.isNotBlank()) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                                ) {
                                                    if (busyScan) {
                                                        CircularProgressIndicator(
                                                            modifier = Modifier.size(16.dp),
                                                            strokeWidth = 2.dp,
                                                            color = RemDocColors.Primary
                                                        )
                                                    }
                                                    Text(
                                                        text = if (busyScan && scanSecondsLeft > 0) {
                                                            "$scanStatus (осталось $scanSecondsLeft сек)"
                                                        } else {
                                                            scanStatus
                                                        },
                                                        color = RemDocColors.Muted,
                                                        fontSize = 12.sp
                                                    )
                                                }
                                            }

                                            Text(
                                                text = "Замер бесплатный. 49 ₽ спишутся только после готового ответа.",
                                                color = RemDocColors.Muted,
                                                fontSize = 12.sp
                                            )
                                        }
                                    }
                                }
                            }

                            val draft = savedDraftJson
                            if (draft != null) {
                                Card(
                                    colors = remDocCardColors(),
                                    shape = CardRadius,
                                    border = BorderStroke(1.dp, RemDocColors.Primary.copy(alpha = 0.5f)),
                                    modifier = Modifier.onGloballyPositioned { draftCardY = it.positionInRoot().y }
                                ) {
                                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text("Черновик замера готов", color = RemDocColors.DeepBlue, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                                        Text(
                                            text = "Замеров в серии: ${draft.optInt("composite_chunks", 1)} из $MAX_COMPOSITE_CHUNKS • Параметров: ${metricsCount(draft)}",
                                            color = RemDocColors.Muted,
                                            fontSize = 12.sp
                                        )
                                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Button(
                                                onClick = {
                                                    sendDraftToAi(
                                                        draft,
                                                        if (steps.isEmpty()) "Первичный разбор" else "Повторный замер"
                                                    )
                                                },
                                                enabled = !anyBusy,
                                                colors = ButtonDefaults.buttonColors(containerColor = RemDocColors.Primary, contentColor = Color.White),
                                                shape = FieldRadius,
                                                modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                                            ) {
                                                Text("Отправить на разбор", fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
                                            }
                                            OutlinedButton(
                                                onClick = { persistDraft(null); pendingCaptureNote = "" },
                                                enabled = !anyBusy,
                                                shape = FieldRadius,
                                                border = BorderStroke(1.dp, RemDocColors.Border),
                                                modifier = Modifier.heightIn(min = 48.dp)
                                            ) {
                                                Text("Удалить", color = RemDocColors.Muted, maxLines = 1, softWrap = false)
                                            }
                                        }
                                    }
                                }
                            }

                            if (busyAnalyze) {
                                AnalysisProgressCard(active = true, fallbackText = analyzeStatus)
                            }

                            if (steps.isNotEmpty()) {
                                ResultCards(
                                    steps = steps,
                                    busy = anyBusy,
                                    hasAdapter = selectedDevice != null && btEnabled,
                                    hasPendingDraft = savedDraftJson != null,
                                    onShareReport = {
                                        val txt = buildShareReportText(
                                            car = buildCarLabel(carInfo, carYear, carEngine),
                                            vin = sessionVin,
                                            date = currentDateText(),
                                            symptom = buildCombinedSymptom(symptom, selectedTags),
                                            steps = steps,
                                            snapshotJson = lastSnapJson?.toString() ?: ""
                                        )
                                        shareDiagReport(context, txt)
                                    },
                                    onLatestStepPositioned = { y -> latestStepY = y },
                                    onRecordNextStep = { ns, questions, note ->
                                        startNextStepScan(ns, questions, note)
                                    },
                                    onRecordDemoNextStep = { ns, questions, note ->
                                        val combined = when {
                                            note.isNotBlank() && questions.isNotEmpty() ->
                                                "Вопросы: ${questions.joinToString("; ")}\nОтвет владельца: $note"
                                            note.isNotBlank() -> note
                                            else -> ""
                                        }
                                        recordDemoSnapshot(ns.durationSec.coerceIn(5, 60), combined)
                                    },
                                    onSendReply = { questions, reply ->
                                        sendFollowUpReply(questions, reply)
                                    }
                                )
                            }
                            Spacer(modifier = Modifier.height(16.dp))
                        }
                        MainTab.LIVE -> Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(horizontal = 14.dp, vertical = 12.dp)
                        ) {
                            LiveParamsTab(
                                device = selectedDevice,
                                busy = anyBusy,
                                streaming = liveStreaming,
                                rows = liveRows,
                                status = liveStatus,
                                testerMode = testerMode,
                                fuelType = if (fuelType == "Авто") fuelAutoDetected.orEmpty() else fuelType,
                                fuelAutoDetected = !fuelLocked && fuelAutoDetected != null,
                                fuelLocked = fuelLocked,
                                onFuelTypeChange = { picked ->
                                    handleFuelSelection(if (picked.isBlank()) "Авто" else picked)
                                },
                                onToggleStream = { toggleLiveStream() },
                                onShowDemo = {
                                    liveRows = listOf(
                                        LivePidRow("rpm", "Обороты двигателя", "760", "об/мин"),
                                        LivePidRow("coolant", "Температура ОЖ", "88", "°C"),
                                        LivePidRow("ctrl_mod_v", "Напряжение модуля ЭБУ", "14.1", "В"),
                                        LivePidRow("load", "Расчётная нагрузка", "19", "%"),
                                        LivePidRow("map", "Давление во впуске MAP", "0.34", "бар")
                                    )
                                    liveStatus = "Показаны демонстрационные данные."
                                },
                                onGoToDiag = { currentTab = MainTab.DIAG }
                            )
                        }

                        MainTab.DTC -> Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(horizontal = 14.dp, vertical = 12.dp)
                        ) {
                            DtcTab(
                                device = selectedDevice,
                                busy = anyBusy,
                                testerMode = testerMode,
                                stored = dtcStored,
                                pending = dtcPending,
                                status = dtcStatus,
                                erasedArchive = erasedArchive,
                                includeErased = includeErased,
                                onToggleIncludeErased = { includeErased = it },
                                onReadDtcs = { readDtcsAction() },
                                onClearDtcs = { clearDtcsConfirmed() },
                                onShowDemo = {
                                    dtcStored = listOf("P0171")
                                    dtcPending = listOf("P0300")
                                    dtcStatus = "Показаны демонстрационные коды ошибок."
                                },
                                onGoToDiag = { currentTab = MainTab.DIAG }
                            )
                        }

                        MainTab.MORE -> Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(horizontal = 14.dp, vertical = 12.dp)
                        ) {
                            MoreTab(
                                deviceId = appDeviceId,
                                lastRawLog = lastRawLog,
                                walletBalance = walletState.balance,
                                isVip = walletState.isVip,
                                historyCount = historyRecords.size,
                                testerMode = testerMode,
                                onToggleTesterMode = {
                                    val next = !testerMode
                                    testerMode = next
                                    prefs.edit().putBoolean(KEY_TESTER_MODE, next).apply()
                                },
                                onOpenWallet = { subScreen = SubScreen.WALLET; refreshWalletBg() },
                                onOpenHistory = { openedHistorySessionId = null; subScreen = SubScreen.HISTORY }
                            )
                        }
                    }
                }
            }
        }

        if (isTourActive && tourTargetTab != null) {
            TourTooltipOverlay(
                step = onboardingStep,
                targetTab = tourTargetTab,
                bottomOffset = navBarHeightDp,
                onNext = {
                    if (onboardingStep >= 3) finishOnboarding()
                    else onboardingStep += 1
                },
                onSkip = { finishOnboarding() }
            )
        }
    }

    if (showWelcome) {
        WelcomeDialog(
            dontShowAgain = hideWelcome,
            onDontShowChange = { c ->
                hideWelcome = c
                prefs.edit().putBoolean(KEY_HIDE_WELCOME, c).apply()
            },
            onStart = { showWelcome = false },
            onDismiss = { showWelcome = false }
        )
    }

    if (showConnectHelp) ConnectHelpDialog(onDismiss = { showConnectHelp = false })

    if (showDevicePicker) {
        AlertDialog(
            onDismissRequest = { showDevicePicker = false },
            containerColor = RemDocColors.Card,
            title = { Text("Выбор OBD-II адаптера", color = RemDocColors.Ink, fontWeight = FontWeight.SemiBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (pairedDevices.isEmpty()) {
                        Text(
                            text = "Подходящие адаптеры не найдены. Выполните сопряжение с ELM327 в настройках Bluetooth телефона.",
                            color = RemDocColors.Muted,
                            fontSize = 13.sp
                        )
                    } else {
                        pairedDevices.forEach { device ->
                            val picked = device.address == selectedDevice?.address
                            Surface(
                                color = if (picked) RemDocColors.TintBlue else RemDocColors.InputFill,
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, if (picked) RemDocColors.Primary else RemDocColors.Border),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable {
                                        selectedDevice = device
                                        prefs.edit().putString(KEY_LAST_BT_ADDR, device.address).apply()
                                        showDevicePicker = false
                                        errorBanner = ""
                                        scope.launch(Dispatchers.IO) {
                                            val pingOk = runCatching { Elm327Engine(device).pingAdapter() }.getOrDefault(false)
                                            withContext(Dispatchers.Main) {
                                                if (!pingOk) {
                                                    Toast.makeText(
                                                        context,
                                                        "Адаптер выбран, но пока не отвечает. Проверьте, вставлен ли он в разъём.",
                                                        Toast.LENGTH_SHORT
                                                    ).show()
                                                }
                                            }
                                        }
                                    }
                            ) {
                                Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                                    Text(safeDeviceName(context, device), color = RemDocColors.Ink, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                                    Text(device.address, color = RemDocColors.Muted, fontSize = 11.sp)
                                }
                            }
                        }
                    }
                    HorizontalDivider(color = RemDocColors.Border)
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        TextButton(onClick = {
                            showAllBtDevices = !showAllBtDevices
                            pairedDevices = loadPairedDevices(context, showAll = showAllBtDevices)
                        }) {
                            Text(if (showAllBtDevices) "Только OBD" else "Показать все", color = RemDocColors.Primary)
                        }
                        TextButton(onClick = { showDevicePicker = false; showConnectHelp = true }) {
                            Text("Помощь", color = RemDocColors.DeepBlue)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { openBluetoothSettings(context) }) {
                    Text("Настройки BT", color = RemDocColors.Primary)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDevicePicker = false }) {
                    Text("Закрыть", color = RemDocColors.Muted)
                }
            }
        )
    }

    if (showResetConfirm) {
        AlertDialog(
            onDismissRequest = { showResetConfirm = false },
            containerColor = RemDocColors.Card,
            title = { Text("Начать новую диагностику?", color = RemDocColors.Ink) },
            text = {
                Text(
                    "Текущий черновик, выбранный тип топлива и поля формы будут очищены. Завершённые разборы останутся в разделе «История».",
                    color = RemDocColors.Muted,
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = { showResetConfirm = false; resetSessionConfirmed() },
                    colors = ButtonDefaults.buttonColors(containerColor = RemDocColors.Danger)
                ) {
                    Text("Начать заново", color = Color.White)
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetConfirm = false }) {
                    Text("Отмена", color = RemDocColors.Muted)
                }
            }
        )
    }
}

@Composable
private fun CompactChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        color = if (selected) RemDocColors.SoftBlue else RemDocColors.Card,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, if (selected) RemDocColors.Primary else RemDocColors.Border),
        modifier = Modifier
            .heightIn(min = 38.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = text,
                color = if (selected) RemDocColors.DeepBlue else RemDocColors.Ink,
                fontSize = 12.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
private fun TourTooltipOverlay(
    step: Int,
    targetTab: MainTab,
    bottomOffset: androidx.compose.ui.unit.Dp,
    onNext: () -> Unit,
    onSkip: () -> Unit
) {
    val title = when (step) {
        1 -> "Ошибки"
        2 -> "Датчики"
        else -> "Разбор"
    }
    val body = when (step) {
        1 -> "Здесь можно бесплатно прочитать и сбросить коды ошибок."
        2 -> "Здесь можно бесплатно смотреть показания датчиков в реальном времени."
        else -> "А здесь — глубокая диагностика двигателя по шагам."
    }
    val interactionSource = remember { MutableInteractionSource() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(bottom = bottomOffset)
            .background(Color.Black.copy(alpha = 0.55f))
            .clickable(interactionSource = interactionSource, indication = null) { },
        contentAlignment = Alignment.BottomCenter
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(bottom = 2.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Surface(
                color = Color.White,
                shape = CardRadius,
                shadowElevation = 10.dp,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp)
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = title,
                            color = RemDocColors.DeepBlue,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "$step / 3",
                            color = RemDocColors.Muted,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                    Text(
                        text = body,
                        color = RemDocColors.Ink,
                        fontSize = 13.5.sp,
                        lineHeight = 19.sp
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(
                            onClick = onSkip,
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp)
                        ) {
                            Text("Пропустить", color = RemDocColors.Muted, fontSize = 12.5.sp)
                        }
                        Button(
                            onClick = onNext,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = RemDocColors.Primary,
                                contentColor = Color.White
                            ),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = if (step >= 3) "Понятно" else "Далее",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
            Row(modifier = Modifier.fillMaxWidth()) {
                MainTab.entries.forEach { tab ->
                    Box(
                        modifier = Modifier.weight(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        if (tab == targetTab) {
                            Canvas(modifier = Modifier.size(width = 18.dp, height = 10.dp)) {
                                val path = Path().apply {
                                    moveTo(0f, 0f)
                                    lineTo(size.width, 0f)
                                    lineTo(size.width / 2f, size.height)
                                    close()
                                }
                                drawPath(path = path, color = Color.White)
                            }
                        }
                    }
                }
            }
        }
    }
}
