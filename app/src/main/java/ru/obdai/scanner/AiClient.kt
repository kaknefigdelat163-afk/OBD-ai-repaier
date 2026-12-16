package ru.obdai.scanner

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

object AiClient {
    private const val ENDPOINT = "https://deepseek.com"

    suspend fun analyze(
        apiKey: String,
        symptom: String,
        snapshot: JSONObject
    ): String = withContext(Dispatchers.IO) {
        val systemPrompt = """
            Ты опытный автодиагност. Анализируй компактный снимок OBD-II и симптом владельца.
            Отвечай кратко по-русски:
            1) 3 вероятные причины с опорой на конкретные цифры из JSON.
            2) Какие 4-6 PID и в каком режиме (ХХ, разгон, сброс газа) дозаписать дальше.
            3) Что проверить руками (подсос, давление топлива, зажигание, разъёмы).
        """.trimIndent()

        val userText = "Симптом: $symptom\nДанные OBD-II:\n$snapshot"

        val body = JSONObject()
            .put("model", "deepseek-flash")
            .put("temperature", 0.2)
            .put(
                "messages",
                JSONArray()
                    .put(JSONObject().put("role", "system").put("content", systemPrompt))
                    .put(JSONObject().put("role", "user").put("content", userText))
            )

        val conn = (URL(ENDPOINT).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15_000
            readTimeout = 45_000
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Authorization", "Bearer $apiKey")
        }

        conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }

        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val responseText = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()

        if (code !in 200..299) {
            error("HTTP $code: $responseText")
        }

        JSONObject(responseText)
            .getJSONArray("choices")
            .getJSONObject(0)
            .getJSONObject("message")
            .getString("content")
    }
}
