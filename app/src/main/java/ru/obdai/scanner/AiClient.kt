package ru.obdai.scanner

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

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
    val followUpQuestions: List<String> = emptyList(),
    val manualChecks: List<String> = emptyList()
)

object AiClient {
    private val BACKEND_URL =
        "https://" + "obd-ai-proxy.kaknefigdelat163.workers.dev"

    suspend fun analyze(
        symptom: String,
        snapshot: JSONObject,
        history: JSONArray = JSONArray()
    ): DiagResult = withContext(Dispatchers.IO) {
        val body = JSONObject()
            .put("symptom", symptom)
            .put("history", history)
            .put("snapshot", snapshot)
        val conn = (URL(BACKEND_URL).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15_000
            readTimeout = 90_000
            useCaches = false
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Connection", "close")
            setRequestProperty("User-Agent", "RemDoc/0.3")
        }
        conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
        conn.disconnect()
        if (code !in 200..299) error("Код ответа $code")

        val json = JSONObject(text)
        val causesArr = json.optJSONArray("causes") ?: JSONArray()
        val causes = buildList {
            for (i in 0 until causesArr.length()) {
                val c = causesArr.optJSONObject(i) ?: continue
                add(CauseItem(c.optString("title"), c.optString("text")))
            }
        }
        val ns = json.optJSONObject("next_step") ?: JSONObject()
        val pids = readStringArray(ns.optJSONArray("pids"))
        val questions = readStringArray(json.optJSONArray("follow_up_questions"))
        val checks = readStringArray(json.optJSONArray("manual_checks"))

        DiagResult(
            summary = json.optString("summary"),
            causes = causes,
            nextStep = NextStepSpec(
                needed = ns.optBoolean("needed", false),
                buttonText = ns.optString("button_text", "Записать доп. замер (15 сек)"),
                instruction = ns.optString("instruction"),
                durationSec = ns.optInt("duration_sec", 15),
                pids = pids
            ),
            followUpQuestions = questions,
            manualChecks = checks
        )
    }

    private fun readStringArray(arr: JSONArray?): List<String> = buildList {
        if (arr == null) return@buildList
        for (i in 0 until arr.length()) {
            val item = arr.optString(i).trim()
            if (item.isNotEmpty()) add(item)
        }
    }
}
