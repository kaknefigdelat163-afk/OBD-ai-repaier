package ru.obdai.scanner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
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
    private const val ENDPOINT = "https://workers.dev"
    suspend fun analyze(
        symptom: String,
        snapshot: JSONObject,
        history: JSONArray
    ): DiagResult = withContext(Dispatchers.IO) {
        val body = JSONObject()
            .put("symptom", symptom)
            .put("history", history)
            .put("snapshot", snapshot)
        val conn = (URL(ENDPOINT).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 20_000
            readTimeout = 180_000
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
                throw IOException("Сервер вернул ошибку: $msg")
            }
            parseResult(JSONObject(text))
        } catch (e: SocketTimeoutException) {
            throw IOException("Сервер думает слишком долго — попробуй повторить запрос")
        } catch (e: UnknownHostException) {
            throw IOException("Нет доступа к серверу — проверь интернет или VPN")
        } catch (e: SocketException) {
            throw IOException("Соединение оборвалось во время ожидания — не сворачивай приложение и проверь сеть")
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
