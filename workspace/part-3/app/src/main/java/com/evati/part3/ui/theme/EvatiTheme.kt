package com.evati.part3.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val LightColors = lightColorScheme(
    primary = Color(0xFF0F4C81),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD5E4F7),
    secondary = Color(0xFF00796B),
    secondaryContainer = Color(0xFFC8EFEA),
    tertiary = Color(0xFFB71C1C),
    tertiaryContainer = Color(0xFFFFDAD6),
    error = Color(0xFFBA1A1A),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF9ECAFF),
    onPrimary = Color(0xFF003258),
    primaryContainer = Color(0xFF00497D),
    secondary = Color(0xFF80CBC4),
    secondaryContainer = Color(0xFF005048),
    tertiary = Color(0xFFFFB4AB),
    tertiaryContainer = Color(0xFF93000A),
)

/**
 * Shared Evati Material 3 theme matching Part 1's safety-blue, teal, and emergency-red palette.
 */
@Composable
fun EvatiTheme(
    darkTheme: Boolean = false,
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        content = content,
    )
}
