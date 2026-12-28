package ru.obdai.scanner

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Color as AndroidColor
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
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
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

private const val PREFS_NAME = "remdoc_prefs"
private const val KEY_HIDE_WELCOME = "hide_welcome"
private const val KEY_LAST_BT_ADDR = "last_bt_addr"
private const val KEY_CAR_INFO = "car_info"
private const val KEY_CAR_YEAR = "car_year"
private const val KEY_FUEL_TYPE = "fuel_type"
private const val KEY_SYMPTOM = "symptom"
private const val KEY_ERASED_DTCS = "erased_dtcs"
private const val KEY_SAVED_DRAFT_JSON = "saved_draft_json"
private const val KEY_ACTIVE_SESSION_ID = "active_session_id"
private const val KEY_DIAG_HISTORY_JSON = "diag_history_json"
private const val KEY_TESTER_MODE = "tester_mode"
private const val KEY_SESSION_VIN = "session_vin"
private const val KEY_ACTIVE_JOB_ID = "active_job_id"
private const val KEY_ACTIVE_JOB_LABEL = "active_job_label"
private const val KEY_ACTIVE_JOB_SID = "active_job_sid"
private const val KEY_ACTIVE_JOB_CAR = "active_job_car"
private const val KEY_ACTIVE_JOB_VIN = "active_job_vin"
private const val KEY_ACTIVE_JOB_PROB = "active_job_prob"
private const val KEY_CACHED_WALLET_BALANCE = "cached_wallet_balance"
private const val KEY_CACHED_WALLET_VIP = "cached_wallet_vip"
private const val KEY_CACHED_TRANSFER_CODE = "cached_transfer_code"
private const val KEY_CACHED_WALLET_HAS_SPENT = "cached_wallet_has_spent"
private const val KEY_ACTIVE_STEPS_JSON = "active_steps_json"
private const val KEY_ACTIVE_HISTORY_JSON = "active_history_json"
private const val KEY_ACTIVE_LAST_SNAP_JSON = "active_last_snap_json"
private const val KEY_PENDING_CRASH_JSON = "pending_crash_json"

private const val MAX_HISTORY_RECORDS = 30
private const val MAX_COMPOSITE_CHUNKS = 3
private const val DEFAULT_SESSION_PRICE = 49

private val FUEL_OPTIONS = listOf("Авто", "Бензин", "Дизель", "Газ / ГБО", "Гибрид")
private val CONDITION_TAGS = listOf(
    "На холодную", "На горячую", "Под нагрузкой",
    "После заправки", "После ремонта/ТО", "После мойки / дождя", "После мороза / простоя"
)

private enum class MainTab(val title: String, val iconRes: Int) {
    DIAG("Разбор", R.drawable.ic_nav_diag),
    LIVE("Датчики", R.drawable.ic_nav_params),
    DTC("Ошибки", R.drawable.ic_nav_dtc),
    MORE("Ещё", R.drawable.ic_nav_more)
}

private enum class SubScreen { NONE, WALLET, HISTORY }

private data class CarValidation(val blockingError: String? = null, val softWarning: String? = null)

private fun currentDateText(): String =
    SimpleDateFormat("dd.MM.yyyy HH:mm", Locale("ru", "RU")).format(Date())

private fun requiredBtPermissions(): Array<String> =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN)
    } else {
        arrayOf(Manifest.permission.BLUETOOTH, Manifest.permission.BLUETOOTH_ADMIN)
    }

private fun hasBtConnectPermission(context: Context): Boolean =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) ==
            PackageManager.PERMISSION_GRANTED
    } else {
        true
    }

@SuppressLint("MissingPermission")
private fun safeDeviceName(context: Context, device: BluetoothDevice?): String {
    if (device == null) return ""
    return try {
        if (hasBtConnectPermission(context)) {
            device.name?.trim().takeUnless { it.isNullOrEmpty() } ?: device.address
        } else {
            device.address
        }
    } catch (_: Throwable) {
        runCatching { device.address }.getOrDefault("OBD-адаптер")
    }
}

@SuppressLint("MissingPermission")
private fun isLikelyObdDevice(context: Context, device: BluetoothDevice): Boolean {
    val name = safeDeviceName(context, device).lowercase(Locale.ROOT)
    val obdKeys = listOf(
        "obd", "elm", "vlink", "v-link", "vgate", "konnwei", "icar",
        "viecar", "veepeak", "carista", "scan", "ecu", "auto", "diag",
        "bafx", "nexlink", "hhobd", "stnx"
    )
    if (obdKeys.any { name.contains(it) }) return true
    return try {
        val major = device.bluetoothClass?.majorDeviceClass ?: return true
        major !in setOf(
            BluetoothClass.Device.Major.AUDIO_VIDEO,
            BluetoothClass.Device.Major.WEARABLE,
            BluetoothClass.Device.Major.PERIPHERAL,
            BluetoothClass.Device.Major.IMAGING,
            BluetoothClass.Device.Major.HEALTH,
            BluetoothClass.Device.Major.TOY
        )
    } catch (_: Throwable) {
        true
    }
}

@SuppressLint("MissingPermission")
private fun loadPairedDevices(context: Context, showAll: Boolean): List<BluetoothDevice> {
    if (!hasBtConnectPermission(context)) return emptyList()
    return try {
        val adapter: BluetoothAdapter =
            (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
                ?: return emptyList()
        val bonded = adapter.bondedDevices?.toList().orEmpty()
        val filtered = if (showAll) bonded else bonded.filter { isLikelyObdDevice(context, it) }
        val base = if (filtered.isEmpty() && !showAll) bonded else filtered
        base.sortedWith(
            compareByDescending<BluetoothDevice> { d ->
                val n = safeDeviceName(context, d).lowercase(Locale.ROOT)
                n.contains("obd") || n.contains("elm") || n.contains("vgate") ||
                    n.contains("vlink") || n.contains("konnwei") || n.contains("icar")
            }.thenBy { safeDeviceName(context, it).lowercase(Locale.ROOT) }
        )
    } catch (_: Throwable) {
        emptyList()
    }
}

private fun openBluetoothSettings(context: Context) {
    runCatching {
        context.startActivity(
            Intent(Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }.onFailure {
        Toast.makeText(context, "Откройте настройки Bluetooth на телефоне вручную.", Toast.LENGTH_SHORT).show()
    }
}

private fun triggerDoubleVibration(context: Context) {
    runCatching {
        val pattern = longArrayOf(0L, 180L, 120L, 260L)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val v = (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
            if (v?.hasVibrator() == true) v.vibrate(VibrationEffect.createWaveform(pattern, -1))
        } else {
            @Suppress("DEPRECATION")
            val v = context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator ?: return
            if (!v.hasVibrator()) return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                v.vibrate(VibrationEffect.createWaveform(pattern, -1))
            } else {
                @Suppress("DEPRECATION")
                v.vibrate(pattern, -1)
            }
        }
    }
}

private fun normalizeSavedFuel(raw: String?): String = when (raw?.trim()) {
    "ГБО", "Газ / ГБО" -> "Газ / ГБО"
    "Бензин", "Дизель", "Гибрид", "Авто" -> raw.trim()
    else -> "Авто"
}

private fun detectFuelFromCarText(carText: String): String? {
    val t = carText.lowercase(Locale.ROOT)
    if (t.isBlank()) return null
    val diesel = listOf(
        "дизел", "diesel", "tdi", "dci", "cdi", "crdi", "hdi", "jtd", "tdci",
        "d4d", "d-4d", "yd25", "zd30", "1kd", "2kd", "4d56", "4m40", "4m41",
        "om642", "om646", "m57", "n47", "b47"
    )
    val gas = listOf("газ", "гбо", "lpg", "cng", "пропан", "метан")
    val hybrid = listOf("гибрид", "hybrid", "prius", "приус", "e-power")
    val petrol = listOf(
        "бенз", "petrol", "tsi", "tfsi", "fsi", "gdi", "mpi", "vtec",
        "vvti", "vvt-i", "1zz", "2az", "2gr", "k20", "k24", "qr25", "vq35"
    )
    return when {
        diesel.any { t.contains(it) } -> "Дизель"
        gas.any { t.contains(it) } -> "Газ / ГБО"
        hybrid.any { t.contains(it) } -> "Гибрид"
        petrol.any { t.contains(it) } -> "Бензин"
        else -> null
    }
}

private fun normalizeFuelForEngine(fuelUi: String): String = when (fuelUi) {
    "Бензин", "Дизель", "Газ / ГБО", "Гибрид" -> fuelUi
    "ГБО" -> "Газ / ГБО"
    else -> ""
}

private fun buildCarLabel(carInfo: String, carYear: String): String {
    val c = carInfo.trim()
    val y = carYear.filter { it.isDigit() }.take(4)
    return when {
        c.isEmpty() -> y
        y.isEmpty() || c.contains(y) -> c
        else -> "$c $y"
    }
}

private fun validateCarAndFuel(carInfo: String, carYear: String, selectedFuel: String): CarValidation {
    val cleanCar = carInfo.trim()
    val cleanYear = carYear.filter { it.isDigit() }.take(4)
    if (cleanCar.isEmpty()) {
        return CarValidation(blockingError = "Укажите марку, модель и двигатель (например, Kia Rio 1.6).")
    }
    val withoutYears = Regex("""\b(199\d|20[0-2]\d|2030)\b""").replace(cleanCar, " ")
    val onlyDigits = Regex("""^[\d\s.,\-_/]+$""").matches(withoutYears.trim())
    val hasModelDigits = Regex("""\b\d{3,4}\b""").containsMatchIn(withoutYears)
    if (withoutYears.isBlank() || (onlyDigits && !hasModelDigits)) {
        return CarValidation(blockingError = "Укажите марку и модель автомобиля, а не только цифры или год выпуска.")
    }
    val textFuel = detectFuelFromCarText(withoutYears)
    if (textFuel != null && selectedFuel != "Авто" && selectedFuel != textFuel) {
        return CarValidation(
            softWarning = "В описании указано «$textFuel», а выбран тип «$selectedFuel». Проверьте переключатель топлива."
        )
    }
    val yearInt = cleanYear.toIntOrNull()
    val hint = when {
        cleanYear.isEmpty() -> "Рекомендуем указать год выпуска (4 цифры) — так точнее определяется поколение ЭБУ."
        yearInt == null || yearInt !in 1995..2026 -> "Проверьте год выпуска ($cleanYear) — обычно это диапазон 1995–2026."
        else -> null
    }
    return CarValidation(softWarning = hint)
}

private fun buildCombinedSymptom(baseSymptom: String, tags: Set<String>): String {
    val b = baseSymptom.trim()
    if (tags.isEmpty()) return b
    val line = "Условия проявления: ${tags.joinToString(", ")}"
    return if (b.isEmpty()) line else "$b\n$line"
}

private fun isCancellationError(err: Throwable): Boolean {
    if (err is CancellationException) return true
    val m = (err.message ?: "").lowercase(Locale.ROOT)
    return m.contains("отмен") || m.contains("прерван") || m.contains("cancel")
}

private fun extractVinFromSnapshot(snap: JSONObject?): String =
    snap?.optString("vin", "")?.trim().orEmpty()

private fun metricsCount(snap: JSONObject?): Int =
    snap?.optJSONArray("metrics")?.length() ?: 0

private fun appendDtcsToSnapshot(
    snap: JSONObject,
    sessionStored: List<String>,
    sessionPending: List<String>,
    erasedArchive: List<String>,
    includeErased: Boolean
) {
    fun mergeArr(key: String, extra: List<String>) {
        val out = mutableListOf<String>()
        snap.optJSONArray(key)?.let { arr ->
            for (i in 0 until arr.length()) {
                arr.optString(i).trim().takeIf { it.isNotEmpty() && it !in out }?.let(out::add)
            }
        }
        extra.forEach { code ->
            code.trim().takeIf { it.isNotEmpty() && it !in out }?.let(out::add)
        }
        snap.put(key, JSONArray(out))
    }
    mergeArr("stored_dtc", sessionStored)
    mergeArr("pending_dtc", sessionPending)
    if (includeErased && erasedArchive.isNotEmpty()) {
        snap.put("erased_before_scan", JSONArray(erasedArchive.distinct()))
    }
}

private fun extractMaxRpmFromSnapshot(snap: JSONObject): Double? {
    val metrics = snap.optJSONArray("metrics")
    if (metrics != null) {
        for (i in 0 until metrics.length()) {
            val item = metrics.optJSONObject(i) ?: continue
            if (item.optString("pid") == "rpm") {
                val maxV = item.optDouble("max", Double.NaN)
                if (!maxV.isNaN()) return maxV
                val avgV = item.optDouble("avg", Double.NaN)
                if (!avgV.isNaN()) return avgV
            }
        }
    }
    if (snap.has("max_crank_rpm")) {
        return snap.optDouble("max_crank_rpm", Double.NaN).takeIf { !it.isNaN() }
    }
    return null
}

private fun mergeCompositeSnapshots(existing: JSONObject?, incoming: JSONObject, note: String): JSONObject {
    if (existing == null) {
        return JSONObject(incoming.toString()).apply {
            put("composite_chunks", 1)
            if (note.isNotBlank()) put("capture_note", note.trim())
        }
    }
    val merged = JSONObject(existing.toString())
    val nextChunks = (merged.optInt("composite_chunks", 1).coerceAtLeast(1) + 1).coerceAtMost(MAX_COMPOSITE_CHUNKS)
    merged.put("composite_chunks", nextChunks)
    val prevNote = merged.optString("capture_note", "").trim()
    val fullNote = listOf(prevNote, note.trim()).filter { it.isNotEmpty() }.joinToString("; ")
    if (fullNote.isNotEmpty()) merged.put("capture_note", fullNote)
    if (incoming.has("battery")) merged.put("battery", incoming.opt("battery"))
    if (incoming.optString("vin", "").isNotBlank()) merged.put("vin", incoming.optString("vin"))
    if (incoming.optString("ecu_detected_fuel", "").isNotBlank()) {
        merged.put("ecu_detected_fuel", incoming.optString("ecu_detected_fuel"))
    }
    val win = merged.optInt("window_sec", 0) + incoming.optInt("window_sec", 0)
    if (win > 0) merged.put("window_sec", win)

    fun mergeCodeArrays(key: String) {
        val list = mutableListOf<String>()
        merged.optJSONArray(key)?.let { arr ->
            for (i in 0 until arr.length()) arr.optString(i).trim().takeIf { it.isNotEmpty() && it !in list }?.let(list::add)
        }
        incoming.optJSONArray(key)?.let { arr ->
            for (i in 0 until arr.length()) arr.optString(i).trim().takeIf { it.isNotEmpty() && it !in list }?.let(list::add)
        }
        if (list.isNotEmpty() || merged.has(key) || incoming.has(key)) {
            merged.put(key, JSONArray(list))
        }
    }
    mergeCodeArrays("stored_dtc")
    mergeCodeArrays("pending_dtc")
    mergeCodeArrays("erased_before_scan")

    val oldArr = merged.optJSONArray("metrics") ?: JSONArray()
    val newArr = incoming.optJSONArray("metrics") ?: JSONArray()
    val byPid = LinkedHashMap<String, JSONObject>()
    for (i in 0 until oldArr.length()) {
        val o = oldArr.optJSONObject(i) ?: continue
        val pid = o.optString("pid").trim()
        if (pid.isNotEmpty()) byPid[pid] = JSONObject(o.toString())
    }
    for (i in 0 until newArr.length()) {
        val nObj = newArr.optJSONObject(i) ?: continue
        val pid = nObj.optString("pid").trim()
        if (pid.isEmpty()) continue
        val oObj = byPid[pid]
        if (oObj == null) {
            byPid[pid] = JSONObject(nObj.toString())
        } else {
            val n1 = oObj.optInt("n", 1).coerceAtLeast(1)
            val n2 = nObj.optInt("n", 1).coerceAtLeast(1)
            val minV = minOf(oObj.optDouble("min", Double.NaN), nObj.optDouble("min", Double.NaN))
            val maxV = maxOf(oObj.optDouble("max", Double.NaN), nObj.optDouble("max", Double.NaN))
            val a1 = oObj.optDouble("avg", Double.NaN)
            val a2 = nObj.optDouble("avg", Double.NaN)
            val c = JSONObject(oObj.toString())
            if (!minV.isNaN()) c.put("min", kotlin.math.round(minV * 100.0) / 100.0)
            if (!maxV.isNaN()) c.put("max", kotlin.math.round(maxV * 100.0) / 100.0)
            if (!minV.isNaN() && !maxV.isNaN()) c.put("span", kotlin.math.round((maxV - minV) * 100.0) / 100.0)
            if (!a1.isNaN() && !a2.isNaN()) c.put("avg", kotlin.math.round(((a1 * n1 + a2 * n2) / (n1 + n2)) * 100.0) / 100.0)
            c.put("n", n1 + n2)
            if (nObj.has("unit")) c.put("unit", nObj.optString("unit"))
            byPid[pid] = c
        }
    }
    merged.put("metrics", JSONArray(byPid.values.toList()))
    return merged
}

private fun saveStringList(prefs: SharedPreferences, key: String, items: List<String>) {
    prefs.edit().putString(key, JSONArray(items.distinct()).toString()).apply()
}

private fun loadStringList(prefs: SharedPreferences, key: String): List<String> =
    runCatching {
        val arr = JSONArray(prefs.getString(key, null) ?: return emptyList())
        buildList {
            for (i in 0 until arr.length()) {
                arr.optString(i).trim().takeIf { it.isNotEmpty() }?.let(::add)
            }
        }
    }.getOrDefault(emptyList())

private fun loadJsonObjectOrNull(raw: String?): JSONObject? =
    if (raw.isNullOrBlank()) null else runCatching { JSONObject(raw) }.getOrNull()

private fun loadJsonArrayOrEmpty(raw: String?): JSONArray =
    if (raw.isNullOrBlank()) JSONArray() else runCatching { JSONArray(raw) }.getOrDefault(JSONArray())

private fun serializeStepsJson(steps: List<SessionStep>): String {
    val arr = JSONArray()
    steps.forEach { step ->
        val res = step.result
        val causesArr = JSONArray()
        res.causes.forEach { c ->
            causesArr.put(JSONObject().put("title", c.title).put("text", c.text))
        }
        val nsObj = JSONObject()
            .put("needed", res.nextStep.needed)
            .put("button_text", res.nextStep.buttonText)
            .put("instruction", res.nextStep.instruction)
            .put("duration_sec", res.nextStep.durationSec)
            .put("pids", JSONArray(res.nextStep.pids))
        val obj = JSONObject()
            .put("number", step.number)
            .put("label", step.label)
            .put("summary", res.summary)
            .put("causes", causesArr)
            .put("next_step", nsObj)
            .put("follow_up_questions", JSONArray(res.followUpQuestions))
            .put("manual_checks", JSONArray(res.manualChecks))
            .put("is_vip", res.isVip)
        res.balanceAfter?.let { obj.put("balance_after", it) }
        arr.put(obj)
    }
    return arr.toString()
}

private fun deserializeStepsJson(raw: String?): List<SessionStep> {
    if (raw.isNullOrBlank()) return emptyList()
    return runCatching {
        val arr = JSONArray(raw)
        buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val causesArr = o.optJSONArray("causes") ?: JSONArray()
                val causes = buildList {
                    for (j in 0 until causesArr.length()) {
                        val c = causesArr.optJSONObject(j) ?: continue
                        val title = c.optString("title").trim()
                        if (title.isNotEmpty()) add(CauseItem(title, c.optString("text").trim()))
                    }
                }
                val nsObj = o.optJSONObject("next_step") ?: JSONObject()
                val pidsArr = nsObj.optJSONArray("pids") ?: JSONArray()
                val pids = buildList {
                    for (j in 0 until pidsArr.length()) {
                        pidsArr.optString(j).trim().takeIf { it.isNotEmpty() }?.let(::add)
                    }
                }
                val nextStep = NextStepSpec(
                    needed = nsObj.optBoolean("needed", false),
                    buttonText = nsObj.optString("button_text", "Запись").ifBlank { "Запись" },
                    instruction = nsObj.optString("instruction", "").trim(),
                    durationSec = nsObj.optInt("duration_sec", 15).coerceIn(5, 60),
                    pids = pids
                )
                val qArr = o.optJSONArray("follow_up_questions") ?: JSONArray()
                val questions = buildList {
                    for (j in 0 until qArr.length()) qArr.optString(j).trim().takeIf { it.isNotEmpty() }?.let(::add)
                }
                val mArr = o.optJSONArray("manual_checks") ?: JSONArray()
                val checks = buildList {
                    for (j in 0 until mArr.length()) mArr.optString(j).trim().takeIf { it.isNotEmpty() }?.let(::add)
                }
                add(
                    SessionStep(
                        number = o.optInt("number", i + 1),
                        label = o.optString("label", "Шаг ${i + 1}"),
                        result = DiagResult(
                            summary = o.optString("summary", ""),
                            causes = causes,
                            nextStep = nextStep,
                            followUpQuestions = questions,
                            manualChecks = checks,
                            balanceAfter = if (o.has("balance_after") && !o.isNull("balance_after")) o.optInt("balance_after") else null,
                            isVip = o.optBoolean("is_vip", false)
                        )
                    )
                )
            }
        }
    }.getOrDefault(emptyList())
}

private fun appendHistoryEntry(current: JSONArray, role: String, text: String): JSONArray =
    JSONArray(current.toString()).apply {
        put(JSONObject().put("role", role).put("text", text.trim()))
    }

private fun inferStepMode(ns: NextStepSpec): String {
    val t = (ns.instruction + " " + ns.buttonText).lowercase(Locale.ROOT)
    return when {
        t.contains("стартер") || t.contains("прокрут") -> "crank"
        t.contains("зажиган") && (t.contains("не завод") || t.contains("заглуш")) -> "ignition"
        t.contains("нагруз") || t.contains("разгон") || t.contains("движен") || t.contains("обор") -> "load"
        else -> "idle"
    }
}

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
}@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RemDocApp(
    lifecycleOwner: LifecycleOwner,
    prefs: SharedPreferences,
    appDeviceId: String
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val diagScrollState = rememberScrollState()

    var currentTab by remember { mutableStateOf(MainTab.DIAG) }
    var subScreen by remember { mutableStateOf(SubScreen.NONE) }
    var showWelcome by remember { mutableStateOf(false) }
    var hideWelcome by remember { mutableStateOf(prefs.getBoolean(KEY_HIDE_WELCOME, false)) }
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
    var carYear by remember { mutableStateOf(prefs.getString(KEY_CAR_YEAR, "") ?: "") }
    val savedFuel = remember { normalizeSavedFuel(prefs.getString(KEY_FUEL_TYPE, "Авто")) }
    var fuelType by remember { mutableStateOf(savedFuel) }
    var fuelLocked by remember { mutableStateOf(savedFuel != "Авто") }
    var fuelAutoDetected by remember { mutableStateOf(detectFuelFromCarText(carInfo)) }
    var symptom by remember { mutableStateOf(prefs.getString(KEY_SYMPTOM, "") ?: "") }
    var selectedTags by remember { mutableStateOf(setOf<String>()) }
    var noStartMode by remember { mutableStateOf(false) }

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
        scanStatus = "Операция прервана."
    }

    fun reportObdIncidentBg(stage: String, err: Throwable, log: String) {
        if (isCancellationError(err)) return
        val carLabel = buildCarLabel(carInfo, carYear)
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
        val car = prefs.getString(KEY_ACTIVE_JOB_CAR, buildCarLabel(carInfo, carYear)) ?: ""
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
        val carLabel = buildCarLabel(carInfo, carYear)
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
        val snap = savedDraftJson ?: lastSnapJson ?: JSONObject().put("car", buildCarLabel(carInfo, carYear))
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

        val carLabel = buildCarLabel(carInfo, carYear)
        val engineFuel = effectiveFuelForEngine
        busyScan = true
        scanStatus = if (noStartMode) "Подключаюсь к адаптеру и проверяю прокрутку…" else "Записываю датчики ($durationSec сек)…"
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
                                scanStatus = "Медленный адаптер, добавлено ещё $extraSec сек…"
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
                if (!noStartMode && maxRpm != null && maxRpm < 50.0) {
                    if (engineFuel == "Гибрид") {
                        softBanner = "Для проверки ДВС на гибриде нажмите педаль газа на стоянке, чтобы запустился бензиновый мотор."
                    } else {
                        errorBanner = "Двигатель не заведён (0 об/мин). Заведите мотор для записи параметров на холостом ходу или включите переключатель «Автомобиль не заводится» выше."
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
        val carLabel = buildCarLabel(carInfo, carYear)
        val engineFuel = effectiveFuelForEngine
        val stepNote = note.ifBlank { "Доп. замер ($dur сек)" }
        busyScan = true
        scanStatus = "Подготовка к доп. замеру ($dur сек)…"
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
                                    scanStatus = "Медленный обмен, добавлено ещё $extraSec сек…"
                                }
                            }.snapshot
                        } else {
                            engine.scanSnapshot(carLabel, dur, mode == "load", engineFuel, emptyList()) { extraSec ->
                                scope.launch(Dispatchers.Main) {
                                    scanStatus = "Медленный обмен, добавлено ещё $extraSec сек…"
                                }
                            }.snapshot
                        }
                    }
                }
                lastRawLog = engine.lastLog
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
            }
        }
    }

    fun recordDemoSnapshot(durationSec: Int = 20, note: String = "") {
        if (anyBusy) return
        errorBanner = ""
        if (note.isNotBlank()) pendingCaptureNote = note
        val demo = buildDemoSnapshot(buildCarLabel(carInfo, carYear).ifBlank { "Демо-автомобиль 2.0" }, durationSec)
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
        carYear = ""
        fuelType = "Авто"
        fuelLocked = false
        fuelAutoDetected = null
        symptom = ""
        selectedTags = emptySet()
        noStartMode = false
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
                        buildCarLabel(carInfo, carYear),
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
        if (scrollToDraftTrigger > 0 && draftCardY > 0f) {
            diagScrollState.animateScrollTo(draftCardY.toInt().coerceAtLeast(0))
        }
    }
    LaunchedEffect(scrollToStepTrigger) {
        if (scrollToStepTrigger > 0 && latestStepY > 0f) {
            diagScrollState.animateScrollTo(latestStepY.toInt().coerceAtLeast(0))
        }
    }

    BackHandler(enabled = subScreen != SubScreen.NONE || currentTab != MainTab.DIAG) {
        if (subScreen != SubScreen.NONE) subScreen = SubScreen.NONE else currentTab = MainTab.DIAG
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
                    if (savedDraftJson != null || steps.isNotEmpty() || carInfo.isNotBlank() || symptom.isNotBlank()) {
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
                modifier = Modifier.navigationBarsPadding()
            ) {
                MainTab.entries.forEach { tab ->
                    val selected = subScreen == SubScreen.NONE && currentTab == tab
                    NavigationBarItem(
                        selected = selected,
                        alwaysShowLabel = true,
                        onClick = { subScreen = SubScreen.NONE; currentTab = tab },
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
        Box(modifier = Modifier.fillMaxSize().padding(innerPadding).imePadding()) {
            when (subScreen) {
                SubScreen.WALLET -> WalletScreen(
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
                        Card(
                            colors = remDocCardColors(),
                            shape = CardRadius,
                            border = BorderStroke(1.dp, RemDocColors.Border)
                        ) {
                            Column(modifier = Modifier.padding(14.dp)) {
                                Text(
                                    "Глубокая диагностика двигателя в разных режимах",
                                    color = RemDocColors.Ink,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Text("• Сопоставляет датчики, поведение авто и историю ремонтов", color = RemDocColors.Muted, fontSize = 13.sp)
                                Text("• Назначает доп. замеры под нагрузкой и на нужных оборотах", color = RemDocColors.Muted, fontSize = 13.sp)
                                Text("• Называет вероятные причины и даёт план проверки по шагам", color = RemDocColors.Muted, fontSize = 13.sp)
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = "Как пользоваться программой ›",
                                    color = RemDocColors.Primary,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier
                                        .heightIn(min = 44.dp)
                                        .clickable { showWelcome = true }
                                        .padding(vertical = 10.dp)
                                )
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
                                        "ШАГ 1 • Данные авто и запись",
                                        color = RemDocColors.Ink,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(
                                        if (step1Expanded) "Свернуть" else "Открыть",
                                        color = RemDocColors.Primary,
                                        fontSize = 13.sp,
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
                                                    if (!fuelLocked) fuelAutoDetected = detectFuelFromCarText(v)
                                                },
                                                label = { Text("Авто и двигатель") },
                                                placeholder = { Text("Например: Skoda Octavia 1.4 TSI") },
                                                maxLines = 2,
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
                                                modifier = Modifier.width(92.dp)
                                            )
                                        }

                                        Column {
                                            Text(
                                                text = if (!fuelLocked && fuelAutoDetected != null) {
                                                    "Топливо (определено: $fuelAutoDetected)"
                                                } else {
                                                    "Тип топлива"
                                                },
                                                color = RemDocColors.Muted,
                                                fontSize = 12.sp
                                            )
                                            Spacer(modifier = Modifier.height(4.dp))
                                            FlowRow(
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                verticalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                FUEL_OPTIONS.forEach { option ->
                                                    FilterChip(
                                                        selected = fuelType == option,
                                                        onClick = { handleFuelSelection(option) },
                                                        label = { Text(option, maxLines = 1, softWrap = false, fontSize = 13.sp) },
                                                        colors = remDocChipColors()
                                                    )
                                                }
                                            }
                                        }

                                        Row(
                                            modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text("Автомобиль не заводится", color = RemDocColors.Ink, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                                                Text("Замер прокрутки стартером и напряжения", color = RemDocColors.Muted, fontSize = 12.sp)
                                            }
                                            Switch(
                                                checked = noStartMode,
                                                onCheckedChange = { noStartMode = it },
                                                colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = RemDocColors.Primary)
                                            )
                                        }

                                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text("Поведение автомобиля", color = RemDocColors.Ink, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                                                    Text("В свободной форме, своими словами и без стеснения — как другу в гараже", color = RemDocColors.Muted, fontSize = 11.sp)
                                                }
                                                Spacer(modifier = Modifier.width(8.dp))
                                                VoiceMicButton(controller = voiceController, enabled = !anyBusy, modifier = Modifier.size(44.dp))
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
                                                placeholder = { Text("Что происходит, когда началось и что уже проверяли или меняли") },
                                                minLines = 3,
                                                maxLines = 6,
                                                colors = remDocFieldColors(),
                                                shape = FieldRadius,
                                                modifier = Modifier.fillMaxWidth()
                                            )
                                        }

                                        Column {
                                            Text("Когда проявляется (по желанию)", color = RemDocColors.Muted, fontSize = 12.sp)
                                            Spacer(modifier = Modifier.height(4.dp))
                                            FlowRow(
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                verticalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                CONDITION_TAGS.forEach { tag ->
                                                    val picked = tag in selectedTags
                                                    FilterChip(
                                                        selected = picked,
                                                        onClick = {
                                                            selectedTags = if (picked) selectedTags - tag else selectedTags + tag
                                                        },
                                                        label = { Text(tag, fontSize = 12.sp, maxLines = 1, softWrap = false) },
                                                        colors = remDocChipColors()
                                                    )
                                                }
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
                                                    if (noStartMode) "Записать запуск" else "Записать датчики",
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
                                            } else {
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
                                                Text(scanStatus, color = RemDocColors.Muted, fontSize = 12.sp)
                                            }
                                        }

                                        Text(
                                            text = "Запись датчиков бесплатна. Списание (49 ₽ или 1 бесплатный разбор) произойдёт только после успешного ответа диагноста.",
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
                                modifier = Modifier.onGloballyPositioned { draftCardY = it.positionInParent().y }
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
                                        car = buildCarLabel(carInfo, carYear),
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
