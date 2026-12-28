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
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.text.font.FontStyle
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
private fun StepBadgeRow(
    badgeText: String,
    title: String,
    expanded: Boolean? = null,
    onToggle: (() -> Unit)? = null
) {
    Surface(
        shape = CardRadius,
        color = RemDocColors.Card,
        border = BorderStroke(1.5.dp, Color(0xFFBFDBFE)),
        modifier = Modifier.fillMaxWidth().let { m ->
            if (onToggle != null) m.clickable(onClick = onToggle) else m
        }
    ) {
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(color = RemDocColors.SoftBlue, shape = RoundedCornerShape(8.dp)) {
                Text(
                    badgeText,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = RemDocColors.DeepBlue,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
            Text(
                title,
                fontSize = 14.sp,
                lineHeight = 18.sp,
                fontWeight = FontWeight.SemiBold,
                color = RemDocColors.Ink,
                modifier = Modifier.weight(1f)
            )
            if (expanded != null) {
                Text(if (expanded) "⌄" else "›", fontSize = 20.sp, color = RemDocColors.Muted)
            }
        }
    }
}

@Composable
fun ResultCards(
    steps: List<SessionStep>,
    busy: Boolean,
    hasAdapter: Boolean,
    hasPendingDraft: Boolean,
    onShareReport: () -> Unit,
    onLatestStepPositioned: (Float) -> Unit,
    onRecordNextStep: (NextStepSpec, List<String>, String) -> Unit,
    onRecordDemoNextStep: (NextStepSpec, List<String>, String) -> Unit,
    onSendReply: (List<String>, String) -> Unit
) {
    if (steps.isEmpty()) return
    val lastNum = steps.last().number
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        steps.forEach { step ->
            val isLatest = step.number == lastNum
            StepCardBlock(
                step = step,
                isLatest = isLatest,
                lastNum = lastNum,
                busy = busy,
                hasAdapter = hasAdapter,
                hasPendingDraft = hasPendingDraft,
                onPositioned = if (isLatest) onLatestStepPositioned else null,
                onRecordNextStep = onRecordNextStep,
                onRecordDemoNextStep = onRecordDemoNextStep,
                onSendReply = onSendReply
            )
        }
        OutlinedButton(
            onClick = onShareReport,
            shape = FieldRadius,
            modifier = Modifier.fillMaxWidth()
        ) { Text("Поделиться отчётом") }
    }
}

@Composable
private fun StepCardBlock(
    step: SessionStep,
    isLatest: Boolean,
    lastNum: Int,
    busy: Boolean,
    hasAdapter: Boolean,
    hasPendingDraft: Boolean,
    onPositioned: ((Float) -> Unit)?,
    onRecordNextStep: (NextStepSpec, List<String>, String) -> Unit,
    onRecordDemoNextStep: (NextStepSpec, List<String>, String) -> Unit,
    onSendReply: (List<String>, String) -> Unit
) {
    var stepExpanded by remember(step.number, lastNum) { mutableStateOf(isLatest) }
    var showAllCauses by remember(step.number) { mutableStateOf(false) }
    var replyDraft by remember(step.number) { mutableStateOf("") }
    var secondsLeft by remember(step.number) { mutableIntStateOf(0) }

    LaunchedEffect(busy) { if (!busy) secondsLeft = 0 }
    LaunchedEffect(secondsLeft) {
        if (secondsLeft > 0) { delay(1000); secondsLeft -= 1 }
    }

    val ns = step.result.nextStep
    val inspectionLines = step.result.manualChecks.filterNot(::isDisclaimerLine)
    val disclaimerLine = step.result.manualChecks.firstOrNull(::isDisclaimerLine)
    val causes = step.result.causes
    val visibleCauses = if (showAllCauses || causes.size <= 3) causes else causes.take(3)

    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.onGloballyPositioned { coords ->
            onPositioned?.invoke(coords.positionInParent().y)
        }
    ) {
        StepBadgeRow("ШАГ ${step.number}", step.label, expanded = stepExpanded) {
            stepExpanded = !stepExpanded
        }
        if (stepExpanded) {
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
            if (causes.isNotEmpty()) {
                Text(
                    "Вероятные причины (${causes.size})",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = RemDocColors.Muted,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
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
                            modifier = Modifier.size(22.dp).clip(CircleShape).background(RemDocColors.SoftBlue)
                        ) {
                            Text("${idx + 1}", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = RemDocColors.DeepBlue)
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                cause.title,
                                fontSize = 14.sp,
                                lineHeight = 18.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = RemDocColors.Ink
                            )
                            if (cause.text.isNotEmpty()) {
                                Text(cause.text, fontSize = 13.sp, lineHeight = 18.sp, color = RemDocColors.Muted)
                            }
                        }
                    }
                }
            }
            if (causes.size > 3) {
                Text(
                    if (showAllCauses) "Скрыть дополнительные причины" else "Показать все вероятные причины (${causes.size})",
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = RemDocColors.Primary,
                    modifier = Modifier.clickable { showAllCauses = !showAllCauses }.padding(horizontal = 4.dp, vertical = 2.dp)
                )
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
            }
            disclaimerLine?.let { note ->
                Text(note, fontSize = 11.sp, lineHeight = 15.sp, color = RemDocColors.Muted, modifier = Modifier.padding(horizontal = 4.dp))
            }
        }
        if (isLatest && !hasPendingDraft) {
            StepReplyCard(
                nextNum = step.number + 1,
                ns = ns,
                questions = step.result.followUpQuestions,
                replyDraft = replyDraft,
                onReplyDraftChange = { replyDraft = it },
                busy = busy,
                secondsLeft = secondsLeft,
                onStartTimer = { secondsLeft = ns.durationSec },
                hasAdapter = hasAdapter,
                onRecordNextStep = onRecordNextStep,
                onRecordDemoNextStep = onRecordDemoNextStep,
                onSendReply = onSendReply
            )
        }
    }
}

@Composable
private fun StepReplyCard(
    nextNum: Int,
    ns: NextStepSpec,
    questions: List<String>,
    replyDraft: String,
    onReplyDraftChange: (String) -> Unit,
    busy: Boolean,
    secondsLeft: Int,
    onStartTimer: () -> Unit,
    hasAdapter: Boolean,
    onRecordNextStep: (NextStepSpec, List<String>, String) -> Unit,
    onRecordDemoNextStep: (NextStepSpec, List<String>, String) -> Unit,
    onSendReply: (List<String>, String) -> Unit
) {
    val voice = rememberContinuousVoice { spoken ->
        val updated = if (replyDraft.isBlank()) spoken else "${replyDraft.trimEnd()} $spoken"
        onReplyDraftChange(updated)
    }

    LaunchedEffect(busy) {
        if (busy && voice.isListening) voice.stop()
    }

    val nextTitle = if (ns.needed) "Уточнение и замер" else "Дополнить или возразить"
    StepBadgeRow("ШАГ $nextNum", nextTitle)
    Surface(
        shape = CardRadius,
        color = RemDocColors.Card,
        border = BorderStroke(1.dp, RemDocColors.Border),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                if (ns.needed) "Для шага $nextNum при необходимости напишите возражения или что уже проверяли, затем запишите контрольный замер."
                else "Если есть возражения или данные о прошлых проверках, опишите их ниже — разбор будет пересмотрен.",
                fontSize = 12.5.sp,
                lineHeight = 17.sp,
                color = RemDocColors.Muted
            )
            questions.forEachIndexed { idx, q ->
                Text("${idx + 1}. $q", fontSize = 12.5.sp, lineHeight = 17.sp, color = RemDocColors.Ink)
            }
            Row(
                Modifier.fillMaxWidth(),
                Arrangement.SpaceBetween,
                Alignment.CenterVertically
            ) {
                Text(
                    "Дополнение или возражение",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = RemDocColors.Ink,
                    modifier = Modifier.weight(1f).padding(end = 8.dp)
                )
                VoiceMicButton(controller = voice, enabled = !busy)
            }
            OutlinedTextField(
                value = replyDraft,
                onValueChange = onReplyDraftChange,
                enabled = !busy,
                placeholder = {
                    Text(
                        "Что уже делали и как: например, узел проверялся на стенде, параметры в норме",
                        fontSize = 12.5.sp
                    )
                },
                shape = FieldRadius,
                colors = remDocFieldColors(),
                minLines = 3,
                maxLines = 6,
                modifier = Modifier.fillMaxWidth()
            )
            if (voice.partialText.isNotBlank()) {
                Text(
                    "… ${voice.partialText}",
                    fontSize = 12.sp,
                    fontStyle = FontStyle.Italic,
                    color = RemDocColors.Muted
                )
            }
            if (voice.hintText.isNotBlank()) {
                Text(
                    voice.hintText,
                    fontSize = 11.5.sp,
                    lineHeight = 15.sp,
                    color = if (voice.isError) RemDocColors.Danger else RemDocColors.OkDot
                )
            }
            if (ns.needed) {
                HorizontalDivider(color = RemDocColors.Border)
                Text(ns.instruction, fontSize = 13.sp, lineHeight = 18.sp, color = RemDocColors.Ink)
                Button(
                    enabled = !busy,
                    shape = FieldRadius,
                    onClick = {
                        voice.stop()
                        onStartTimer()
                        val note = replyDraft.trim()
                        if (hasAdapter) onRecordNextStep(ns, questions, note) else onRecordDemoNextStep(ns, questions, note)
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
            } else {
                Button(
                    enabled = !busy && replyDraft.isNotBlank(),
                    shape = FieldRadius,
                    onClick = {
                        voice.stop()
                        onSendReply(questions, replyDraft.trim())
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Отправить дополнение") }
            }
        }
    }
}
