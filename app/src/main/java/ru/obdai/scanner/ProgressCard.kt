package ru.obdai.scanner

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

private val AI_STAGES = listOf(
    "Собираю параметры и коды в снимок...",
    "Передаю данные на сервер...",
    "Сопоставляю цифры с типом двигателя...",
    "Проверяю вероятные причины...",
    "Формирую понятный план действий..."
)

@Composable
fun AnalysisProgressCard(active: Boolean, fallbackText: String) {
    var elapsed by remember(active) { mutableIntStateOf(0) }
    LaunchedEffect(active) {
        while (active) {
            delay(1000)
            elapsed += 1
        }
    }
    val title = if (active) AI_STAGES[(elapsed / 5).coerceAtMost(AI_STAGES.lastIndex)] else fallbackText
    val hint = if (active) {
        "Прошло $elapsed сек • обычно занимает 15–40 сек"
    } else {
        "Прошло $elapsed сек"
    }
    Card(shape = CardRadius, colors = remDocCardColors(), modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(22.dp),
                strokeWidth = 2.5.dp,
                color = RemDocColors.Primary
            )
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.bodyMedium)
                Text(hint, style = MaterialTheme.typography.bodySmall, color = RemDocColors.Muted)
            }
        }
    }
}
