package ru.obdai.scanner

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
    val msg = err.message.orEmpty()
    val low = msg.lowercase()
    return when {
        "permission" in low || "bluetooth_connect" in low ->
            "Нет разрешения Bluetooth — разрешите доступ к устройствам рядом в настройках телефона."
        "socket" in low || "connect" in low || "closed" in low || "broken pipe" in low || "timeout" in low || err is IOException ->
            "Не удалось связаться с адаптером. Проверьте, что включено зажигание, адаптер плотно вставлен в разъём OBD-II и выбран в Bluetooth телефона."
        "no data" in low || "unable to connect" in low ->
            "Адаптер подключён, но ЭБУ автомобиля не отвечает. Убедитесь, что зажигание включено (положение ON)."
        else -> msg.ifBlank { "Ошибка обмена с адаптером OBD-II — проверьте подключение и повторите." }
    }
}

fun buildDemoSnapshot(carLabel: String, durationSec: Int = 15): JSONObject {
    fun m(pid: String, label: String, min: Double, max: Double, avg: Double, unit: String) =
        JSONObject()
            .put("pid", pid)
            .put("label", label)
            .put("min", min)
            .put("max", max)
            .put("avg", avg)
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
        .put("car", carLabel.ifBlank { "Демо-автомобиль 2.0 Бензин" })
        .put("window_sec", durationSec)
        .put("stored_dtc", JSONArray().put("P0171"))
        .put("pending_dtc", JSONArray())
        .put("metrics", metrics)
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
        confirmButton = {},
        text = {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    Modifier.fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(Brush.horizontalGradient(listOf(Color(0xFF0F172A), Color(0xFF1E3A8A))))
                        .padding(14.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Surface(color = Color.White.copy(alpha = 0.16f), shape = RoundedCornerShape(12.dp)) {
                                Icon(
                                    painterResource(R.drawable.ic_nav_diag),
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.padding(8.dp).size(22.dp)
                                )
                            }
                            Column {
                                Text("ИНСТРУКЦИЯ ПО ЗАПУСКУ", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color.White)
                                Text("Диагностика через адаптер OBD-II (ELM327)", fontSize = 12.sp, color = Color(0xFF93C5FD))
                            }
                        }
                        Text(
                            "Глубокая диагностика двигателя в разных режимах с учётом поведения авто и истории ремонтов.",
                            fontSize = 12.sp,
                            lineHeight = 16.sp,
                            color = Color.White.copy(alpha = 0.88f)
                        )
                    }
                }
                listOf(
                    "Вставь адаптер OBD-II (ELM327 или совместимый) в разъём авто, включи зажигание и подключи его в Bluetooth телефона.",
                    "Укажи автомобиль, двигатель, условия и опиши поведение машины своими словами.",
                    "Запусти проверку.\nПоказания датчиков и коды ошибок всегда бесплатны во вкладках «Датчики» и «Ошибки»."
                ).forEachIndexed { idx, step ->
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Top) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.size(22.dp).clip(CircleShape).background(Color(0xFFDBEAFE))
                        ) {
                            Text("${idx + 1}", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color(0xFF1E3A8A))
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
        title = { Text("Как подключить OBD-II адаптер") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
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
                        "Примечание: адаптеры версии v2.1 часто не поддерживают часть протоколов ЭБУ. Для стабильной работы рекомендуется версия v1.5.",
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
