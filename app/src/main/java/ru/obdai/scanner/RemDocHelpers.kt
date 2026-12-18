package ru.obdai.scanner
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import org.json.JSONArray
import org.json.JSONObject
fun friendlyObdError(err: Throwable?): String {
    val raw = err?.message.orEmpty()
    val low = raw.lowercase()
    return when {
        listOf("read failed", "socket might closed", "timeout", "timed out").any { it in low } ->
            "Нет связи с адаптером ELM327. Проверьте, что он вставлен в разъём автомобиля и включено зажигание."
        listOf("connection refused", "host is down", "unable to connect").any { it in low } ->
            "Адаптер не отвечает. Проверьте питание сканера и Bluetooth на телефоне."
        listOf("broken pipe", "connection reset", "software caused").any { it in low } ->
            "Связь с адаптером прервалась во время опроса. Попробуйте снова."
        "no data" in low ->
            "Адаптер не видит блок управления двигателем — проверьте, включено ли зажигание."
        "bluetooth" in low ->
            "Нет разрешения или выключен Bluetooth на телефоне."
        else -> "Не удалось связаться с адаптером. Проверьте подключение и повторите."
    }
}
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
        .put("car", carInfo.ifBlank { "Автомобиль не указан" })
        .put("battery", "14.2V")
        .put("window_sec", durationSec)
        .put("dtc_stored", JSONArray())
        .put("dtc_pending", JSONArray().put("P0093"))
        .put("freeze_frame", JSONObject())
        .put("metrics", metrics)
}
@Composable
private fun WelcomeStepRow(number: String, text: String) {
    Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.size(22.dp).clip(CircleShape).background(Color(0xFFDBEAFE))
        ) {
            Text(number, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold, color = Color(0xFF1E3A8A))
        }
        Text(text, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
    }
}
@Composable
fun WelcomeDialog(
    dontShowAgain: Boolean,
    onToggleDontShow: (Boolean) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(20.dp), color = Color.White, modifier = Modifier.fillMaxWidth()) {
            Column {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth()
                        .background(Brush.horizontalGradient(listOf(Color(0xFF0F172A), Color(0xFF1E3A8A))))
                        .padding(16.dp)
                ) {
                    Surface(color = Color.White.copy(alpha = 0.14f), shape = RoundedCornerShape(12.dp)) {
                        Icon(
                            painterResource(R.drawable.ic_nav_diag),
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.padding(8.dp).size(20.dp)
                        )
                    }
                    Column {
                        Text("RemDoc", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = Color.White)
                        Text("Помощник диагностики по ELM327", style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.78f))
                    }
                }
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    WelcomeStepRow("1", "Вставь ELM327 в разъём, включи зажигание и добавь адаптер в Bluetooth телефона.")
                    WelcomeStepRow("2", "Укажи машину, условия и опиши проблему своими словами.")
                    WelcomeStepRow("3", "Запусти проверку.\nПоказания и коды ошибок всегда под рукой во вкладках «Датчики» и «Ошибки».")
                    Text(
                        "Рекомендации носят справочный характер и не заменяют очную диагностику. " +
                            "Любые действия с автомобилем выполняй только при наличии опыта и с соблюдением мер безопасности, " +
                            "а при сомнениях обратись на СТО.",
                        style = MaterialTheme.typography.bodySmall,
                        color = RemDocColors.Muted
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().clickable { onToggleDontShow(!dontShowAgain) }
                    ) {
                        Checkbox(checked = dontShowAgain, onCheckedChange = onToggleDontShow)
                        Text("Больше не показывать", style = MaterialTheme.typography.bodySmall)
                    }
                    Button(onClick = onConfirm, shape = FieldRadius, modifier = Modifier.fillMaxWidth()) {
                        Text("Начать")
                    }
                }
            }
        }
    }
}
@Composable
fun ConnectHelpDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Подключение ELM327") },
        text = {
            Text(
                "1. Вставь адаптер в разъём диагностики и включи зажигание.\n" +
                    "2. Добавь адаптер в настройках Bluetooth телефона (PIN 1234 или 0000).\n" +
                    "3. Нажми «Подключить» на плашке адаптера.\n" +
                    "4. Закрой другие сканеры, чтобы адаптер не был занят.",
                style = MaterialTheme.typography.bodySmall
            )
        },
        confirmButton = { Button(onClick = onDismiss) { Text("Понятно") } }
    )
}
