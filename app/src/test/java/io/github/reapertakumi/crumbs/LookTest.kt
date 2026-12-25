package io.github.reapertakumi.crumbs

import android.content.Context
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontFamily
import androidx.test.core.app.ApplicationProvider
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class LookTest {
    private val c: Context get() = ApplicationProvider.getApplicationContext()

    @Test fun keepsWhatYouChoseIn20() {
        assertEquals("bar", Look.read(c).layout)
        Prefs.p(c).edit().putBoolean("look.bottomBar", false).putString("look.palette", "dynamic").commit()
        assertEquals("menu", Look.read(c).layout)
        assertEquals("dynamic", Look.read(c).theme)
    }

    @Test fun everyThemeIsReadableByDayAndNight() {
        val all = Palettes.COLORS + Palettes.STYLES
        assertTrue(all.size >= 35)
        val bad = ArrayList<String>()
        for (t in all) for (dark in listOf(false, true)) {
            val s = makeSkin(t.id, null, dark)
            val at = "${t.id} dark=$dark"
            fun assertTrue(what: String, ok: Boolean) { if (!ok) bad += what }
            assertTrue("$at text", contrast(s.scheme.onBackground, s.scheme.background) >= 7f)
            assertTrue("$at on cards", contrast(s.scheme.onSurface, s.scheme.surfaceContainer) >= 4.5f)
            assertTrue("$at muted", contrast(s.scheme.onSurfaceVariant, s.scheme.background) >= 3f)
            assertTrue("$at button", contrast(s.scheme.onPrimary, s.scheme.primary) >= 3f)
            assertTrue("$at menu", contrast(s.sideFg, s.side) >= 4.5f)
            assertEquals(at, dark, s.scheme.background.luminance() < 0.3f)
        }
        assertEquals(emptyList<String>(), bad)
    }

    private fun web(json: String, dark: Boolean = true) = WebLook(WebLook.pick(JSONObject(json))).let { makeSkin(it.palette, it, dark) }

    @Test fun usesTheThemeOfTheWebPage() {
        assertEquals(makeSkin("forest", null, true).scheme.background, web("""{"skin":"classic","palette":"forest"}""").scheme.background)
        assertEquals(Color(0xFFE5484D), web("""{"skin":"classic","palette":"forest","accent":"#e5484d","accentFg":"#ffffff"}""").scheme.primary)
        // nothing set, or something this version doesn't know: the web page's own default
        assertEquals(makeSkin("midnight", null, true).scheme.background, web("{}").scheme.background)
        assertEquals(makeSkin("midnight", null, true).scheme.background, web("""{"palette":"from-the-future"}""").scheme.background)
    }

    @Test fun usesThePenChanges() {
        val s = web("""{"skin":"classic","palette":"nord","myLook":{"classic":{"round":"big","font":"mono","cards":"shadow","gap":"tight"}}}""")
        assertEquals(24, s.corner)
        assertEquals(FontFamily.Monospace, s.font)
        assertEquals("shadow", s.cards)
        assertEquals(5, s.gap)
// another style's changes stay out
        val other = web("""{"skin":"classic","palette":"nord","myLook":{"studio":{"round":"big"}}}""")
        assertEquals(makeSkin("nord", null, true).corner, other.corner)
    }
}
