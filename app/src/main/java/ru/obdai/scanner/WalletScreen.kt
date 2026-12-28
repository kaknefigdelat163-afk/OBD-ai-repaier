package ru.obdai.scanner

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

private const val LEGAL_BASE_URL = "https://obd-ai-proxy.kaknefigdelat163.workers.dev"

private fun shareTransferCode(context: Context, code: String) {
    val text = "Код переноса кошелька RemDoc: $code (сохраните в VK, MAX или Заметки, чтобы не потерять баланс при замене телефона)"
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, "Код переноса RemDoc")
        putExtra(Intent.EXTRA_TEXT, text)
    }
    context.startActivity(Intent.createChooser(intent, "Сохранить код переноса"))
}

private fun openLegalUrl(context: Context, path: String) {
    runCatching {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(LEGAL_BASE_URL + path))
        context.startActivity(intent)
    }.onFailure {
        Toast.makeText(context, "Не удалось открыть ссылку — нет браузера", Toast.LENGTH_SHORT).show()
    }
}

@Composable
fun WalletScreen(
    deviceId: String,
    wallet: WalletState?,
    savedSessionIds: Set<String>,
    onOpenSavedSession: (String) -> Unit,
    onWalletUpdated: (WalletState) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var promoInput by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf("") }
    var noteIsError by remember { mutableStateOf(false) }
    var transferInput by remember { mutableStateOf("") }
    var transferLoading by remember { mutableStateOf(false) }
    var transferNote by remember { mutableStateOf("") }
    var transferIsError by remember { mutableStateOf(false) }
    var saveCodePrompt by remember { mutableStateOf<WalletState?>(null) }
    val isVip = wallet?.isVip == true
    val myCode = wallet?.transferCode.orEmpty()

    saveCodePrompt?.let { st ->
        val codeToSave = st.transferCode.ifBlank { myCode }
        AlertDialog(
            onDismissRequest = { saveCodePrompt = null },
            containerColor = RemDocColors.Card,
            title = { Text("Сохраните код переноса") },
            text = {
                Text(
                    buildString {
                        append(if (st.isVip) "Безлимитный VIP-доступ активирован. " else "На счёте ${st.balance} ₽. ")
                        if (codeToSave.isNotBlank()) {
                            append("Чтобы не потерять доступ при замене или потере телефона, сохраните код переноса: $codeToSave")
                        }
                    },
                    style = MaterialTheme.typography.bodySmall
                )
            },
            dismissButton = { TextButton(onClick = { saveCodePrompt = null }) { Text("Позже") } },
            confirmButton = {
                Button(onClick = {
                    if (codeToSave.isNotBlank()) shareTransferCode(context, codeToSave)
                    saveCodePrompt = null
                }) { Text("Сохранить код") }
            }
        )
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Text("Кошелёк RemDoc", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = RemDocColors.Ink)
            TextButton(onClick = onBack) { Text("Назад") }
        }
        Box(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(Brush.horizontalGradient(listOf(Color(0xFF0F172A), RemDocColors.DeepBlue)))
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
                        "1 глубокая диагностика со всеми шагами = ${wallet?.price ?: 49} ₽"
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
                                    saveCodePrompt = updated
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
                        color = if (noteIsError) RemDocColors.Danger else RemDocColors.OkDot
                    )
                }
            }
        }
        Card(shape = CardRadius, colors = remDocCardColors(), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Перенос кошелька на другой телефон", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = RemDocColors.Ink)
                if (myCode.isNotBlank()) {
                    Surface(
                        shape = FieldRadius,
                        color = RemDocColors.InputFill,
                        border = BorderStroke(1.dp, RemDocColors.Border),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("Ваш код переноса:", fontSize = 12.sp, color = RemDocColors.Muted)
                            Text(myCode, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = RemDocColors.Primary)
                        }
                    }
                    OutlinedButton(
                        shape = FieldRadius,
                        onClick = { shareTransferCode(context, myCode) },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Сохранить в мессенджер / заметки") }
                }
                HorizontalDivider(color = RemDocColors.Border)
                Text("Восстановить баланс со старого телефона:", fontSize = 12.5.sp, fontWeight = FontWeight.Medium, color = RemDocColors.Ink)
                OutlinedTextField(
                    value = transferInput,
                    onValueChange = { transferInput = it; transferNote = "" },
                    enabled = !transferLoading,
                    placeholder = { Text("Например: RD-7F3A-91C2", fontSize = 13.sp) },
                    shape = FieldRadius,
                    colors = remDocFieldColors(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    enabled = !transferLoading && transferInput.isNotBlank(),
                    shape = FieldRadius,
                    onClick = {
                        transferLoading = true; transferNote = ""; transferIsError = false
                        scope.launch {
                            runCatching { AiClient.transferWallet(deviceId, transferInput) }
                                .onSuccess { updated ->
                                    onWalletUpdated(updated)
                                    transferInput = ""
                                    transferIsError = false
                                    transferNote = updated.message.ifBlank { "Баланс успешно перенесён!" }
                                }
                                .onFailure { err ->
                                    transferIsError = true
                                    transferNote = err.message ?: "Не удалось перенести баланс"
                                }
                            transferLoading = false
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text(if (transferLoading) "Переношу..." else "Перенести счёт") }
                if (transferNote.isNotEmpty()) {
                    Text(
                        transferNote,
                        fontSize = 12.5.sp,
                        color = if (transferIsError) RemDocColors.Danger else RemDocColors.OkDot
                    )
                }
                Text(
                    "Если старый телефон утерян и вы не помните код: откройте VK, MAX или Заметки, введите в поиске слово RemDoc — вы найдёте сохранённое сообщение с кодом переноса.",
                    fontSize = 11.5.sp,
                    lineHeight = 16.sp,
                    color = RemDocColors.Muted
                )
            }
        }
        Card(shape = CardRadius, colors = remDocCardColors(), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Тарифы", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = RemDocColors.Ink)
                Text(
                    "При первом запуске начислен 1 бесплатный разбор (49 ₽). Онлайн-пополнение картой и СБП откроется после завершения тестирования.",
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
                HorizontalDivider(color = RemDocColors.Border)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        "Пользовательское соглашение (Оферта) ›",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = RemDocColors.Primary,
                        modifier = Modifier.clickable { openLegalUrl(context, "/offer") }.padding(vertical = 4.dp)
                    )
                    Text(
                        "Политика конфиденциальности ›",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = RemDocColors.Primary,
                        modifier = Modifier.clickable { openLegalUrl(context, "/privacy") }.padding(vertical = 4.dp)
                    )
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
                        val isDiagTx = item.sessionId.isNotBlank()
                        val hasSaved = isDiagTx && item.sessionId in savedSessionIds
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .let { m ->
                                    if (isDiagTx) {
                                        m.clickable {
                                            if (hasSaved) {
                                                onOpenSavedSession(item.sessionId)
                                            } else {
                                                Toast.makeText(context, "Разбор удалён с устройства", Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                    } else m
                                }
                                .padding(vertical = 4.dp),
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
                            val isVipTx = item.amount == 0 && item.title.contains("VIP")
                            val sign = if (item.amount > 0) "+" else ""
                            val col = if (item.amount > 0 || isVipTx) RemDocColors.OkDot else RemDocColors.Ink
                            Text(
                                if (isVipTx) "VIP" else "$sign${item.amount} ₽",
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = col
                            )
                        }
                    }
                }
            }
        }
    }
}
