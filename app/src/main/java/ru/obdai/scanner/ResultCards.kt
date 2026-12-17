package ru.obdai.scanner

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

data class SessionStep(
    val number: Int,
    val label: String,
    val result: DiagResult
)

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
    var showSummary by remember(latest.number) { mutableStateOf(false) }
    var showNext by remember(latest.number) { mutableStateOf(false) }
    var showHistory by remember { mutableStateOf(false) }
    var replyDraft by remember(latest.number) { mutableStateOf("") }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(
            onClick = { showSummary = !showSummary },
            shape = FieldRadius,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(if (showSummary) "Скрыть предварительный результат" else "Посмотреть предварительный результат")
        }
        if (showSummary) {
            Card(shape = CardRadius, colors = remDocCardColors(), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(latest.result.summary, style = MaterialTheme.typography.bodyMedium)
                    latest.result.causes.forEach { cause ->
                        Text(cause.title, style = MaterialTheme.typography.titleSmall)
                        if (cause.text.isNotEmpty()) {
                            Text(cause.text, style = MaterialTheme.typography.bodySmall, color = RemDocColors.Muted)
                        }
                    }
                }
            }
        }
        OutlinedButton(
            onClick = { showNext = !showNext },
            shape = FieldRadius,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(if (showNext) "Скрыть дальнейшие инструкции" else "Посмотреть дальнейшие инструкции")
        }
        if (showNext) {
            Card(shape = CardRadius, colors = remDocCardColors(), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val ns = latest.result.nextStep
                    if (ns.needed) {
                        Text(ns.instruction, style = MaterialTheme.typography.bodyMedium)
                        Button(
                            enabled = !busy,
                            shape = FieldRadius,
                            onClick = { if (hasAdapter) onRunNextStep(ns) else onRunDemoNextStep(ns) },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text(if (busy) "Идёт запись..." else "Запись") }
                    }
                    Text("Дополнить или возразить по версиям", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "Напиши всё, что исключает названные причины: что уже меняли (и сколько раз), " +
                            "что проверяли на стенде, помогает ли временно снятие/установка детали или сброс.",
                        style = MaterialTheme.typography.bodySmall,
                        color = RemDocColors.Muted
                    )
                    latest.result.followUpQuestions.forEachIndexed { idx, q ->
                        Text("${idx + 1}. $q", style = MaterialTheme.typography.bodySmall)
                    }
                    OutlinedTextField(
                        value = replyDraft,
                        onValueChange = { replyDraft = it },
                        enabled = !busy,
                        placeholder = { Text("Например: фильтр менял 3 раза, клапан третий за год, форсунки со стенда") },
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
                    if (latest.result.manualChecks.isNotEmpty()) {
                        Text("Что проверить руками", style = MaterialTheme.typography.titleSmall)
                        latest.result.manualChecks.forEachIndexed { idx, line ->
                            Text("${idx + 1}. $line", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
        if (steps.size > 1) {
            OutlinedButton(
                onClick = { showHistory = !showHistory },
                shape = FieldRadius,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(if (showHistory) "Скрыть историю шагов (${steps.size})" else "История шагов (${steps.size})")
            }
            if (showHistory) {
                Card(shape = CardRadius, colors = remDocCardColors(), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        steps.forEach { st ->
                            Text("Шаг ${st.number}: ${st.label}", style = MaterialTheme.typography.titleSmall)
                            Text(st.result.summary, style = MaterialTheme.typography.bodySmall, color = RemDocColors.Muted)
                        }
                    }
                }
            }
        }
    }
}
