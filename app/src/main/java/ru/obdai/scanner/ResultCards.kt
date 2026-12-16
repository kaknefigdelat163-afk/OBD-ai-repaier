package ru.obdai.scanner

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
    onRunDemoNextStep: (NextStepSpec) -> Unit
) {
    val latest = steps.lastOrNull() ?: return
    var showSummary by remember(latest.number) { mutableStateOf(false) }
    var showNext by remember(latest.number) { mutableStateOf(false) }
    var showHistory by remember { mutableStateOf(false) }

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
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(latest.result.summary, style = MaterialTheme.typography.bodyMedium)
                    latest.result.causes.forEach { cause ->
                        Text(cause.title, style = MaterialTheme.typography.titleSmall)
                        Text(cause.text, style = MaterialTheme.typography.bodySmall, color = RemDocColors.Muted)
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
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val ns = latest.result.nextStep
                    if (ns.needed) {
                        Text(ns.instruction, style = MaterialTheme.typography.bodyMedium)
                        Button(
                            enabled = !busy,
                            shape = FieldRadius,
                            onClick = { if (hasAdapter) onRunNextStep(ns) else onRunDemoNextStep(ns) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(if (busy) "Идёт запись..." else ns.buttonText)
                        }
                    }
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
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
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
