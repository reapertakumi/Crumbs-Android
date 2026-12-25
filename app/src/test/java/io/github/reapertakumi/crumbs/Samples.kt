package io.github.reapertakumi.crumbs

import android.content.Context
import androidx.compose.ui.test.junit4.ComposeTestRule
import org.junit.Assume
import java.io.File

/** A running Crumbs to test with: `-Pcrumbs.server=http://127.0.0.1:9099,<API token>`. */
fun server(): Pair<String, String> {
    val s = System.getProperty("crumbs.server").orEmpty()
    Assume.assumeTrue("needs -Pcrumbs.server", s.contains(','))
    return s.substringBefore(',') to s.substringAfter(',')
}

/** Signs the app in and fills it: from the test server when there is one, else with a few made-up crumbs. */
fun signIn(c: Context) {
    val s = System.getProperty("crumbs.server").orEmpty()
    val at = if (s.contains(',')) s.substringBefore(',') else "http://127.0.0.1:1"
    Prefs.p(c).edit().putString("home", at).putString("session", s.substringAfter(',', "x")).putString("user", "Demo").putLong("updChecked", System.currentTimeMillis()).commit()
    while (!Store.ready.value) Thread.sleep(10)
    Net.forget()
    if (s.contains(',')) { check(Sync.run(c, true)) { Sync.status.value.message }; return }
    val now = System.currentTimeMillis() / 1000
    Store.update {
        Library(
            folders = listOf(Folder(1, "Recipes", color = "#f76b15"), Folder(2, "Dev", color = "#3e63dd"), Folder(3, "Go", 2, "#12a594")),
            bookmarks = List(12) { i ->
                Bookmark(id = 100L - i, folderId = listOf(1L, 2L, 3L, null)[i % 4], name = "Crumb number ${i + 1}", url = "https://example.com/$i",
                    description = "About $i", created = now - i * 86400L, updated = now - i * 86400L, baseUpdated = now, tags = listOf("t${i % 3}"),
                    pinned = i < 2, link = if (i == 5) 2 else 0)
            },
        )
    }
}

/** Saves what's on the screen when the tests run with `-Pcrumbs.shots=<folder>`. */
fun ComposeTestRule.shot(name: String) {
    val dir = System.getProperty("crumbs.shots") ?: return
    waitForIdle()
    runOnUiThread { save(java.io.File(dir, "$name.png")) }
}

private fun save(file: File) {
    // every window of the app: the screen itself, then sheets and menus
    val views = run {
        val g = Class.forName("android.view.WindowManagerGlobal").getMethod("getInstance").invoke(null)
        val f = g.javaClass.getDeclaredField("mViews").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST") (f.get(g) as List<android.view.View>).toList()
    }.filter { it.isShown && it.width > 0 }
    val all = views.map { v ->
        val b = android.graphics.Bitmap.createBitmap(v.width, v.height, android.graphics.Bitmap.Config.ARGB_8888)
        val r = android.media.ImageReader.newInstance(v.width, v.height, android.graphics.PixelFormat.RGBA_8888, 1)
        val hw = android.graphics.HardwareRenderer()
        val node = android.graphics.RenderNode("shot").apply { setPosition(0, 0, v.width, v.height) }
        v.draw(node.beginRecording()); node.endRecording()
        hw.setSurface(r.surface); hw.setContentRoot(node); hw.isOpaque = false
        hw.createRenderRequest().setWaitForPresent(true).syncAndDraw()
        r.acquireLatestImage().use { img -> val p = img.planes[0]; b.copyPixelsFromBuffer(p.buffer) }
        hw.destroy(); r.close()
        b
    }
    val out = all.first().copy(android.graphics.Bitmap.Config.ARGB_8888, true)
    val cv = android.graphics.Canvas(out)
    // a sheet or menu has its own window: put it where it belongs, roughly
    for (b in all.drop(1)) cv.drawBitmap(b.copy(android.graphics.Bitmap.Config.ARGB_8888, false), (out.width - b.width) / 2f, (out.height - b.height).toFloat(), null)
    file.outputStream().use { out.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
}
