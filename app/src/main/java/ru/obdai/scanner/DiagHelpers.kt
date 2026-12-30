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
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import android.widget.Toast
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal const val PREFS_NAME = "remdoc_prefs"
internal const val KEY_HIDE_WELCOME = "hide_welcome"
internal const val KEY_ONBOARDING_DONE = "onboarding_done"
internal const val KEY_LAST_BT_ADDR = "last_bt_addr"
internal const val KEY_LAST_ADAPTER_JSON = "last_adapter_json"
internal const val KEY_CAR_INFO = "car_info"
internal const val KEY_CAR_ENGINE = "car_engine"
internal const val KEY_CAR_YEAR = "car_year"
internal const val KEY_FUEL_TYPE = "fuel_type"
internal const val KEY_SYMPTOM = "symptom"
internal const val KEY_ERASED_DTCS = "erased_dtcs"
internal const val KEY_SAVED_DRAFT_JSON = "saved_draft_json"
internal const val KEY_ACTIVE_SESSION_ID = "active_session_id"
internal const val KEY_DIAG_HISTORY_JSON = "diag_history_json"
internal const val KEY_TESTER_MODE = "tester_mode"
internal const val KEY_SESSION_VIN = "session_vin"
internal const val KEY_ACTIVE_JOB_ID = "active_job_id"
internal const val KEY_ACTIVE_JOB_LABEL = "active_job_label"
internal const val KEY_ACTIVE_JOB_SID = "active_job_sid"
internal const val KEY_ACTIVE_JOB_CAR = "active_job_car"
internal const val KEY_ACTIVE_JOB_VIN = "active_job_vin"
internal const val KEY_ACTIVE_JOB_PROB = "active_job_prob"
internal const val KEY_CACHED_WALLET_BALANCE = "cached_wallet_balance"
internal const val KEY_CACHED_WALLET_VIP = "cached_wallet_vip"
internal const val KEY_CACHED_TRANSFER_CODE = "cached_transfer_code"
internal const val KEY_CACHED_WALLET_HAS_SPENT = "cached_wallet_has_spent"
internal const val KEY_ACTIVE_STEPS_JSON = "active_steps_json"
internal const val KEY_ACTIVE_HISTORY_JSON = "active_history_json"
internal const val KEY_ACTIVE_LAST_SNAP_JSON = "active_last_snap_json"
internal const val KEY_PENDING_CRASH_JSON = "pending_crash_json"

internal const val MAX_HISTORY_RECORDS = 30
internal const val MAX_COMPOSITE_CHUNKS = 3
internal const val DEFAULT_SESSION_PRICE = 49

internal val FUEL_OPTIONS = listOf("Авто", "Бензин", "Дизель", "Газ / ГБО", "Гибрид")
internal val CONDITION_TAGS = listOf(
    "На холодную", "На горячую", "Под нагрузкой",
    "После заправки", "После ремонта/ТО", "После мойки / дождя", "После мороза / простоя"
)

internal enum class MainTab(val title: String, val iconRes: Int) {
    DIAG("Разбор", R.drawable.ic_nav_diag),
    LIVE("Датчики", R.drawable.ic_nav_params),
    DTC("Ошибки", R.drawable.ic_nav_dtc),
    MORE("Ещё", R.drawable.ic_nav_more)
}

internal enum class SubScreen { NONE, WALLET, HISTORY }

internal data class CarValidation(val blockingError: String? = null, val softWarning: String? = null)

internal fun currentDateText(): String =
    SimpleDateFormat("dd.MM.yyyy HH:mm", Locale("ru", "RU")).format(Date())

internal fun requiredBtPermissions(): Array<String> =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN)
    } else {
        arrayOf(Manifest.permission.BLUETOOTH, Manifest.permission.BLUETOOTH_ADMIN)
    }

internal fun requiredBleScanPermissions(): Array<String> =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN)
    } else {
        arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
    }

internal fun hasBtConnectPermission(context: Context): Boolean =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) ==
            PackageManager.PERMISSION_GRANTED
    } else {
        true
    }

internal fun hasBleScanPermission(context: Context): Boolean =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_SCAN) ==
            PackageManager.PERMISSION_GRANTED &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) ==
            PackageManager.PERMISSION_GRANTED
    } else {
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
    }

internal fun isLikelyObdName(rawName: String): Boolean {
    val name = rawName.lowercase(Locale.ROOT)
    if (name.isBlank()) return false
    val obdKeys = listOf(
        "obd", "elm", "vlink", "v-link", "vlinker", "vgate", "konnwei", "icar",
        "viecar", "veepeak", "carista", "scan", "ecu", "auto", "diag", "ble",
        "bafx", "nexlink", "hhobd", "stnx", "kw90", "obdlink", "unicar"
    )
    return obdKeys.any { name.contains(it) }
}

@SuppressLint("MissingPermission")
internal fun safeDeviceName(context: Context, device: BluetoothDevice?): String {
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
internal fun isLikelyObdDevice(context: Context, device: BluetoothDevice): Boolean {
    if (isLikelyObdName(safeDeviceName(context, device))) return true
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
internal fun loadPairedDevices(context: Context, showAll: Boolean): List<BluetoothDevice> {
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
                isLikelyObdName(safeDeviceName(context, d))
            }.thenBy { safeDeviceName(context, it).lowercase(Locale.ROOT) }
        )
    } catch (_: Throwable) {
        emptyList()
    }
}

internal fun loadPairedClassicAdapters(context: Context, showAll: Boolean): List<ElmAdapterRef> =
    loadPairedDevices(context, showAll).map { dev ->
        ElmAdapterRef(
            type = ElmAdapterType.CLASSIC,
            name = safeDeviceName(context, dev),
            address = dev.address
        )
    }

internal fun loadSavedAdapter(prefs: SharedPreferences, context: Context): ElmAdapterRef? {
    ElmAdapterRef.fromJson(prefs.getString(KEY_LAST_ADAPTER_JSON, null))?.let { return it }
    val legacyAddr = prefs.getString(KEY_LAST_BT_ADDR, null)?.trim().orEmpty()
    if (legacyAddr.isBlank()) return null
    val dev = loadPairedDevices(context, showAll = true).firstOrNull { it.address == legacyAddr }
    return ElmAdapterRef(
        type = ElmAdapterType.CLASSIC,
        name = safeDeviceName(context, dev).ifBlank { legacyAddr },
        address = legacyAddr
    )
}

internal fun saveSelectedAdapter(prefs: SharedPreferences, ref: ElmAdapterRef?) {
    val ed = prefs.edit()
    if (ref == null) {
        ed.remove(KEY_LAST_ADAPTER_JSON)
    } else {
        ed.putString(KEY_LAST_ADAPTER_JSON, ref.toJson().toString())
        if (ref.type == ElmAdapterType.CLASSIC && ref.address.isNotBlank()) {
            ed.putString(KEY_LAST_BT_ADDR, ref.address)
        }
    }
    ed.apply()
}

internal fun openBluetoothSettings(context: Context) {
    runCatching {
        context.startActivity(
            Intent(Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }.onFailure {
        Toast.makeText(context, "Откройте настройки Bluetooth на телефоне вручную.", Toast.LENGTH_SHORT).show()
    }
}

internal fun openWifiSettings(context: Context) {
    runCatching {
        context.startActivity(
            Intent(Settings.ACTION_WIFI_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }.onFailure {
        Toast.makeText(context, "Откройте настройки Wi-Fi на телефоне вручную.", Toast.LENGTH_SHORT).show()
    }
}

internal fun triggerDoubleVibration(context: Context) {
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

internal fun normalizeSavedFuel(raw: String?): String = when (raw?.trim()) {
    "ГБО", "Газ / ГБО" -> "Газ / ГБО"
    "Бензин", "Дизель", "Гибрид", "Авто" -> raw.trim()
    else -> "Авто"
}

internal fun detectFuelFromCarText(carText: String): String? {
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

internal fun normalizeFuelForEngine(fuelUi: String): String = when (fuelUi) {
    "Бензин", "Дизель", "Газ / ГБО", "Гибрид" -> fuelUi
    "ГБО" -> "Газ / ГБО"
    else -> ""
}

internal fun buildCarLabel(carInfo: String, carYear: String, carEngine: String = ""): String {
    val base = listOf(carInfo.trim(), carEngine.trim()).filter { it.isNotEmpty() }.joinToString(" ")
    val y = carYear.filter { it.isDigit() }.take(4)
    return when {
        base.isEmpty() -> y
        y.isEmpty() || base.contains(y) -> base
        else -> "$base $y"
    }
}

internal fun validateCarAndFuel(carInfo: String, carYear: String, selectedFuel: String): CarValidation {
    val cleanCar = carInfo.trim()
    val cleanYear = carYear.filter { it.isDigit() }.take(4)
    if (cleanCar.isEmpty()) {
        return CarValidation(blockingError = "Укажите марку и модель автомобиля (например, Kia Rio).")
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

internal fun buildCombinedSymptom(baseSymptom: String, tags: Set<String>): String {
    val b = baseSymptom.trim()
    if (tags.isEmpty()) return b
    val line = "Условия проявления: ${tags.joinToString(", ")}"
    return if (b.isEmpty()) line else "$b\n$line"
}

internal fun isCancellationError(err: Throwable): Boolean {
    if (err is CancellationException) return true
    val m = (err.message ?: "").lowercase(Locale.ROOT)
    return m.contains("отмен") || m.contains("прерван") || m.contains("cancel")
}

internal fun extractVinFromSnapshot(snap: JSONObject?): String =
    snap?.optString("vin", "")?.trim().orEmpty()

internal fun metricsCount(snap: JSONObject?): Int =
    snap?.optJSONArray("metrics")?.length() ?: 0

internal fun appendDtcsToSnapshot(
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

internal fun extractMaxRpmFromSnapshot(snap: JSONObject): Double? {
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

internal fun mergeCompositeSnapshots(existing: JSONObject?, incoming: JSONObject, note: String): JSONObject {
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

internal fun saveStringList(prefs: SharedPreferences, key: String, items: List<String>) {
    prefs.edit().putString(key, JSONArray(items.distinct()).toString()).apply()
}

internal fun loadStringList(prefs: SharedPreferences, key: String): List<String> =
    runCatching {
        val arr = JSONArray(prefs.getString(key, null) ?: return emptyList())
        buildList {
            for (i in 0 until arr.length()) {
                arr.optString(i).trim().takeIf { it.isNotEmpty() }?.let(::add)
            }
        }
    }.getOrDefault(emptyList())

internal fun loadJsonObjectOrNull(raw: String?): JSONObject? =
    if (raw.isNullOrBlank()) null else runCatching { JSONObject(raw) }.getOrNull()

internal fun loadJsonArrayOrEmpty(raw: String?): JSONArray =
    if (raw.isNullOrBlank()) JSONArray() else runCatching { JSONArray(raw) }.getOrDefault(JSONArray())

internal fun serializeStepsJson(steps: List<SessionStep>): String {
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

internal fun deserializeStepsJson(raw: String?): List<SessionStep> {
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

internal fun appendHistoryEntry(current: JSONArray, role: String, text: String): JSONArray =
    JSONArray(current.toString()).apply {
        put(JSONObject().put("role", role).put("text", text.trim()))
    }

internal fun inferStepMode(ns: NextStepSpec): String {
    val t = (ns.instruction + " " + ns.buttonText).lowercase(Locale.ROOT)
    return when {
        t.contains("стартер") || t.contains("прокрут") -> "crank"
        t.contains("зажиган") && (t.contains("не завод") || t.contains("заглуш")) -> "ignition"
        t.contains("нагруз") || t.contains("разгон") || t.contains("движен") || t.contains("обор") -> "load"
        else -> "idle"
    }
}
