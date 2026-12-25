package ru.obdai.scanner

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.provider.Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.UUID

data class CauseItem(val title: String, val text: String)

data class NextStepSpec(
    val needed: Boolean,
    val buttonText: String,
    val instruction: String,
    val durationSec: Int,
    val pids: List<String>
)

data class DiagResult(
    val summary: String,
    val causes: List<CauseItem>,
    val nextStep: NextStepSpec,
    val followUpQuestions: List<String>,
    val manualChecks: List<String>,
    val balanceAfter: Int? = null,
    val isVip: Boolean = false
)

data class WalletTx(
    val date: String,
    val title: String,
    val amount: Int,
    val sessionId: String = ""
)

data class WalletState(
    val balance: Int,
    val price: Int,
    val isVip: Boolean = false,
    val transferCode: String = "",
    val tx: List<WalletTx> = emptyList(),
    val message: String = ""
)

class InsufficientFundsException(val currentBalance: Int) : IOException("Недостаточно средств на балансе")

private class ServerHttpException(val code: Int, message: String) : IOException(message)

object AiClient {
    private const val ENDPOINT = "https://obd-ai-proxy.kaknefigdelat163.workers.dev"
    private const val PREFS_NAME = "remdoc_prefs"
    private const val KEY_FALLBACK_DEVICE_ID = "fallback_device_id"
    private const val KNOWN_BAD_ANDROID_ID = "9774d56d682e549c"
    private val VIN_MASK_REGEX = Regex("""\b([A-HJ-NPR-Z0-9]{11})([A-HJ-NPR-Z0-9]{2}\d{4})\b""", RegexOption.IGNORE_CASE)

    @Volatile
    private var lastAutoErrorKey: String = ""
    @Volatile
    private var lastAutoErrorAtMs: Long = 0L

    @SuppressLint("HardwareIds")
    fun deviceId(context: Context): String {
        val raw = runCatching {
            Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID).orEmpty().trim()
        }.getOrDefault("")
        if (raw.length >= 8 && !raw.equals(KNOWN_BAD_ANDROID_ID, ignoreCase = true)) {
            return raw
        }
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val saved = prefs.getString(KEY_FALLBACK_DEVICE_ID, "").orEmpty().trim()
        if (saved.isNotEmpty()) return saved
        val fresh = "uuid_" + UUID.randomUUID().toString().replace("-", "")
        prefs.edit().putString(KEY_FALLBACK_DEVICE_ID, fresh).apply()
        return fresh
    }

    private fun maskVin(input: String): String =
        VIN_MASK_REGEX.replace(input) { m -> m.groupValues[1] + "******" }

    private fun phoneLabel(): String =
        "${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE})"

    suspend fun pingServer(): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val conn = (URL("$ENDPOINT?ping=1").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 3_500
                readTimeout = 3_500
                useCaches = false
                setRequestProperty("Connection", "close")
            }
            try {
                conn.responseCode in 200..299
            } finally {
                conn.disconnect()
            }
        }.getOrDefault(false)
    }

    suspend fun fetchWallet(deviceId: String): WalletState = withContext(Dispatchers.IO) {
        val encoded = URLEncoder.encode(deviceId, "UTF-8")
        val conn = (URL("$ENDPOINT?wallet=1&device=$encoded").openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 8_000
            readTimeout = 10_000
            useCaches = false
            setRequestProperty("Connection", "close")
        }
        try {
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code !in 200..299) throw IOException("Ошибка загрузки кошелька ($code)")
            parseWallet(JSONObject(text))
        } finally {
            conn.disconnect()
        }
    }

    suspend fun redeemPromo(deviceId: String, promoCode: String): WalletState = withContext(Dispatchers.IO) {
        val body = JSONObject()
            .put("action", "redeem_promo")
            .put("device_id", deviceId)
            .put("code", promoCode.trim())
        parseWallet(postJson(body, readTimeoutMs = 12_000))
    }

    suspend fun transferWallet(deviceId: String, transferCode: String): WalletState = withContext(Dispatchers.IO) {
        val body = JSONObject()
            .put("action", "transfer_wallet")
            .put("device_id", deviceId)
            .put("code", transferCode.trim())
        parseWallet(postJson(body, readTimeoutMs = 12_000))
    }

    suspend fun sendFeedback(deviceId: String, text: String, log: String): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val body = JSONObject()
                .put("action", "feedback")
                .put("device_id", deviceId)
                .put("phone", phoneLabel())
                .put("text", text)
                .put("log", maskVin(log).take(8_000))
            postJson(body, readTimeoutMs = 12_000).optBoolean("ok", false)
        }.getOrDefault(false)
    }

    suspend fun reportAutoIncident(
        deviceId: String,
        car: String,
        adapter: String,
        stage: String,
        error: String,
        log: String = ""
    ) = withContext(Dispatchers.IO) {
        val dedupKey = "${stage.take(60)}|${error.take(120)}"
        val now = System.currentTimeMillis()
        if (dedupKey == lastAutoErrorKey && now - lastAutoErrorAtMs < 60_000L) return@withContext
        lastAutoErrorKey = dedupKey
        lastAutoErrorAtMs = now
        runCatching {
            val body = JSONObject()
                .put("action", "auto_error")
                .put("device_id", deviceId)
                .put("phone", phoneLabel())
                .put("car", maskVin(car).take(100))
                .put("adapter", adapter.take(60))
                .put("stage", stage.take(120))
                .put("error", maskVin(error).take(600))
                .put("log", maskVin(log).take(6_000))
            val conn = (URL(ENDPOINT).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 6_000
                readTimeout = 8_000
                useCaches = false
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("Connection", "close")
            }
            try {
                conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                conn.responseCode
            } finally {
                conn.disconnect()
            }
        }
    }

    suspend fun analyze(
        deviceId: String,
        sessionId: String,
        symptom: String,
        snapshot: JSONObject,
        history: JSONArray,
        jobId: String = UUID.randomUUID().toString()
    ): DiagResult = withContext(Dispatchers.IO) {
        val body = JSONObject()
            .put("device_id", deviceId)
            .put("session_id", sessionId)
            .put("job_id", jobId)
            .put("symptom", symptom)
            .put("history", history)
            .put("snapshot", snapshot)
        val direct = try {
            postJson(body, readTimeoutMs = 95_000)
        } catch (e: InsufficientFundsException) {
            throw e
        } catch (e: ServerHttpException) {
            if (e.code in 400..499) throw e
            null
        } catch (_: Exception) {
            null
        }
        if (direct != null) {
            if (direct.optString("status") == "running") {
                return@withContext resumeJob(jobId)
            }
            return@withContext unwrapRecord(direct)
        }
        resumeJob(jobId)
    }

    suspend fun resumeJob(jobId: String): DiagResult = withContext(Dispatchers.IO) {
        val deadline = System.currentTimeMillis() + 240_000L
        var networkFails = 0
        while (System.currentTimeMillis() < deadline) {
            delay(3_000L)
            val poll = try {
                checkJob(jobId)
            } catch (e: ServerHttpException) {
                if (e.code in 400..499) throw e
                networkFails += 1
                if (networkFails >= 25) {
                    throw IOException("Нет стабильной связи с сервером. Проверьте мобильный интернет, Wi-Fi или сетевые настройки подключения.")
                }
                continue
            } catch (_: Exception) {
                networkFails += 1
                if (networkFails >= 25) {
                    throw IOException("Нет стабильной связи с сервером. Проверьте мобильный интернет, Wi-Fi или сетевые настройки подключения.")
                }
                continue
            }
            networkFails = 0
            when (poll.optString("status")) {
                "done" -> return@withContext unwrapRecord(poll)
                "error" -> throw IOException(poll.optString("error").ifBlank { "Ошибка обработки на сервере" })
            }
        }
        throw IOException("Не удалось дождаться ответа от сервера — проверьте подключение и повторите.")
    }

    private fun unwrapRecord(json: JSONObject): DiagResult {
        val bal = if (json.has("balance") && !json.isNull("balance")) json.optInt("balance") else null
        val vip = json.optBoolean("is_vip", false)
        return when (json.optString("status")) {
            "done" -> parseResult(json.getJSONObject("result"), bal, vip)
            "error" -> throw IOException(json.optString("error").ifBlank { "Ошибка обработки на сервере" })
            else -> parseResult(json, bal, vip)
        }
    }

    private fun postJson(body: JSONObject, readTimeoutMs: Int): JSONObject {
        val conn = (URL(ENDPOINT).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15_000
            readTimeout = readTimeoutMs
            useCaches = false
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("Connection", "close")
        }
        try {
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code == 402) {
                val bal = runCatching { JSONObject(text).optInt("balance", 0) }.getOrDefault(0)
                throw InsufficientFundsException(bal)
            }
            if (code !in 200..299) {
                val msg = runCatching { JSONObject(text).optString("error") }.getOrNull()
                    ?.takeIf { it.isNotBlank() } ?: "код $code"
                throw ServerHttpException(code, msg)
            }
            return JSONObject(text)
        } finally {
            conn.disconnect()
        }
    }

    private fun checkJob(jobId: String): JSONObject {
        val encoded = URLEncoder.encode(jobId, "UTF-8")
        val conn = (URL("$ENDPOINT?id=$encoded").openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 10_000
            readTimeout = 12_000
            useCaches = false
            setRequestProperty("Connection", "close")
        }
        try {
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                val msg = runCatching { JSONObject(text).optString("error") }.getOrNull()
                    ?.takeIf { it.isNotBlank() } ?: "код $code"
                throw ServerHttpException(code, msg)
            }
            return JSONObject(text)
        } finally {
            conn.disconnect()
        }
    }

    private fun parseWallet(json: JSONObject): WalletState {
        val arr = json.optJSONArray("tx") ?: JSONArray()
        val list = buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                add(
                    WalletTx(
                        date = o.optString("date"),
                        title = o.optString("title"),
                        amount = o.optInt("amount"),
                        sessionId = o.optString("session_id")
                    )
                )
            }
        }
        return WalletState(
            balance = json.optInt("balance", 49),
            price = json.optInt("price", 49),
            isVip = json.optBoolean("is_vip", false),
            transferCode = json.optString("transfer_code"),
            tx = list,
            message = json.optString("message")
        )
    }

    private fun parseResult(json: JSONObject, balanceAfter: Int?, isVip: Boolean): DiagResult {
        val causesArr = json.optJSONArray("causes") ?: JSONArray()
        val causes = buildList {
            for (i in 0 until causesArr.length()) {
                val item = causesArr.optJSONObject(i) ?: continue
                val title = item.optString("title").trim()
                if (title.isNotEmpty()) add(CauseItem(title, item.optString("text").trim()))
            }
        }
        val nsObj = json.optJSONObject("next_step") ?: JSONObject()
        val pidsArr = nsObj.optJSONArray("pids") ?: JSONArray()
        val pids = buildList {
            for (i in 0 until pidsArr.length()) {
                val p = pidsArr.optString(i).trim()
                if (p.isNotEmpty()) add(p)
            }
        }
        val nextStep = NextStepSpec(
            needed = nsObj.optBoolean("needed", false),
            buttonText = nsObj.optString("button_text", "Запись").ifBlank { "Запись" },
            instruction = nsObj.optString("instruction").trim(),
            durationSec = nsObj.optInt("duration_sec", 15).coerceIn(5, 60),
            pids = pids
        )
        return DiagResult(
            summary = json.optString("summary").trim(),
            causes = causes,
            nextStep = nextStep,
            followUpQuestions = json.optJSONArray("follow_up_questions").toStringList(),
            manualChecks = json.optJSONArray("manual_checks").toStringList(),
            balanceAfter = balanceAfter,
            isVip = isVip
        )
    }

    private fun JSONArray?.toStringList(): List<String> {
        if (this == null) return emptyList()
        return buildList {
            for (i in 0 until length()) {
                val s = optString(i).trim()
                if (s.isNotEmpty()) add(s)
            }
        }
    }
}
