package ru.obdai.scanner

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

@Composable
fun WalletScreen(
    deviceId: String,
    wallet: WalletState?,
    savedSessionIds: Set<String>,
    onOpenSavedSession: (String) -> Unit,
    onWalletUpdated: (WalletState) -> Unit,
    onBack: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var promoInput by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf("") }
    var noteIsError by remember { mutableStateOf(false) }
    val isVip = wallet?.isVip == true

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Text("Кошелёк RemDoc", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = RemDocColors.Ink)
            TextButton(onClick = onBack) { Text("Назад") }
        }
        Box(
            Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(Brush.horizontalGradient(listOf(Color(0xFF0F172A), Color(0xFF1E3A8A))))
                .padding(16.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    if (isVip) "Статус аккаунта" else "Доступный баланс",
                    fontSize = 12.sp,
                    color = Color.White.copy(alpha = 0.78f)
                )
                Text(
                    if (isVip) "Безлимит (VIP)" else "${wallet?.balance ?: 49} ₽",
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (isVip) Color(0xFF4ADE80) else Color.White
                )
                Text(
                    if (isVip) {
                        "Безлимитный доступ по мастер-промокоду • остаток счёта: ${wallet?.balance ?: 49} ₽"
                    } else {
                        "1 полная диагностика со всеми шагами = ${wallet?.price ?: 49} ₽"
                    },
                    fontSize = 12.sp,
                    color = Color(0xFF93C5FD)
                )
            }
        }
        Card(shape = CardRadius, colors = remDocCardColors(), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Активация промокода", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = RemDocColors.Ink)
                Text(
                    "Введите подарочный или партнёрский промокод (можно кириллицей или латиницей):",
                    fontSize = 12.5.sp,
                    lineHeight = 17.sp,
                    color = RemDocColors.Muted
                )
                OutlinedTextField(
                    value = promoInput,
                    onValueChange = { promoInput = it; note = "" },
                    enabled = !loading,
                    placeholder = { Text("Введите промокод", fontSize = 13.sp) },
                    shape = FieldRadius,
                    colors = remDocFieldColors(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    enabled = !loading && promoInput.isNotBlank(),
                    shape = FieldRadius,
                    onClick = {
                        loading = true; note = ""; noteIsError = false
                        scope.launch {
                            runCatching { AiClient.redeemPromo(deviceId, promoInput) }
                                .onSuccess { updated ->
                                    onWalletUpdated(updated)
                                    promoInput = ""
                                    noteIsError = false
                                    note = updated.message.ifBlank { "Промокод успешно активирован!" }
                                }
                                .onFailure { err ->
                                    noteIsError = true
                                    note = err.message ?: "Не удалось активировать промокод"
                                }
                            loading = false
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text(if (loading) "Проверяю..." else "Активировать промокод") }
                if (note.isNotEmpty()) {
                    Text(
                        note,
                        fontSize = 12.5.sp,
                        color = if (noteIsError) Color(0xFFB91C1C) else Color(0xFF16A34A)
                    )
                }
            }
        }
        Card(shape = CardRadius, colors = remDocCardColors(), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Тарифы", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = RemDocColors.Ink)
                Text(
                    "При первом запуске начислено 49 ₽. Онлайн-пополнение картой и СБП откроется после завершения тестирования.",
                    fontSize = 12.5.sp,
                    lineHeight = 17.sp,
                    color = RemDocColors.Muted
                )
                listOf(
                    Triple("1 диагностика", "49 ₽", "Полный разбор + уточнения"),
                    Triple("3 диагностики", "119 ₽", "Выгода 28 ₽ • ~40 ₽ за проверку"),
                    Triple("10 диагностик", "299 ₽", "Для гаража и автоподбора • ~30 ₽")
                ).forEach { (title, price, sub) ->
                    Surface(
                        shape = FieldRadius,
                        color = RemDocColors.InputFill,
                        border = BorderStroke(1.dp, RemDocColors.Border),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = RemDocColors.Ink)
                                Text(sub, fontSize = 12.sp, color = RemDocColors.Muted)
                            }
                            Text(price, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = RemDocColors.Primary)
                        }
                    }
                }
            }
        }
        Card(shape = CardRadius, colors = remDocCardColors(), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("История операций", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = RemDocColors.Ink)
                val list = wallet?.tx.orEmpty()
                if (list.isEmpty()) {
                    Text("Операций пока нет.", fontSize = 12.5.sp, color = RemDocColors.Muted)
                } else {
                    list.forEachIndexed { idx, item ->
                        if (idx > 0) HorizontalDivider(color = RemDocColors.Border)
                        val hasSaved = item.sessionId.isNotBlank() && item.sessionId in savedSessionIds
                        val isDiagTx = item.sessionId.isNotBlank()
                        Row(
                            Modifier.fillMaxWidth()
                                .let { m -> if (isDiagTx) m.clickable { onOpenSavedSession(item.sessionId) } else m }
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(item.title, fontSize = 13.sp, color = RemDocColors.Ink)
                                Text(
                                    buildString {
                                        append(item.date)
                                        if (hasSaved) append(" • Открыть разбор ›")
                                        else if (isDiagTx) append(" • Разбор удалён")
                                    },
                                    fontSize = 11.sp,
                                    color = if (hasSaved) RemDocColors.Primary else RemDocColors.Muted
                                )
                            }
                            val sign = if (item.amount > 0) "+" else ""
                            val col = if (item.amount > 0) Color(0xFF16A34A) else RemDocColors.Ink
                            Text(
                                if (item.amount == 0 && item.title.contains("VIP")) "VIP" else "$sign${item.amount} ₽",
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (item.amount == 0 && item.title.contains("VIP")) Color(0xFF16A34A) else col
                            )
                        }
                    }
                }
            }
        }
    }
}
