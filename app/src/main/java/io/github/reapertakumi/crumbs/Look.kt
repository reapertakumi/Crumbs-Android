package io.github.reapertakumi.crumbs

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** How the app looks and what it shows. Changing one updates the screens at once. */
data class Look(
    /** grid, list or dense. */
    val view: String = "grid",
    /** new, old, az, updated or site. */
    val sort: String = "new",
    val showTags: Boolean = true,
    val showDesc: Boolean = true,
    val showSite: Boolean = true,
    val showFavicon: Boolean = true,
    /** crumbs (black & white) or dynamic (Material You, Android 12+). */
    val palette: String = "crumbs",
    /** system, light or dark. */
    val dark: String = "system",
    val bottomBar: Boolean = true,
    val tabFolders: Boolean = true,
    val tabTags: Boolean = true,
    val tabTrash: Boolean = false,
    val tabSettings: Boolean = true,
    val drawerTags: Boolean = true,
    val subfolders: Boolean = true,
) {
    companion object {
        private val flow = MutableStateFlow(Look())
        val state: StateFlow<Look> = flow
        private var loaded = false

        fun load(c: Context) {
            if (loaded) return
            loaded = true
            val p = Prefs.p(c)
            val d = Look()
            flow.value = Look(
                view = p.getString("look.view", d.view)!!,
                sort = p.getString("look.sort", d.sort)!!,
                showTags = p.getBoolean("look.showTags", d.showTags),
                showDesc = p.getBoolean("look.showDesc", d.showDesc),
                showSite = p.getBoolean("look.showSite", d.showSite),
                showFavicon = p.getBoolean("look.showFavicon", d.showFavicon),
                palette = p.getString("look.palette", d.palette)!!,
                dark = p.getString("look.dark", d.dark)!!,
                bottomBar = p.getBoolean("look.bottomBar", d.bottomBar),
                tabFolders = p.getBoolean("look.tabFolders", d.tabFolders),
                tabTags = p.getBoolean("look.tabTags", d.tabTags),
                tabTrash = p.getBoolean("look.tabTrash", d.tabTrash),
                tabSettings = p.getBoolean("look.tabSettings", d.tabSettings),
                drawerTags = p.getBoolean("look.drawerTags", d.drawerTags),
                subfolders = p.getBoolean("look.subfolders", d.subfolders),
            )
        }

        fun set(c: Context, fn: (Look) -> Look) {
            val n = fn(flow.value)
            flow.value = n
            Prefs.p(c).edit()
                .putString("look.view", n.view).putString("look.sort", n.sort)
                .putBoolean("look.showTags", n.showTags).putBoolean("look.showDesc", n.showDesc)
                .putBoolean("look.showSite", n.showSite).putBoolean("look.showFavicon", n.showFavicon)
                .putString("look.palette", n.palette).putString("look.dark", n.dark)
                .putBoolean("look.bottomBar", n.bottomBar).putBoolean("look.tabFolders", n.tabFolders)
                .putBoolean("look.tabTags", n.tabTags).putBoolean("look.tabTrash", n.tabTrash)
                .putBoolean("look.tabSettings", n.tabSettings).putBoolean("look.drawerTags", n.drawerTags)
                .putBoolean("look.subfolders", n.subfolders)
                .apply()
        }
    }
}
