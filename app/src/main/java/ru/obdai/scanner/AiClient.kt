package ru.obdai.scanner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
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
    val manualChecks: List<String>
)
object AiClient {
    private const val ENDPOINT = "https://" + "obd-ai-proxy.kaknefigdelat163.workers.dev"
    suspend fun pingServer(): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val conn = (URL("$ENDPOINT?ping=1").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 3_500
                readTimeout = 3_500
            }
            try {
                conn.responseCode in 200..299
            } finally {
                conn.disconnect()
            }
        }.getOrDefault(false)
    }
    suspend fun analyze(
        symptom: String,
        snapshot: JSONObject,
        history: JSONArray,
        jobId: String = UUID.randomUUID().toString()
    ): DiagResult = withContext(Dispatchers.IO) {
        val body = JSONObject()
            .put("job_id", jobId)
            .put("symptom", symptom)
            .put("history", history)
            .put("snapshot", snapshot)
        val direct = runCatching { postAnalyze(body) }.getOrNull()
        if (direct != null) {
            return@withContext unwrapRecord(direct)
        }
        val deadline = System.currentTimeMillis() + 150_000L
        var networkFails = 0
        while (System.currentTimeMillis() < deadline) {
            delay(3_000L)
            val poll = runCatching { checkJob(jobId) }.getOrNull()
            if (poll == null) {
                networkFails += 1
                if (networkFails >= 10) {
                    throw IOException("Нет стабильной связи — проверь интернет и повтори")
                }
                continue
            }
            networkFails = 0
            when (poll.optString("status")) {
                "done" -> return@withContext parseResult(poll.getJSONObject("result"))
                "error" -> throw IOException(poll.optString("error").ifBlank { "Ошибка обработки на сервере" })
            }
        }
        throw IOException("Не удалось получить ответ от сервера — попробуй ещё раз")
    }
    private fun unwrapRecord(json: JSONObject): DiagResult {
        return when (json.optString("status")) {
            "done" -> parseResult(json.getJSONObject("result"))
            "error" -> throw IOException(json.optString("error").ifBlank { "Ошибка обработки на сервере" })
            else -> parseResult(json)
        }
    }
    private fun postAnalyze(body: JSONObject): JSONObject {
        val conn = (URL(ENDPOINT).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 20_000
            readTimeout = 90_000
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
        }
        try {
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                val msg = runCatching { JSONObject(text).optString("error") }.getOrNull()
                    ?.takeIf { it.isNotBlank() } ?: "код $code"
                throw IOException(msg)
            }
            return JSONObject(text)
        } finally {
            conn.disconnect()
        }
    }
    private fun checkJob(jobId: String): JSONObject {
        val conn = (URL("$ENDPOINT?id=$jobId").openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 10_000
            readTimeout = 12_000
        }
        try {
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                throw IOException("код $code")
            }
            return JSONObject(text)
        } finally {
            conn.disconnect()
        }
    }
    private fun parseResult(json: JSONObject): DiagResult {
        val causesArr = json.optJSONArray("causes") ?: JSONArray()
        val causes = buildList {
            for (i in 0 until causesArr.length()) {
                val item = causesArr.optJSONObject(i) ?: continue
                val title = item.optString("title").trim()
                if (title.isNotEmpty()) {
                    add(CauseItem(title = title, text = item.optString("text").trim()))
                }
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
            durationSec = nsObj.optInt("duration_sec", 15).coerceIn(5, 30),
            pids = pids
        )
        return DiagResult(
            summary = json.optString("summary").trim(),
            causes = causes,
            nextStep = nextStep,
            followUpQuestions = json.optJSONArray("follow_up_questions").toStringList(),
            manualChecks = json.optJSONArray("manual_checks").toStringList()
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
