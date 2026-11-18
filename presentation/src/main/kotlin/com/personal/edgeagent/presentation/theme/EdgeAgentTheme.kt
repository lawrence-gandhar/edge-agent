package com.personal.edgeagent.presentation.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext

private val FallbackLight = lightColorScheme()
private val FallbackDark = darkColorScheme()

@Composable
fun EdgeAgentTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = resolveColorScheme(isSystemInDarkTheme()), content = content)
}

@Composable
private fun resolveColorScheme(dark: Boolean): ColorScheme {
    // Dynamic colour needs Android 12 (API 31). Older devices use the static palette.
    val dynamicSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val context = LocalContext.current
    return when {
        dynamicSupported && dark -> dynamicDarkColorScheme(context)
        dynamicSupported -> dynamicLightColorScheme(context)
        dark -> FallbackDark
        else -> FallbackLight
    }
}
