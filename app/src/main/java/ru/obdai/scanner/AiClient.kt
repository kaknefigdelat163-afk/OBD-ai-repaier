package ru.obdai.scanner

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

object AiClient {
    private val BACKEND_URL =
        "https://" + "obd-ai-proxy.kaknefigdelat163.workers.dev"

    suspend fun analyze(
        symptom: String,
        snapshot: JSONObject
    ): String = withContext(Dispatchers.IO) {
        val body = JSONObject()
            .put("symptom", symptom)
            .put("snapshot", snapshot)

        val conn = (URL(BACKEND_URL).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15_000
            readTimeout = 45_000
            useCaches = false
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Connection", "close")
            setRequestProperty("User-Agent", "RemDoc/0.1")
        }

        conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }

        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val responseText = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
        conn.disconnect()

        if (code !in 200..299) {
            error("HTTP $code: $responseText")
        }

        val json = JSONObject(responseText)
        json.optString("analysis").ifBlank { responseText }
    }
}
