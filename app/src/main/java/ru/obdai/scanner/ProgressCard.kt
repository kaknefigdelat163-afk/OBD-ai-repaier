package ru.obdai.scanner
import android.app.Activity
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.ui.platform.LocalContext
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
            Surface(color = Color(0xFFDBEAFE), shape = RoundedCornerShape(8.dp)) {
                Text(
                    badgeText,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFF1E3A8A),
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
    val context = LocalContext.current
    var stepExpanded by remember(step.number, lastNum) { mutableStateOf(isLatest) }
    var showAllCauses by remember(step.number) { mutableStateOf(false) }
    var replyDraft by remember(step.number) { mutableStateOf("") }
    var voiceAddedHint by remember(step.number) { mutableStateOf(false) }
    var voiceUnavailable by remember(step.number) { mutableStateOf(false) }
    var secondsLeft by remember(step.number) { mutableIntStateOf(0) }
    val voiceLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            val spoken = res.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.trim().orEmpty()
            if (spoken.isNotEmpty()) {
                replyDraft = if (replyDraft.isBlank()) spoken else "${replyDraft.trimEnd()} $spoken"
                voiceAddedHint = true
            }
        }
    }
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
                disclaimerLine?.let { note ->
                    Text(note, fontSize = 11.sp, lineHeight = 15.sp, color = RemDocColors.Muted, modifier = Modifier.padding(horizontal = 4.dp))
                }
            }
            if (isLatest && !hasPendingDraft) {
                val nextNum = step.number + 1
                val nextTitle = if (ns.needed) "Уточнение и замер" else "Дополнить или возразить"
                StepBadgeRow("ШАГ $nextNum", nextTitle)
                Surface(
                    shape = CardRadius,
                    color = RemDocColors.Card,
                    border = BorderStroke(1.dp, RemDocColors.Border),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            if (ns.needed) {
                                "Для шага $nextNum при необходимости напишите возражения или что уже проверяли, затем запишите контрольный замер."
                            } else {
                                "Если есть возражения или данные о прошлых проверках, опишите их ниже — разбор будет пересмотрен."
                            },
                            fontSize = 12.5.sp,
                            lineHeight = 17.sp,
                            color = RemDocColors.Muted
                        )
                        step.result.followUpQuestions.forEachIndexed { idx, q ->
                            Text("${idx + 1}. $q", fontSize = 12.5.sp, lineHeight = 17.sp, color = RemDocColors.Ink)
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
                            trailingIcon = {
                                TextButton(
                                    enabled = !busy,
                                    onClick = {
                                        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                                            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                                            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ru-RU")
                                            putExtra(RecognizerIntent.EXTRA_PROMPT, "Надиктуйте дополнение или возражение")
                                        }
                                        if (intent.resolveActivity(context.packageManager) != null) {
                                            voiceUnavailable = false
                                            voiceLauncher.launch(intent)
                                        } else {
                                            voiceUnavailable = true
                                        }
                                    }
                                ) { Text("Голос", fontSize = 11.5.sp) }
                            },
                            shape = FieldRadius,
                            colors = remDocFieldColors(),
                            minLines = 3,
                            maxLines = 6,
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (voiceAddedHint) {
                            Text(
                                "Текст добавлен. Если есть что дополнить — нажмите на «Голос» снова, новая фраза допишется в конец.",
                                fontSize = 11.5.sp,
                                color = Color(0xFF16A34A)
                            )
                        } else if (voiceUnavailable) {
                            Text(
                                "Голосовой ввод не поддерживается на этом устройстве.",
                                fontSize = 11.5.sp,
                                color = RemDocColors.Muted
                            )
                        }
                        if (ns.needed) {
                            HorizontalDivider(color = RemDocColors.Border)
                            Text(ns.instruction, fontSize = 13.sp, lineHeight = 18.sp, color = RemDocColors.Ink)
                            Button(
                                enabled = !busy,
                                shape = FieldRadius,
                                onClick = {
                                    secondsLeft = ns.durationSec
                                    val note = replyDraft.trim()
                                    val qs = step.result.followUpQuestions
                                    if (hasAdapter) onRecordNextStep(ns, qs, note) else onRecordDemoNextStep(ns, qs, note)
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
                                onClick = { onSendReply(step.result.followUpQuestions, replyDraft.trim()) },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("Отправить дополнение") }
                        }
                    }
                }
            }
        }
    }
}
