package ru.obdai.scanner
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONArray
import org.json.JSONObject
data class SavedDiagRecord(
    val sessionId: String,
    val date: String,
    val car: String,
    val vin: String = "",
    val symptom: String,
    val steps: List<SessionStep>
)
object DiagHistoryStore {
    fun load(rawJson: String): List<SavedDiagRecord> {
        if (rawJson.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(rawJson)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val sid = o.optString("session_id").trim()
                    if (sid.isEmpty()) continue
                    val stepsArr = o.optJSONArray("steps") ?: JSONArray()
                    val steps = buildList {
                        for (j in 0 until stepsArr.length()) {
                            val s = stepsArr.optJSONObject(j) ?: continue
                            val causesArr = s.optJSONArray("causes") ?: JSONArray()
                            val causes = buildList {
                                for (k in 0 until causesArr.length()) {
                                    val c = causesArr.optJSONObject(k) ?: continue
                                    add(CauseItem(c.optString("title"), c.optString("text")))
                                }
                            }
                            val checksArr = s.optJSONArray("manual_checks") ?: JSONArray()
                            val checks = buildList {
                                for (k in 0 until checksArr.length()) {
                                    val line = checksArr.optString(k).trim()
                                    if (line.isNotEmpty()) add(line)
                                }
                            }
                            add(
                                SessionStep(
                                    number = s.optInt("number", j + 1),
                                    label = s.optString("label", "Разбор"),
                                    result = DiagResult(
                                        summary = s.optString("summary"),
                                        causes = causes,
                                        nextStep = NextStepSpec(false, "", "", 15, emptyList()),
                                        followUpQuestions = emptyList(),
                                        manualChecks = checks
                                    )
                                )
                            )
                        }
                    }
                    add(
                        SavedDiagRecord(
                            sessionId = sid,
                            date = o.optString("date"),
                            car = o.optString("car"),
                            vin = o.optString("vin"),
                            symptom = o.optString("symptom"),
                            steps = steps
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }
    fun serialize(list: List<SavedDiagRecord>): String {
        val arr = JSONArray()
        list.take(30).forEach { rec ->
            val stepsArr = JSONArray()
            rec.steps.forEach { st ->
                val causesArr = JSONArray()
                st.result.causes.forEach { c ->
                    causesArr.put(JSONObject().put("title", c.title).put("text", c.text))
                }
                stepsArr.put(
                    JSONObject()
                        .put("number", st.number)
                        .put("label", st.label)
                        .put("summary", st.result.summary)
                        .put("causes", causesArr)
                        .put("manual_checks", JSONArray(st.result.manualChecks))
                )
            }
            arr.put(
                JSONObject()
                    .put("session_id", rec.sessionId)
                    .put("date", rec.date)
                    .put("car", rec.car)
                    .put("vin", rec.vin)
                    .put("symptom", rec.symptom)
                    .put("steps", stepsArr)
            )
        }
        return arr.toString()
    }
}
@Composable
fun HistoryTab(
    records: List<SavedDiagRecord>,
    openedSessionId: String?,
    onSelectSession: (String?) -> Unit,
    onDeleteSession: (String) -> Unit
) {
    val context = LocalContext.current
    val selected = records.firstOrNull { it.sessionId == openedSessionId }
    var pendingDeleteId by remember { mutableStateOf<String?>(null) }
    pendingDeleteId?.let { delId ->
        AlertDialog(
            onDismissRequest = { pendingDeleteId = null },
            title = { Text("Удалить разбор?") },
            text = {
                Text(
                    "Запись будет удалена с телефона. Восстановить её после удаления не получится.",
                    style = MaterialTheme.typography.bodySmall
                )
            },
            dismissButton = { TextButton(onClick = { pendingDeleteId = null }) { Text("Отмена") } },
            confirmButton = {
                Button(onClick = {
                    if (openedSessionId == delId) onSelectSession(null)
                    onDeleteSession(delId)
                    pendingDeleteId = null
                }) { Text("Удалить") }
            }
        )
    }
    if (selected != null) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                TextButton(onClick = { onSelectSession(null) }) { Text("‹ К списку") }
                TextButton(onClick = { pendingDeleteId = selected.sessionId }) {
                    Text("Удалить", color = Color(0xFFB91C1C))
                }
            }
            Card(shape = CardRadius, colors = remDocCardColors(), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(selected.car.ifBlank { "Автомобиль не указан" }, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = RemDocColors.Ink)
                    if (selected.vin.isNotBlank()) {
                        Text("VIN: ${selected.vin}", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = RemDocColors.Primary)
                    }
                    Text(selected.date, fontSize = 11.5.sp, color = RemDocColors.Muted)
                    if (selected.symptom.isNotBlank()) {
                        HorizontalDivider(color = RemDocColors.Border)
                        Text(selected.symptom, fontSize = 13.sp, lineHeight = 18.sp, color = RemDocColors.Ink)
                    }
                }
            }
            selected.steps.forEach { step ->
                ReadOnlyStepBlock(step)
            }
            OutlinedButton(
                onClick = {
                    val report = buildShareReportText(selected.car, selected.vin, selected.date, selected.symptom, selected.steps)
                    shareDiagReport(context, report)
                },
                shape = FieldRadius,
                modifier = Modifier.fillMaxWidth()
            ) { Text("Поделиться отчётом") }
        }
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("История диагностик", fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = RemDocColors.Ink)
        if (records.isEmpty()) {
            Card(shape = CardRadius, colors = remDocCardColors(), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Сохранённых разборов пока нет", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = RemDocColors.Ink)
                    Text(
                        "Все выполненные проверки автоматически сохраняются здесь, чтобы вы могли перечитать причины и план ремонта в любое время.",
                        fontSize = 12.5.sp,
                        lineHeight = 17.sp,
                        color = RemDocColors.Muted
                    )
                }
            }
        } else {
            records.forEach { rec ->
                Surface(
                    shape = CardRadius,
                    color = RemDocColors.Card,
                    border = BorderStroke(1.dp, RemDocColors.Border),
                    modifier = Modifier.fillMaxWidth().clickable { onSelectSession(rec.sessionId) }
                ) {
                    Row(
                        Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                rec.car.ifBlank { "Автомобиль не указан" },
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = RemDocColors.Ink,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (rec.vin.isNotBlank()) {
                                Text("VIN: ${rec.vin}", fontSize = 11.sp, color = RemDocColors.Muted, maxLines = 1)
                            }
                            if (rec.symptom.isNotBlank()) {
                                Text(
                                    rec.symptom,
                                    fontSize = 12.5.sp,
                                    color = RemDocColors.Muted,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Text(
                                "${rec.date} • шагов: ${rec.steps.size}",
                                fontSize = 11.sp,
                                color = RemDocColors.Primary
                            )
                        }
                        Text("›", fontSize = 20.sp, color = RemDocColors.Muted)
                    }
                }
            }
        }
    }
}
@Composable
private fun ReadOnlyStepBlock(step: SessionStep) {
    val inspectionLines = step.result.manualChecks.filterNot { it.startsWith("Рекомендации носят справочный характер") }
    val disclaimerLine = step.result.manualChecks.firstOrNull { it.startsWith("Рекомендации носят справочный характер") }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Surface(
            shape = CardRadius,
            color = RemDocColors.Card,
            border = BorderStroke(1.5.dp, Color(0xFFBFDBFE)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(color = Color(0xFFDBEAFE), shape = RoundedCornerShape(8.dp)) {
                    Text(
                        "ШАГ ${step.number}",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF1E3A8A),
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
                Text(step.label, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = RemDocColors.Ink)
            }
        }
        if (step.result.summary.isNotEmpty()) {
            Surface(
                shape = FieldRadius,
                color = RemDocColors.InputFill,
                border = BorderStroke(1.dp, RemDocColors.Border),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                    Box(Modifier.width(3.dp).fillMaxHeight().background(RemDocColors.Primary))
                    Text(
                        step.result.summary,
                        fontSize = 13.5.sp,
                        lineHeight = 19.sp,
                        color = RemDocColors.Ink,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }
        }
        if (step.result.causes.isNotEmpty()) {
            Text(
                "Вероятные причины (${step.result.causes.size})",
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = RemDocColors.Muted,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
            step.result.causes.forEachIndexed { idx, cause ->
                Surface(
                    shape = CardRadius,
                    color = RemDocColors.Card,
                    border = BorderStroke(1.dp, RemDocColors.Border),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.size(22.dp).clip(CircleShape).background(Color(0xFFDBEAFE))
                        ) {
                            Text("${idx + 1}", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF1E3A8A))
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(cause.title, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold, color = RemDocColors.Ink)
                            if (cause.text.isNotEmpty()) {
                                Text(cause.text, fontSize = 13.sp, lineHeight = 18.sp, color = RemDocColors.Muted)
                            }
                        }
                    }
                }
            }
        }
        if (inspectionLines.isNotEmpty()) {
            Surface(
                shape = CardRadius,
                color = RemDocColors.Card,
                border = BorderStroke(1.dp, RemDocColors.Border),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Осмотр своими руками", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = RemDocColors.Ink)
                    inspectionLines.forEachIndexed { idx, line ->
                        if (idx > 0) HorizontalDivider(color = RemDocColors.Border)
                        Text("${idx + 1}. $line", fontSize = 13.sp, lineHeight = 18.sp, color = RemDocColors.Ink)
                    }
                }
            }
            disclaimerLine?.let { note ->
                Text(note, fontSize = 11.sp, lineHeight = 15.sp, color = RemDocColors.Muted, modifier = Modifier.padding(horizontal = 4.dp))
            }
        }
    }
}
