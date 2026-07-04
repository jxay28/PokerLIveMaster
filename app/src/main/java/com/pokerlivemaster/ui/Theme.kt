package com.pokerlivemaster.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val PokerColors = darkColorScheme(
    primary = Color(0xFFD9B84F),
    onPrimary = Color(0xFF13251F),
    secondary = Color(0xFF7CC6A4),
    background = Color(0xFF062D22),
    surface = Color(0xFF0B3C2D),
    surfaceVariant = Color(0xFF164A39),
    onBackground = Color(0xFFF8F3DF),
    onSurface = Color(0xFFF8F3DF)
)

@Composable
fun PokerTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = PokerColors,
        typography = MaterialTheme.typography,
        content = content
    )
}
