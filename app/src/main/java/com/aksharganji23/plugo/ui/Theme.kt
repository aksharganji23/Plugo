package com.aksharganji23.plugo.ui

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat

// ---------------- Plugo palette: battery green + amber ----------------
val Brand = Color(0xFF00A86B)
val BrandLight = Color(0xFF3DDC97)
val Amber = Color(0xFFFF9F0A)
val AmberBright = Color(0xFFFFB740)

private val LightColors = lightColorScheme(
    primary = Brand, onPrimary = Color.White,
    primaryContainer = Color(0xFFE3F7EE), onPrimaryContainer = Color(0xFF00351F),
    secondary = Amber, onSecondary = Color(0xFF1A1C21),
    tertiary = Color(0xFF0A84FF),
    background = Color.White, onBackground = Color(0xFF15181D),
    surface = Color.White, onSurface = Color(0xFF15181D),
    surfaceVariant = Color(0xFFEEF3F1), onSurfaceVariant = Color(0xFF5E6670),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFF7FAF9),
    surfaceContainer = Color(0xFFF2F6F4), surfaceContainerHigh = Color(0xFFEBF1EE),
    surfaceContainerHighest = Color(0xFFE4ECE8),
    outline = Color(0xFFC8D1CD), outlineVariant = Color(0xFFE0E7E4),
    error = Color(0xFFD32F2F), onError = Color.White
)

private val DarkColors = darkColorScheme(
    primary = BrandLight, onPrimary = Color(0xFF00301C),
    primaryContainer = Color(0xFF004D31), onPrimaryContainer = Color(0xFFC8F5DF),
    secondary = AmberBright, onSecondary = Color(0xFF2A1700),
    tertiary = Color(0xFF64B5FF),
    background = Color.Black, onBackground = Color(0xFFF1F4F3),
    surface = Color.Black, onSurface = Color(0xFFF1F4F3),
    surfaceVariant = Color(0xFF1E2422), onSurfaceVariant = Color(0xFFA1AAA6),
    surfaceContainerLowest = Color.Black, surfaceContainerLow = Color(0xFF0A0D0C),
    surfaceContainer = Color(0xFF111614), surfaceContainerHigh = Color(0xFF171D1B),
    surfaceContainerHighest = Color(0xFF1E2422),
    outline = Color(0xFF3A4340), outlineVariant = Color(0xFF252C29),
    error = Color(0xFFFF6B6B), onError = Color(0xFF2B0010)
)

data class PlugoColors(
    val isDark: Boolean,
    val brand: Color,
    val brandText: Color,
    val accent: Color,
    val success: Color,
    val warning: Color,
    val danger: Color
)

private val LightP = PlugoColors(false, Brand, Color(0xFF008F5B), Amber, Color(0xFF2E7D32), Color(0xFFE08600), Color(0xFFD32F2F))
private val DarkP = PlugoColors(true, Brand, BrandLight, AmberBright, Color(0xFF81C784), Color(0xFFFFD54F), Color(0xFFFF6B6B))

val LocalPlugoColors = staticCompositionLocalOf { LightP }

object Cv {
    val colors: PlugoColors
        @Composable get() = LocalPlugoColors.current
}

private val PlugoType = Typography().run {
    copy(
        headlineLarge = headlineLarge.copy(fontWeight = FontWeight.Black, letterSpacing = (-0.5).sp),
        headlineSmall = headlineSmall.copy(fontWeight = FontWeight.Bold),
        titleLarge = titleLarge.copy(fontWeight = FontWeight.Bold),
        titleMedium = titleMedium.copy(fontWeight = FontWeight.SemiBold),
        labelSmall = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.6.sp)
    )
}

@Composable
fun isDark(theme: Int): Boolean = when (theme) {
    1 -> false
    2 -> true
    else -> isSystemInDarkTheme()
}

@Composable
fun PlugoTheme(theme: Int, content: @Composable () -> Unit) {
    val dark = isDark(theme)
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            val c = WindowCompat.getInsetsController(window, view)
            c.isAppearanceLightStatusBars = !dark
            c.isAppearanceLightNavigationBars = !dark
        }
    }
    CompositionLocalProvider(LocalPlugoColors provides if (dark) DarkP else LightP) {
        val scheme = if (dark) DarkColors else LightColors
        MaterialTheme(colorScheme = scheme, typography = PlugoType) {
            // No Surface at the root, so set the default text colour ourselves – otherwise text is black on black in dark mode.
            CompositionLocalProvider(LocalContentColor provides scheme.onBackground, content = content)
        }
    }
}
