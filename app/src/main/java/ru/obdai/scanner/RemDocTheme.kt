package ru.obdai.scanner

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CardColors
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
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
    val Ink = Color(0xFF18181B)
    val Muted = Color(0xFF6B7280)
    val OkDot = Color(0xFF16A34A)
}

val CardRadius = RoundedCornerShape(16.dp)
val FieldRadius = RoundedCornerShape(12.dp)

@Composable
fun RemDocTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = lightColorScheme(
            primary = RemDocColors.Primary,
            onPrimary = Color.White,
            background = RemDocColors.Background,
            onBackground = RemDocColors.Ink,
            surface = RemDocColors.Card,
            onSurface = RemDocColors.Ink,
            surfaceVariant = RemDocColors.InputFill,
            onSurfaceVariant = RemDocColors.Muted,
            outline = RemDocColors.Border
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
    focusedBorderColor = RemDocColors.Primary,
    unfocusedBorderColor = RemDocColors.Border,
    focusedTextColor = RemDocColors.Ink,
    unfocusedTextColor = RemDocColors.Ink,
    focusedPlaceholderColor = RemDocColors.Muted,
    unfocusedPlaceholderColor = RemDocColors.Muted
)
