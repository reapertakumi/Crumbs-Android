package io.github.reapertakumi.crumbs

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import org.json.JSONObject

/** Everything about the look that isn't in Material's colors: made once per theme change. */
@Immutable
data class Skin(
    val scheme: ColorScheme,
    val dark: Boolean,
    /** The bar at the top. */
    val top: Color,
    val topFg: Color,
    /** The side menu and the bottom bar. */
    val side: Color,
    val sideFg: Color,
    /** Corners of cards, in dp. */
    val corner: Int = 14,
    /** outline, filled, shadow or plain; "" = whatever suits the layout. */
    val cards: String = "",
    /** Space between cards, in dp. */
    val gap: Int = 10,
    val font: FontFamily = FontFamily.Default,
)

val LocalSkin = staticCompositionLocalOf { makeSkin("mono", null, true) }

/** What your account's look settings on the Crumbs web page say, as far as a phone can use it. */
class WebLook(json: String) {
    private val o = try { JSONObject(json) } catch (_: Exception) { JSONObject() }
    val known = o.length() > 0
    private val skin: String = o.optString("skin", "classic")
    val palette: String = o.optString("palette").ifEmpty { "midnight" }
    private val accent = hexColor(o.optString("accent"))
    private val accentFg = hexColor(o.optString("accentFg").let { if (it.length == 4) "#" + it.drop(1).map { c -> "$c$c" }.joinToString("") else it })
    /** What you changed with the style's pen. */
    private val mine = o.optJSONObject("myLook")?.optJSONObject(skin)

    val name: String get() = Palettes.of(palette)?.name ?: "Midnight"

    fun apply(base: Skin): Skin {
        var s = base
        if (accent != null) s = s.copy(scheme = s.scheme.withAccent(accent, accentFg ?: textOn(accent)))
        val m = mine ?: return s
        val c = m.optJSONObject(if (s.dark) "night" else "day") ?: JSONObject()
        fun col(k: String) = hexColor(c.optString(k))
        val bg = col("bg")
        val soft = col("soft")
        var fg = col("fg")
        // a light page at night (or the other way round) needs the other text color
        if (bg != null && fg == null && (bright(bg) > 140) == s.dark) fg = textOn(bg)
        if (bg != null || soft != null || fg != null) {
            val b = bg ?: s.scheme.background
            val f = fg ?: s.scheme.onBackground
            val so = soft ?: if (bg != null) mix(f, 6, b) else s.scheme.surfaceVariant
            val own = s.scheme.primary != s.scheme.onBackground // the theme or you picked an accent: keep it
            var sch = scheme(b, so, mix(f, 9, so), mix(f, 15, b), f, mix(f, 64, b), if (own) s.scheme.primary else f,
                if (own) s.scheme.onPrimary else b, bright(b) <= 140)
            if (bg == null) sch = sch.copy(surfaceContainer = s.scheme.surfaceContainer)
            s = s.copy(scheme = sch, top = b, topFg = f, side = if (bg != null) so else s.side, sideFg = f)
        }
        col("accent")?.let { s = s.copy(scheme = s.scheme.withAccent(it, if (bright(it) > 160) Color.Black else Color.White)) }
        col("side")?.let { s = s.copy(side = it, sideFg = textOn(it)) }
        col("top")?.let { s = s.copy(top = it, topFg = textOn(it)) }
        val corner = when (m.optString("round")) { "square" -> 0; "small" -> 7; "round" -> 14; "big" -> 24; else -> s.corner }
        val cards = m.optString("cards").takeIf { it in setOf("filled", "outline", "shadow", "plain") } ?: s.cards
        val gap = when (m.optString("gap")) { "tight" -> 5; "wide" -> 18; else -> s.gap }
        val font = when (m.optString("font")) { "serif" -> FontFamily.Serif; "mono" -> FontFamily.Monospace; "" -> s.font; else -> FontFamily.SansSerif }
        return s.copy(corner = corner, cards = cards, gap = gap, font = font)
    }

    companion object {
        /** The few settings the app uses, so nothing else from your account is kept on the phone. */
        fun pick(prefs: JSONObject?): String {
            if (prefs == null) return ""
            val out = JSONObject()
            for (k in listOf("skin", "palette", "accent", "accentFg", "myLook")) if (prefs.has(k)) out.put(k, prefs.get(k))
            if (out.length() == 0) out.put("skin", "classic")
            return out.toString()
        }
    }
}

private fun bright(c: Color) = 255 * (0.299f * c.red + 0.587f * c.green + 0.114f * c.blue)
private fun textOn(c: Color) = if (bright(c) > 140) Color(0xFF17181C) else Color.White
/** n percent of a over b. */
private fun mix(a: Color, n: Int, b: Color) = a.copy(alpha = n / 100f).compositeOver(b)

private fun ColorScheme.withAccent(a: Color, on: Color) = copy(primary = a, onPrimary = on)

private fun scheme(bg: Color, soft: Color, hover: Color, line: Color, fg: Color, grey: Color, accent: Color, accentFg: Color, dark: Boolean): ColorScheme {
    // some themes' grey is too pale for small text on a phone
    var muted = grey
    for (n in 1..6) if (contrast(muted, bg) < 3.5f) muted = mix(fg, 12, muted)
    val base = if (dark) darkColorScheme() else lightColorScheme()
    return base.copy(
        primary = accent, onPrimary = accentFg, primaryContainer = hover, onPrimaryContainer = fg,
        secondary = mix(fg, 80, bg), onSecondary = bg, secondaryContainer = hover, onSecondaryContainer = fg,
        tertiary = mix(fg, 80, bg), onTertiary = bg, tertiaryContainer = hover, onTertiaryContainer = fg,
        background = bg, onBackground = fg, surface = bg, onSurface = fg, 
        // a hair off surfaceContainer: with the same color Material would write on containers in grey
        surfaceVariant = mix(fg, 1, soft), onSurfaceVariant = muted,
        surfaceTint = accent, surfaceBright = soft, surfaceDim = bg,
        surfaceContainerLowest = bg, surfaceContainerLow = mix(soft, 60, bg), surfaceContainer = soft,
        surfaceContainerHigh = soft, surfaceContainerHighest = hover,
        outline = mix(fg, 24, bg), outlineVariant = line,
        error = if (dark) Color(0xFFF2A09B) else Color(0xFFB3261E), onError = if (dark) Color(0xFF601410) else Color.White,
        inverseSurface = fg, inverseOnSurface = bg, inversePrimary = bg,
    )
}

/** The look of a theme by day or night. id is one of [Palettes]. */
fun makeSkin(id: String, web: WebLook?, dark: Boolean): Skin {
    val t = Palettes.of(id) ?: Palettes.of("midnight")!!
    val p = if (dark) t.night else t.day
    fun c(v: Long, or: Long) = Color(if (v != 0L) v else or)
    val s = scheme(Color(p.bg), Color(p.soft), Color(p.hover), Color(p.line), Color(p.fg), Color(p.muted), c(p.accent, p.fg), c(p.accentFg, p.bg), dark)
    val skin = Skin(s, dark, top = s.background, topFg = s.onBackground, side = c(p.side, p.soft), sideFg = s.onBackground,
        font = if (id == "sk-reader") FontFamily.Serif else FontFamily.Default)
    return web?.apply(skin) ?: skin
}

@Composable
fun CrumbsTheme(content: @Composable () -> Unit) {
    val look by Look.state.collectAsState()
    val dark = when (look.dark) {
        "light" -> false
        "dark" -> true
        else -> isSystemInDarkTheme()
    }
    val c = LocalContext.current
    val dynamic = look.theme == "dynamic" && Build.VERSION.SDK_INT >= 31
    val skin = if (dynamic) remember(dark, androidx.compose.ui.platform.LocalConfiguration.current) {
        val s = if (dark) dynamicDarkColorScheme(c) else dynamicLightColorScheme(c)
        Skin(s, dark, s.background, s.onBackground, s.surfaceContainer, s.onSurface)
    } else remember(look.theme, look.web, dark) {
        if (look.theme == "web") WebLook(look.web).let { makeSkin(it.palette, it, dark) } else makeSkin(look.theme, null, dark)
    }
    val scheme = skin.scheme

    // status and navigation bar icons: dark on light backgrounds and the other way round
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val w = (view.context as? Activity)?.window ?: return@SideEffect
            val lightTop = skin.top.luminance() > 0.4f
            val lightNav = skin.side.luminance() > 0.4f
            @Suppress("DEPRECATION")
            if (Build.VERSION.SDK_INT >= 30) {
                val st = android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                val nv = android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
                w.insetsController?.setSystemBarsAppearance((if (lightTop) st else 0) or (if (lightNav) nv else 0), st or nv)
            } else {
                var f = w.decorView.systemUiVisibility
                val st = android.view.View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
                val nv = if (Build.VERSION.SDK_INT >= 26) android.view.View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR else 0
                f = if (lightTop) f or st else f and st.inv()
                f = if (lightNav) f or nv else f and nv.inv()
                w.decorView.systemUiVisibility = f
                // Android 6 and 7 can't draw dark navigation icons: keep that bar dark
                if (Build.VERSION.SDK_INT < 26) w.navigationBarColor = android.graphics.Color.BLACK
            }
            // the share sheet floats over another app: its window stays see-through
            if (view.context is MainActivity) w.decorView.setBackgroundColor(scheme.background.toArgb())
        }
    }

    val type = remember(skin.font) { Typography().withFont(skin.font) }
    CompositionLocalProvider(LocalSkin provides skin) {
        MaterialTheme(
            colorScheme = scheme,
            typography = type,
            shapes = Shapes(
                extraSmall = RoundedCornerShape((skin.corner * 0.6f).dp),
                small = RoundedCornerShape((skin.corner * 0.7f).dp),
                medium = RoundedCornerShape(skin.corner.dp),
                large = RoundedCornerShape((skin.corner * 1.25f).dp),
                extraLarge = RoundedCornerShape((skin.corner * 1.8f).coerceAtMost(30f).dp),
            ),
            content = content,
        )
    }
}

private fun Typography.withFont(f: FontFamily): Typography {
    if (f == FontFamily.Default) return this
    fun TextStyle.f() = copy(fontFamily = f)
    return copy(displayLarge.f(), displayMedium.f(), displaySmall.f(), headlineLarge.f(), headlineMedium.f(), headlineSmall.f(),
        titleLarge.f(), titleMedium.f(), titleSmall.f(), bodyLarge.f(), bodyMedium.f(), bodySmall.f(), labelLarge.f(), labelMedium.f(), labelSmall.f())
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
