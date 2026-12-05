package org.aegisshield.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val Sage = Color(0xFF4A7C59)
private val Coral = Color(0xFFD97757)
private val Light = lightColorScheme(primary = Sage, surface = Color(0xFFF8F9FA), background = Color(0xFFF8F9FA), error = Coral)
private val Dark = darkColorScheme(primary = Color(0xFFA7D2AE), surface = Color(0xFF121619), background = Color(0xFF121619), error = Color(0xFFFFB49C))

@Composable
fun ShieldTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) Dark else Light, content = content)
}
