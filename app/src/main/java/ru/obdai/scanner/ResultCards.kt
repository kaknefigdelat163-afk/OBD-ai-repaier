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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
data class SessionStep(
    val number: Int,
    val label: String,
    val result: DiagResult
)
private fun isDisclaimerLine(text: String): Boolean =
    text.startsWith("Рекомендации носят справочный характер")
@Composable
private fun SectionTile(
    title: String,
    subtitle: String,
    expanded: Boolean,
    onClick: () -> Unit
) {
    Surface(
        shape = CardRadius,
        color = RemDocColors.Card,
        border = BorderStroke(1.dp, RemDocColors.Border),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)
    ) {
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = RemDocColors.Ink, maxLines = 1)
                Text(subtitle, fontSize = 12.sp, color = RemDocColors.Muted, maxLines = 1)
            }
            Text(
                if (expanded) "⌄" else "›",
                fontSize = 20.sp,
                color = RemDocColors.Muted,
                modifier = Modifier.padding(start = 10.dp)
            )
        }
    }
}
@Composable
fun ResultCards(
    steps: List<SessionStep>,
    busy: Boolean,
    hasAdapter: Boolean,
    onRunNextStep: (NextStepSpec) -> Unit,
    onRunDemoNextStep: (NextStepSpec) -> Unit,
    onSendReply: (List<String>, String) -> Unit
) {
    val latest = steps.lastOrNull() ?: return
    val isFollowUp = latest.number > 1
    val measureOnly = isFollowUp && latest.result.causes.isEmpty() && latest.result.nextStep.needed
    var showSummary by remember(latest.number) { mutableStateOf(isFollowUp && !measureOnly) }
    var showNext by remember(latest.number) { mutableStateOf(measureOnly) }
    var showAllCauses by remember(latest.number) { mutableStateOf(false) }
    var showHistory by remember { mutableStateOf(false) }
    var replyDraft by remember(latest.number) { mutableStateOf("") }
    var secondsLeft by remember(latest.number) { mutableIntStateOf(0) }
    LaunchedEffect(busy) { if (!busy) secondsLeft = 0 }
    LaunchedEffect(secondsLeft) {
        if (secondsLeft > 0) { delay(1000); secondsLeft -= 1 }
    }
    val ns = latest.result.nextStep
    val inspectionLines = latest.result.manualChecks.filterNot(::isDisclaimerLine)
    val disclaimerLine = latest.result.manualChecks.firstOrNull(::isDisclaimerLine)
    val causes = latest.result.causes
    val visibleCauses = if (showAllCauses || causes.size <= 3) causes else causes.take(3)
    val summaryTitle = if (isFollowUp) "Уточнённый разбор" else "Результат разбора"
    val summarySub = buildString {
        append(if (causes.isEmpty()) "По данным сканера" else "Причин: ${causes.size}")
        append(" • шаг ${latest.number}")
    }
    val nextTitle = if (measureOnly) "Контрольный замер" else "Что делать дальше"
    val nextSub = buildString {
        if (ns.needed) append("Замер ${ns.durationSec} сек")
        if (ns.needed && inspectionLines.isNotEmpty()) append(" и ")
        if (inspectionLines.isNotEmpty()) append("осмотр (${inspectionLines.size})")
        if (!ns.needed && inspectionLines.isEmpty()) append("Уточнить или возразить")
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (!measureOnly) {
            SectionTile(summaryTitle, summarySub, showSummary) { showSummary = !showSummary }
            if (showSummary) {
                Surface(
                    shape = FieldRadius,
                    color = RemDocColors.InputFill,
                    border = BorderStroke(1.dp, RemDocColors.Border),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                        Box(Modifier.width(3.dp).fillMaxHeight().background(RemDocColors.Primary))
                        Text(
                            latest.result.summary,
                            fontSize = 13.5.sp,
                            lineHeight = 19.sp,
                            color = RemDocColors.Ink,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
                visibleCauses.forEachIndexed { idx, cause ->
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
                if (causes.size > 3) {
                    Text(
                        if (showAllCauses) "Скрыть дополнительные причины" else "Ещё ${causes.size - 3} причины",
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = RemDocColors.Primary,
                        modifier = Modifier.clickable { showAllCauses = !showAllCauses }.padding(horizontal = 4.dp, vertical = 2.dp)
                    )
                }
            }
        }
        SectionTile(nextTitle, nextSub, showNext) { showNext = !showNext }
        if (showNext) {
            if (ns.needed) {
                Surface(
                    shape = CardRadius,
                    color = RemDocColors.Card,
                    border = BorderStroke(1.dp, RemDocColors.Border),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Контрольный замер", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = RemDocColors.Ink)
                        if (measureOnly) {
                            Text(latest.result.summary, fontSize = 12.5.sp, color = RemDocColors.Muted)
                        }
                        Text(ns.instruction, fontSize = 13.sp, lineHeight = 18.sp, color = RemDocColors.Ink)
                        Button(
                            enabled = !busy,
                            shape = FieldRadius,
                            onClick = {
                                secondsLeft = ns.durationSec
                                if (hasAdapter) onRunNextStep(ns) else onRunDemoNextStep(ns)
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                when {
                                    secondsLeft > 0 -> "Запись: $secondsLeft сек"
                                    busy -> "Идёт запись..."
                                    else -> "Запись (${ns.durationSec} сек)"
                                }
                            )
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
            if (!measureOnly) {
                Surface(
                    shape = CardRadius,
                    color = RemDocColors.Card,
                    border = BorderStroke(1.dp, RemDocColors.Border),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Уточнить или возразить", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = RemDocColors.Ink)
                        latest.result.followUpQuestions.forEachIndexed { idx, q ->
                            Text("${idx + 1}. $q", fontSize = 12.5.sp, lineHeight = 17.sp, color = RemDocColors.Muted)
                        }
                        OutlinedTextField(
                            value = replyDraft,
                            onValueChange = { replyDraft = it },
                            enabled = !busy,
                            placeholder = {
                                Text(
                                    "Что уже делали и как: например, форсунки проверялись на стенде по всем параметрам, всё в норме",
                                    fontSize = 12.5.sp
                                )
                            },
                            shape = FieldRadius,
                            colors = remDocFieldColors(),
                            minLines = 3,
                            maxLines = 6,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Button(
                            enabled = !busy && replyDraft.isNotBlank(),
                            shape = FieldRadius,
                            onClick = { onSendReply(latest.result.followUpQuestions, replyDraft.trim()) },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Отправить дополнение") }
                    }
                }
            }
        }
        if (steps.size > 1) {
            SectionTile("История шагов", "Выполнено: ${steps.size}", showHistory) { showHistory = !showHistory }
            if (showHistory) {
                Surface(
                    shape = CardRadius,
                    color = RemDocColors.Card,
                    border = BorderStroke(1.dp, RemDocColors.Border),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        steps.forEachIndexed { idx, st ->
                            if (idx > 0) HorizontalDivider(color = RemDocColors.Border)
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text("Шаг ${st.number}: ${st.label}", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = RemDocColors.Ink)
                                Text(st.result.summary, fontSize = 12.sp, lineHeight = 16.sp, color = RemDocColors.Muted)
                            }
                        }
                    }
                }
            }
        }
    }
}
