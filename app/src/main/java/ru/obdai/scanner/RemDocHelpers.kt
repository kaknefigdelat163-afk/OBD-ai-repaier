package ru.obdai.scanner

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.unit.sp
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

fun friendlyObdError(err: Throwable): String {
    if (err is EcuUnreachableException) return err.message.orEmpty()
    val msg = err.message.orEmpty()
    val low = msg.lowercase()
    return when {
        "прерван" in low ->
            "Запись остановлена."
        "выключен" in low || "bluetooth is off" in low || "disabled" in low ->
            "Bluetooth на телефоне выключен — включите его и повторите подключение."
        "permission" in low || "bluetooth_connect" in low ->
            "Нет разрешения Bluetooth — разрешите доступ к устройствам рядом в настройках телефона."
        listOf("read failed", "socket might closed", "timeout", "timed out").any { it in low } ->
            "Нет связи с адаптером OBD-II. Проверьте, что он плотно вставлен в разъём автомобиля и включено зажигание."
        listOf("connection refused", "host is down", "unable to connect").any { it in low } ->
            "Адаптер не отвечает. Проверьте питание сканера и Bluetooth на телефоне."
        listOf("broken pipe", "connection reset", "software caused").any { it in low } ->
            "Связь с адаптером прервалась во время опроса. Проверьте контакт в разъёме и попробуйте снова."
        "no data" in low ->
            "Адаптер подключён, но ЭБУ автомобиля не отвечает. Убедитесь, что зажигание включено (положение ON)."
        "bluetooth" in low ->
            "Проверьте, что Bluetooth включён и выдано разрешение на доступ к устройствам рядом."
        err is IOException ->
            msg.ifBlank { "Не удалось связаться с адаптером. Проверьте подключение и повторите." }
        else ->
            msg.ifBlank { "Ошибка обмена с адаптером OBD-II — проверьте подключение и повторите." }
    }
}

fun buildDemoSnapshot(carLabel: String, durationSec: Int = 15): JSONObject {
    fun m(pid: String, label: String, min: Double, max: Double, avg: Double, unit: String, n: Int = 24) =
        JSONObject()
            .put("pid", pid)
            .put("label", label)
            .put("n", n)
            .put("min", min)
            .put("max", max)
            .put("avg", avg)
            .put("span", kotlin.math.round((max - min) * 100.0) / 100.0)
            .put("unit", unit)

    val metrics = JSONArray()
        .put(m("rpm", "Обороты двигателя", 740.0, 2150.0, 920.0, "об/мин"))
        .put(m("coolant", "Температура ОЖ", 88.0, 91.0, 89.5, "°C"))
        .put(m("load", "Расчётная нагрузка", 21.0, 68.0, 31.4, "%"))
        .put(m("stft_b1", "Краткосроч. коррекция Б1", -3.1, 14.8, 6.2, "%"))
        .put(m("ltft_b1", "Долгосроч. коррекция Б1", 11.7, 12.5, 12.1, "%"))
        .put(m("map", "Давление во впуске MAP", 0.32, 0.89, 0.44, "бар"))
        .put(m("maf", "Расход воздуха MAF", 2.4, 18.6, 5.1, "г/с"))
        .put(m("throttle", "Положение дросселя", 12.5, 38.0, 16.2, "%"))
        .put(m("timing", "Угол зажигания", 6.5, 24.0, 11.0, "°"))
        .put(m("ctrl_mod_v", "Напряжение модуля ЭБУ", 13.9, 14.2, 14.1, "В"))

    return JSONObject()
        .put("demo_mode", true)
        .put("mode", "running")
        .put("battery", "14.1 В")
        .put("car", carLabel.ifBlank { "Демо-автомобиль 2.0 (Бензин)" })
        .put("vin", "TESTDEMO000000001")
        .put("window_sec", durationSec)
        .put("stored_dtc", JSONArray().put("P0171"))
        .put("pending_dtc", JSONArray())
        .put("metrics", metrics)
}

fun buildShareReportText(
    car: String,
    vin: String,
    date: String,
    symptom: String,
    steps: List<SessionStep>,
    snapshotJson: String = ""
): String = buildString {
    appendLine("Отчёт диагностики RemDoc")
    if (date.isNotBlank()) appendLine("Дата: $date")
    appendLine("Автомобиль: ${car.ifBlank { "не указан" }}")
    if (vin.isNotBlank()) appendLine("VIN: $vin")
    if (symptom.isNotBlank()) appendLine("Описание: $symptom")

    if (snapshotJson.isNotBlank()) {
        runCatching { JSONObject(snapshotJson) }.getOrNull()?.let { snap ->
            val stored = snap.optJSONArray("stored_dtc").toCodeList()
            val pending = snap.optJSONArray("pending_dtc").toCodeList()
            val erased = snap.optJSONArray("erased_before_scan").toCodeList()
            val battery = snap.optString("battery").trim()
            if (stored.isNotEmpty() || pending.isNotEmpty() || erased.isNotEmpty()) {
                appendLine()
                appendLine("Коды ошибок (OBD-II):")
                if (stored.isNotEmpty()) appendLine("• Активные: ${stored.joinToString(", ")}")
                if (pending.isNotEmpty()) appendLine("• Ожидающие: ${pending.joinToString(", ")}")
                if (erased.isNotEmpty()) appendLine("• Сброшенные до замера: ${erased.joinToString(", ")}")
            }
            val metrics = snap.optJSONArray("metrics")
            if (battery.isNotBlank() || (metrics != null && metrics.length() > 0)) {
                appendLine()
                appendLine("Ключевые показатели датчиков:")
                if (battery.isNotBlank()) appendLine("• Напряжение бортсети: $battery")
                if (metrics != null) {
                    val limit = minOf(metrics.length(), 10)
                    for (i in 0 until limit) {
                        val m = metrics.optJSONObject(i) ?: continue
                        val label = m.optString("label").ifBlank { m.optString("pid") }
                        val min = m.optDouble("min")
                        val max = m.optDouble("max")
                        val unit = m.optString("unit")
                        if (label.isBlank() || min.isNaN() || max.isNaN()) continue
                        val rangeText = if (min == max) "$min" else "$min–$max"
                        appendLine("• $label: $rangeText $unit".trimEnd())
                    }
                }
            }
        }
    }

    appendLine()
    steps.forEach { st ->
        appendLine("ШАГ ${st.number} — ${st.label}")
        if (st.result.summary.isNotBlank()) {
            appendLine("Вывод: ${st.result.summary}")
        }
        if (st.result.causes.isNotEmpty()) {
            appendLine("Вероятные причины:")
            st.result.causes.forEachIndexed { idx, c ->
                appendLine("${idx + 1}. ${c.title}${if (c.text.isNotBlank()) " — ${c.text}" else ""}")
            }
        }
        val checks = st.result.manualChecks.filterNot { it.startsWith("Рекомендации носят справочный характер") }
        if (checks.isNotEmpty()) {
            appendLine("Рекомендуемые проверки:")
            checks.forEachIndexed { idx, line ->
                appendLine("${idx + 1}. $line")
            }
        }
        appendLine()
    }
    append("Сформировано в приложении RemDoc (справочный материал, не заменяет очную диагностику).")
}

private fun JSONArray?.toCodeList(): List<String> {
    if (this == null) return emptyList()
    return buildList {
        for (i in 0 until length()) {
            val s = optString(i).trim()
            if (s.isNotEmpty()) add(s)
        }
    }
}

fun shareDiagReport(context: Context, text: String) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, "Отчёт диагностики RemDoc")
        putExtra(Intent.EXTRA_TEXT, text)
    }
    context.startActivity(Intent.createChooser(intent, "Отправить отчёт диагностики"))
}

@Composable
fun WelcomeDialog(
    dontShowAgain: Boolean,
    onDontShowChange: (Boolean) -> Unit,
    onStart: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = RemDocColors.Card,
        confirmButton = {},
        text = {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(Brush.horizontalGradient(listOf(Color(0xFF0F172A), RemDocColors.DeepBlue)))
                        .padding(14.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Surface(color = Color.White.copy(alpha = 0.16f), shape = RoundedCornerShape(12.dp)) {
                            Icon(
                                painterResource(R.drawable.ic_nav_diag),
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.padding(8.dp).size(22.dp)
                            )
                        }
                        Column {
                            Text("ИНСТРУКЦИЯ ПО ЗАПУСКУ", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Color.White)
                            Text("Диагностика через адаптер OBD-II (ELM327)", fontSize = 12.sp, color = Color(0xFF93C5FD))
                        }
                    }
                }
                listOf(
                    "Подключение: Вставь адаптер OBD-II (ELM327 или совместимый) в разъём, включи зажигание и выбери его в Bluetooth (VIN считается сам).",
                    "Датчики и ошибки — бесплатно: Для обычного просмотра параметров и чтения/сброса кодов нажми на нужную вкладку внизу.",
                    "Глубокая диагностика: Укажи авто и своими словами подробно опиши проблему (можно голосом, повторный тап на микрофон допишет текст). При сильном морозе или жаре укажи примерную температуру на улице. Заведи мотор и нажми «Записать датчики» на холостом ходу (если не заводится — выбери «Нет» в вопросе «Автомобиль заводится?»).",
                    "Дополнительные замеры: Программа сама назначит проверки в нужных режимах работы двигателя."
                ).forEachIndexed { idx, step ->
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Top) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.size(22.dp).clip(CircleShape).background(RemDocColors.SoftBlue)
                        ) {
                            Text("${idx + 1}", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = RemDocColors.DeepBlue)
                        }
                        Text(step, fontSize = 13.sp, lineHeight = 18.sp, color = RemDocColors.Ink, modifier = Modifier.weight(1f))
                    }
                }
                Text(
                    "Рекомендации носят справочный характер и не заменяют очную диагностику. " +
                        "Любые действия с автомобилем выполняй только при наличии опыта и с соблюдением мер безопасности, " +
                        "а при сомнениях обратись на СТО.",
                    fontSize = 11.5.sp,
                    lineHeight = 16.sp,
                    color = RemDocColors.Muted
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().clickable { onDontShowChange(!dontShowAgain) }
                ) {
                    Checkbox(checked = dontShowAgain, onCheckedChange = onDontShowChange)
                    Text("Больше не показывать", fontSize = 13.sp, color = RemDocColors.Ink)
                }
                Button(
                    onClick = onStart,
                    shape = FieldRadius,
                    modifier = Modifier.fillMaxWidth().height(46.dp)
                ) { Text("Начать", fontWeight = FontWeight.SemiBold) }
            }
        }
    )
}

@Composable
fun ConnectHelpDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = RemDocColors.Card,
        title = { Text("Как подключить OBD-II адаптер") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("1. Вставьте диагностический адаптер (ELM327 v1.5 или совместимый) в разъём OBD-II автомобиля.", fontSize = 13.sp)
                Text("2. Включите зажигание (или заведите двигатель) — на адаптере загорится индикатор питания.", fontSize = 13.sp)
                Text("3. Откройте настройки Bluetooth на телефоне и выполните сопряжение с устройством (обычно OBDII, ELM327, V-LINK или VGATE, PIN-код 1234 или 0000).", fontSize = 13.sp)
                Text("4. Вернитесь в RemDoc, нажмите «Подключить» в шапке и выберите адаптер из списка.", fontSize = 13.sp)
                Surface(
                    shape = FieldRadius,
                    color = RemDocColors.InputFill,
                    border = BorderStroke(1.dp, RemDocColors.Border),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        "Примечание: адаптеры версии v2.1 часто не поддерживают часть протоколов ЭБУ (особенно K-Line). Для стабильной работы рекомендуется версия v1.5.",
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                        color = RemDocColors.Muted,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }
        },
        confirmButton = { Button(onClick = onDismiss) { Text("Понятно") } }
    )
}
