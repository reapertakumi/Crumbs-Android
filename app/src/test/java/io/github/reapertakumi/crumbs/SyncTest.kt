package io.github.reapertakumi.crumbs

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Against a real Crumbs (skipped without `-Pcrumbs.server`). It cleans up after itself. */
@RunWith(RobolectricTestRunner::class)
class SyncTest {
    private val c: Context get() = ApplicationProvider.getApplicationContext()
    private val at get() = server().first
    private fun remote() = Net.get(c, at, "/api/bookmarks").json().optJSONArray("bookmarks").objects()
    private fun sync() = assertTrue(Sync.status.value.message, Sync.run(c, true))

    @Test fun sendsAndFetches() {
        server()
        signIn(c)
        val b = Store.add(Store.Draft("From the phone", "https://phone.example.com/x", "", null, listOf("phone")))
        Store.star(listOf(b.id), true)
        assertTrue(Store.lib.value.bookmarks.first { it.id == b.id }.pending)
        sync()
        val there = remote().first { it.optString("name") == "From the phone" }
        assertTrue("favorite arrived", there.optBoolean("pinned"))
        val id = there.optLong("id")
        val here = Store.lib.value.bookmarks.first { it.id == id }
        assertFalse(here.pending)
        assertTrue(here.pinned)

        Store.star(listOf(id), false)
        sync()
        assertFalse(remote().first { it.optLong("id") == id }.optBoolean("pinned"))

        // starred in the web page: shows on the phone
        Net.postJson(c, at, "/api/bookmarks/bulk", JSONObject("""{"ids":[$id],"action":"pin"}"""))
        sync()
        assertTrue(Store.lib.value.bookmarks.first { it.id == id }.pinned)

        Store.trash(listOf(id))
        sync()
        assertTrue(remote().none { it.optLong("id") == id })
        Store.deleteForever(listOf(id))
        sync()
        assertTrue(Store.lib.value.bookmarks.none { it.id == id })
    }

    @Test fun takesTheThemeAlong() {
        server()
        signIn(c)
        Net.call(c, at, "PUT", "/api/me/prefs", """{"skin":"cinema","palette":"sk-cinema","secret":"x"}""".toByteArray(), "application/json", 5000)
        sync()
        assertEquals("sk-cinema", WebLook(Look.state.value.web).palette)
        assertFalse("only what's needed is kept", Look.state.value.web.contains("secret"))
        Net.call(c, at, "PUT", "/api/me/prefs", """{"skin":"classic","palette":"midnight"}""".toByteArray(), "application/json", 5000)
    }
}
