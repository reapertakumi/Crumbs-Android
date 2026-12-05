package io.github.reapertakumi.crumbs

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp

/** Crumbs' own look: black & white, rounded, quiet (the same colors as the web app). */
private val CrumbsLight = lightColorScheme(
    primary = Color.Black, onPrimary = Color.White,
    primaryContainer = Color(0xFFEEEEEE), onPrimaryContainer = Color.Black,
    secondary = Color(0xFF3A3A3A), onSecondary = Color.White,
    secondaryContainer = Color(0xFFEEEEEE), onSecondaryContainer = Color.Black,
    tertiary = Color(0xFF3A3A3A), onTertiary = Color.White,
    background = Color.White, onBackground = Color.Black,
    surface = Color.White, onSurface = Color.Black,
    surfaceVariant = Color(0xFFF5F5F5), onSurfaceVariant = Color(0xFF6B6B6B),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFFAFAFA),
    surfaceContainer = Color(0xFFF5F5F5), surfaceContainerHigh = Color(0xFFF0F0F0),
    surfaceContainerHighest = Color(0xFFEAEAEA),
    outline = Color(0xFFD0D0D0), outlineVariant = Color(0xFFE4E4E4),
    error = Color(0xFFB3261E), onError = Color.White,
    inverseSurface = Color.Black, inverseOnSurface = Color.White, inversePrimary = Color.White,
)

private val CrumbsDark = darkColorScheme(
    primary = Color.White, onPrimary = Color.Black,
    primaryContainer = Color(0xFF1A1A1A), onPrimaryContainer = Color.White,
    secondary = Color(0xFFCCCCCC), onSecondary = Color.Black,
    secondaryContainer = Color(0xFF222222), onSecondaryContainer = Color.White,
    tertiary = Color(0xFFCCCCCC), onTertiary = Color.Black,
    background = Color.Black, onBackground = Color.White,
    surface = Color.Black, onSurface = Color.White,
    surfaceVariant = Color(0xFF111111), onSurfaceVariant = Color(0xFF9A9A9A),
    surfaceContainerLowest = Color.Black, surfaceContainerLow = Color(0xFF0A0A0A),
    surfaceContainer = Color(0xFF111111), surfaceContainerHigh = Color(0xFF171717),
    surfaceContainerHighest = Color(0xFF1E1E1E),
    outline = Color(0xFF3A3A3A), outlineVariant = Color(0xFF2A2A2A),
    error = Color(0xFFF2B8B5), onError = Color(0xFF601410),
    inverseSurface = Color.White, inverseOnSurface = Color.Black, inversePrimary = Color.Black,
)

@Composable
fun CrumbsTheme(content: @Composable () -> Unit) {
    val look by Look.state.collectAsState()
    val dark = when (look.dark) {
        "light" -> false
        "dark" -> true
        else -> isSystemInDarkTheme()
    }
    val c = LocalContext.current
    val scheme: ColorScheme = if (look.palette == "dynamic" && Build.VERSION.SDK_INT >= 31) {
        if (dark) dynamicDarkColorScheme(c) else dynamicLightColorScheme(c)
    } else if (dark) CrumbsDark else CrumbsLight

    // status and navigation bar icons: dark on light backgrounds and the other way round
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val w = (view.context as? Activity)?.window ?: return@SideEffect
            @Suppress("DEPRECATION")
            if (Build.VERSION.SDK_INT >= 30) {
                val mask = android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                    android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
                w.insetsController?.setSystemBarsAppearance(if (dark) 0 else mask, mask)
            } else {
                var f = w.decorView.systemUiVisibility
                val light = android.view.View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or
                    (if (Build.VERSION.SDK_INT >= 26) android.view.View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR else 0)
                f = if (dark) f and light.inv() else f or light
                w.decorView.systemUiVisibility = f
                // Android 6 and 7 can't draw dark navigation icons: keep that bar dark
                if (Build.VERSION.SDK_INT < 26) w.navigationBarColor = android.graphics.Color.BLACK
            }
            w.decorView.setBackgroundColor(scheme.background.toArgb())
        }
    }

    MaterialTheme(
        colorScheme = scheme,
        shapes = Shapes(
            extraSmall = RoundedCornerShape(8.dp),
            small = RoundedCornerShape(10.dp),
            medium = RoundedCornerShape(14.dp),
            large = RoundedCornerShape(18.dp),
            extraLarge = RoundedCornerShape(26.dp),
        ),
        content = content,
    )
}

/** "#rrggbb" -> a color, or null. */
fun hexColor(s: String?): Color? = try {
    if (s != null && s.length == 7 && s[0] == '#') Color(android.graphics.Color.parseColor(s)) else null
} catch (_: Exception) {
    null
}

/** The colors folders can have in Crumbs. */
val FolderColors = listOf(
    "", "#e5484d", "#f76b15", "#ffc53d", "#46a758", "#12a594", "#0090ff", "#3e63dd", "#8e4ec6", "#d6409f", "#8d8d8d",
)
