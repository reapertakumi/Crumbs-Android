package io.github.reapertakumi.crumbs

import androidx.test.core.app.ApplicationProvider
import android.content.Context
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class UpdaterTest {
    private val c: Context get() = ApplicationProvider.getApplicationContext()

    private fun answer(tag: String, url: String = "https://github.com/${Updater.REPO}/releases/download/$tag/Crumbs.apk") = """
        {"tag_name":"$tag","body":"What's new","assets":[
          {"name":"notes.txt","browser_download_url":"https://github.com/${Updater.REPO}/releases/download/$tag/notes.txt","size":3},
          {"name":"Crumbs.apk","browser_download_url":"$url","size":1600000,"digest":"sha256:ABCDEF"}]}"""

    @Test fun comparesVersionsAsNumbers() {
        assertTrue(Updater.newer("2.10.0", "2.9.9"))
        assertTrue(Updater.newer("3", "2.9.9"))
        assertFalse(Updater.newer("2.1.0", "2.1.0"))
        assertFalse(Updater.newer("2.1.0", "2.1.0-dev"))
        assertFalse(Updater.newer("2.0.1", "2.1.0"))
        assertFalse(Updater.newer("", "2.0.1"))
    }

    @Test fun readsARelease() {
        val r = Updater.parse(answer("v9.1.0"))
        assertEquals("9.1.0", r.version)
        assertTrue(r.apk.endsWith("Crumbs.apk"))
        assertEquals(1600000, r.size)
        assertEquals("abcdef", r.sha256)
        assertEquals("What's new", r.notes)
        assertEquals(r, Updater.Release.of(r.json()))
    }

    @Test fun ignoresFilesFromSomewhereElse() {
        assertEquals("", Updater.parse(answer("v9.1.0", "https://example.com/Crumbs.apk")).apk)
    }

    @Test fun remembersOnlyNewerReleases() {
        fun keep(v: String) = Prefs.p(c).edit().putString("updRelease", Updater.parse(answer(v)).json().toString()).commit()
        keep("v99.0.0")
        val r = Updater.known(c)!!
        assertEquals("99.0.0", r.version)
        Updater.hide(c, r)
        assertTrue(Updater.hidden(c, r))
        assertFalse(Updater.hidden(c, r.copy(version = "99.0.1")))
        keep("v1.0.0")
        assertNull(Updater.known(c))
    }

    @Test fun looksForUpdatesByItself() {
        assertTrue(Updater.autoCheck(c))
        assertTrue(Updater.autoInstall(c))
        val js = c.getSystemService(android.app.job.JobScheduler::class.java)
        Updater.schedule(c)
        assertTrue(js.allPendingJobs.any { it.id == Updater.JOB_ID })
        Prefs.p(c).edit().putBoolean("updCheck", false).commit()
        Updater.schedule(c)
        assertFalse(js.allPendingJobs.any { it.id == Updater.JOB_ID })
    }
}
