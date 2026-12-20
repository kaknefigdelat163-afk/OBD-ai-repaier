package ru.obdai.scanner

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

private val STAGE_LABELS = listOf(
    "Сверяю ошибки и датчики...",
    "Проверяю топливо и воздух...",
    "Ищу наиболее вероятную причину...",
    "Формирую понятный план действий..."
)

@Composable
fun AnalysisProgressCard(active: Boolean, fallbackText: String) {
    var elapsedSec by remember(active) { mutableIntStateOf(0) }
    LaunchedEffect(active) {
        if (!active) return@LaunchedEffect
        while (true) {
            delay(1000)
            elapsedSec += 1
        }
    }
    val stage = STAGE_LABELS[(elapsedSec / 6).coerceAtMost(STAGE_LABELS.lastIndex)]
    Card(shape = CardRadius, colors = remDocCardColors(), modifier = Modifier.fillMaxWidth()) {
        Row(
            Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.5.dp, color = RemDocColors.Primary)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(if (active) stage else fallbackText, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                if (active) {
                    Text(
                        "Прошло $elapsedSec сек • может занять до 3 минут",
                        style = MaterialTheme.typography.bodySmall,
                        color = RemDocColors.Muted
                    )
                }
            }
        }
    }
}
