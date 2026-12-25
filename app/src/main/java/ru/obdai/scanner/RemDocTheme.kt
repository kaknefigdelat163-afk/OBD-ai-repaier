package ru.obdai.scanner

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CardColors
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SelectableChipColors
import androidx.compose.material3.TextFieldColors
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

object RemDocColors {
    val Background = Color(0xFFF3F4F6)
    val Card = Color(0xFFFFFFFF)
    val InputFill = Color(0xFFF8F9FA)
    val Border = Color(0xFFE5E7EB)
    val Primary = Color(0xFF1D4ED8)
    val SoftBlue = Color(0xFFDBEAFE)
    val DeepBlue = Color(0xFF1E3A8A)
    val TintBlue = Color(0xFFEFF6FF)
    val Ink = Color(0xFF18181B)
    val Muted = Color(0xFF6B7280)
    val OkDot = Color(0xFF16A34A)
    val Warn = Color(0xFFD97706)
    val Danger = Color(0xFFB91C1C)
    val DangerBg = Color(0xFFFEF2F2)
}

val CardRadius = RoundedCornerShape(16.dp)
val FieldRadius = RoundedCornerShape(12.dp)

@Composable
fun RemDocTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = lightColorScheme(
            primary = RemDocColors.Primary,
            onPrimary = Color.White,
            primaryContainer = RemDocColors.SoftBlue,
            onPrimaryContainer = RemDocColors.DeepBlue,
            secondary = RemDocColors.Primary,
            onSecondary = Color.White,
            secondaryContainer = RemDocColors.SoftBlue,
            onSecondaryContainer = RemDocColors.DeepBlue,
            tertiary = RemDocColors.DeepBlue,
            onTertiary = Color.White,
            background = RemDocColors.Background,
            onBackground = RemDocColors.Ink,
            surface = RemDocColors.Card,
            onSurface = RemDocColors.Ink,
            surfaceVariant = RemDocColors.InputFill,
            onSurfaceVariant = RemDocColors.Muted,
            surfaceContainerLowest = RemDocColors.Card,
            surfaceContainerLow = RemDocColors.InputFill,
            surfaceContainer = RemDocColors.Card,
            surfaceContainerHigh = RemDocColors.TintBlue,
            surfaceContainerHighest = RemDocColors.Border,
            outline = RemDocColors.Border,
            outlineVariant = RemDocColors.Border,
            error = RemDocColors.Danger,
            onError = Color.White,
            errorContainer = RemDocColors.DangerBg,
            onErrorContainer = Color(0xFF991B1B)
        ),
        content = content
    )
}

@Composable
fun remDocCardColors(): CardColors = CardDefaults.cardColors(
    containerColor = RemDocColors.Card,
    contentColor = RemDocColors.Ink
)

@Composable
fun remDocFieldColors(): TextFieldColors = OutlinedTextFieldDefaults.colors(
    focusedContainerColor = RemDocColors.InputFill,
    unfocusedContainerColor = RemDocColors.InputFill,
    disabledContainerColor = RemDocColors.InputFill,
    errorContainerColor = RemDocColors.InputFill,
    focusedBorderColor = RemDocColors.Primary,
    unfocusedBorderColor = RemDocColors.Border,
    disabledBorderColor = RemDocColors.Border,
    errorBorderColor = RemDocColors.Danger,
    focusedLabelColor = RemDocColors.Primary,
    unfocusedLabelColor = RemDocColors.Muted,
    errorLabelColor = RemDocColors.Danger,
    focusedTextColor = RemDocColors.Ink,
    unfocusedTextColor = RemDocColors.Ink,
    disabledTextColor = RemDocColors.Muted,
    focusedPlaceholderColor = RemDocColors.Muted,
    unfocusedPlaceholderColor = RemDocColors.Muted
)

@Composable
fun remDocChipColors(): SelectableChipColors = FilterChipDefaults.filterChipColors(
    containerColor = RemDocColors.Card,
    labelColor = RemDocColors.Ink,
    selectedContainerColor = RemDocColors.SoftBlue,
    selectedLabelColor = RemDocColors.DeepBlue,
    disabledContainerColor = RemDocColors.InputFill,
    disabledLabelColor = RemDocColors.Muted,
    disabledSelectedContainerColor = RemDocColors.SoftBlue.copy(alpha = 0.6f),
    disabledSelectedLabelColor = RemDocColors.DeepBlue.copy(alpha = 0.7f)
)
