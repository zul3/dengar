package com.zul3.dengar.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/** Dengar brand: deep teal, warm coral, soft cream. */
object Brand {
    val Teal = Color(0xFF0E6F6E)
    val TealLight = Color(0xFF4FB3AE)
    val Coral = Color(0xFFFF7A59)
    val Cream = Color(0xFFFFF4E6)
    val Paper = Color(0xFFFBF8F3)
    val Ink = Color(0xFF13201F)
    val Night = Color(0xFF0E1817)
}

private val Light = lightColorScheme(
    primary = Brand.Teal,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFCDEBE8),
    onPrimaryContainer = Color(0xFF00201F),
    secondary = Brand.Coral,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFFFDBD1),
    onSecondaryContainer = Color(0xFF3A0B00),
    background = Brand.Paper,
    onBackground = Brand.Ink,
    surface = Brand.Paper,
    onSurface = Brand.Ink,
    surfaceVariant = Color(0xFFEDE7DE),
    onSurfaceVariant = Color(0xFF4F5654),
    surfaceContainer = Color(0xFFF3EEE7),
    surfaceContainerHigh = Color(0xFFEDE7DE),
    outline = Color(0xFF8A918F),
)

private val Dark = darkColorScheme(
    primary = Brand.TealLight,
    onPrimary = Color(0xFF003735),
    primaryContainer = Color(0xFF00504E),
    onPrimaryContainer = Color(0xFFCDEBE8),
    secondary = Brand.Coral,
    onSecondary = Color(0xFF3A0B00),
    secondaryContainer = Color(0xFF7A2E17),
    onSecondaryContainer = Color(0xFFFFDBD1),
    background = Brand.Night,
    onBackground = Color(0xFFE6EEEC),
    surface = Brand.Night,
    onSurface = Color(0xFFE6EEEC),
    surfaceVariant = Color(0xFF26302F),
    onSurfaceVariant = Color(0xFFB9C2C0),
    surfaceContainer = Color(0xFF172221),
    surfaceContainerHigh = Color(0xFF1F2B2A),
    outline = Color(0xFF7D8785),
)

private val Type = Typography().run {
    copy(
        titleLarge = titleLarge.copy(fontWeight = FontWeight.Bold),
        titleMedium = titleMedium.copy(fontSize = 17.sp, fontWeight = FontWeight.SemiBold),
        bodyMedium = bodyMedium.copy(fontSize = 15.sp),
        headlineSmall = TextStyle(fontSize = 24.sp, lineHeight = 32.sp, fontWeight = FontWeight.Bold),
    )
}

@Composable
fun DengarTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) Dark else Light,
        typography = Type,
        content = content,
    )
}
