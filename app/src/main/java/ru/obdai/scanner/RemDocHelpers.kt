package ru.obdai.scanner

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.json.JSONArray
import org.json.JSONObject

private fun demoMetric(pid: String, unit: String, min: Double, max: Double, avg: Double): JSONObject =
    JSONObject()
        .put("pid", pid).put("unit", unit).put("n", 39)
        .put("min", min).put("max", max).put("avg", avg).put("span", max - min)

fun buildDemoSnapshot(carInfo: String, durationSec: Int): JSONObject {
    val metrics = JSONArray()
        .put(demoMetric("rpm", "rpm", 640.5, 721.75, 668.35))
        .put(demoMetric("load", "%", 11.76, 20.78, 15.8))
        .put(demoMetric("coolant", "C", 40.0, 40.0, 40.0))
        .put(demoMetric("iat", "C", 4.0, 4.0, 4.0))
        .put(demoMetric("map", "kPa", 103.0, 106.0, 104.2))
        .put(demoMetric("maf", "g/s", 9.85, 18.78, 13.4))
        .put(demoMetric("rail_press", "kPa", 26870.0, 29370.0, 28292.29))
    return JSONObject()
        .put("car", carInfo.ifBlank { "Nissan Pathfinder R51 2.5 dCi 190 hp" })
        .put("battery", "14.2V")
        .put("window_sec", durationSec)
        .put("dtc_stored", JSONArray())
        .put("dtc_pending", JSONArray().put("P0093"))
        .put("freeze_frame", JSONObject())
        .put("metrics", metrics)
}

@Composable
fun WelcomeDialog(
    dontShowAgain: Boolean,
    onToggleDontShow: (Boolean) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Добро пожаловать в RemDoc") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "1. Вставь ELM327 в разъём, включи зажигание и спарь в Bluetooth.\n" +
                        "2. Подключи адаптер и при необходимости включи «Автомобиль не заводится».\n" +
                        "3. Опиши машину и всю историю проблемы своими словами.\n" +
                        "4. Нажми «Проверить автомобиль» и следуй подсказкам.",
                    style = MaterialTheme.typography.bodySmall
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().clickable { onToggleDontShow(!dontShowAgain) }
                ) {
                    Checkbox(checked = dontShowAgain, onCheckedChange = onToggleDontShow)
                    Text("Больше не показывать", style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = { Button(onClick = onConfirm) { Text("ОК") } }
    )
}

@Composable
fun ConnectHelpDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Подключение ELM327") },
        text = {
            Text(
                "1. Вставь адаптер в разъём диагностики и включи зажигание.\n" +
                    "2. В настройках Bluetooth телефона спарь устройство (PIN 1234 или 0000).\n" +
                    "3. Нажми «Подключить» на плашке адаптера.\n" +
                    "4. Закрой другие сканеры, чтобы адаптер не был занят.",
                style = MaterialTheme.typography.bodySmall
            )
        },
        confirmButton = { Button(onClick = onDismiss) { Text("Понятно") } }
    )
}
