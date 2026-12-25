package io.github.reapertakumi.crumbs

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** How the app looks and what it shows. Changing one updates the screens at once. */
data class Look(
    /** bar (tabs at the bottom), dock (search at the bottom), compact (a list) or menu (side menu and header). */
    val layout: String = "bar",
    /** grid, list or dense. */
    val view: String = "grid",
    /** new, old, az, updated or site. */
    val sort: String = "new",
    val showTags: Boolean = true,
    val showDesc: Boolean = true,
    val showSite: Boolean = true,
    val showFavicon: Boolean = true,
    /** web (the same as on your Crumbs web page), dynamic (Material You, Android 12+) or an id from [Palettes]. */
    val theme: String = "web",
    /** The look settings of your account, from the last sync (see [WebLook]). */
    val web: String = "",
    /** system, light or dark. */
    val dark: String = "system",
    /** Numbers, Newest and Rediscover on Home. */
    val panels: Boolean = true,
    /** Swipe a row in the list for Star, Move and Trash. */
    val swipe: Boolean = true,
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
            flow.value = read(c)
        }

        fun read(c: Context): Look {
            val p = Prefs.p(c)
            val d = Look()
            return Look(
                // 2.0 had a switch for the bottom bar: without it you used the side menu
                layout = p.getString("look.layout", null) ?: if (p.getBoolean("look.bottomBar", true)) d.layout else "menu",
                view = p.getString("look.view", d.view)!!,
                sort = p.getString("look.sort", d.sort)!!,
                showTags = p.getBoolean("look.showTags", d.showTags),
                showDesc = p.getBoolean("look.showDesc", d.showDesc),
                showSite = p.getBoolean("look.showSite", d.showSite),
                showFavicon = p.getBoolean("look.showFavicon", d.showFavicon),
                theme = p.getString("look.theme", null) ?: if (p.getString("look.palette", "") == "dynamic") "dynamic" else d.theme,
                web = p.getString("look.web", d.web)!!,
                dark = p.getString("look.dark", d.dark)!!,
                panels = p.getBoolean("look.panels", d.panels),
                swipe = p.getBoolean("look.swipe", d.swipe),
                drawerTags = p.getBoolean("look.drawerTags", d.drawerTags),
                subfolders = p.getBoolean("look.subfolders", d.subfolders),
            )
        }

        @Synchronized
        fun set(c: Context, fn: (Look) -> Look) {
            val n = fn(flow.value)
            if (n == flow.value) return
            flow.value = n
            Prefs.p(c).edit()
                .putString("look.layout", n.layout).putString("look.view", n.view).putString("look.sort", n.sort)
                .putBoolean("look.showTags", n.showTags).putBoolean("look.showDesc", n.showDesc)
                .putBoolean("look.showSite", n.showSite).putBoolean("look.showFavicon", n.showFavicon)
                .putString("look.theme", n.theme).putString("look.web", n.web).putString("look.dark", n.dark)
                .putBoolean("look.panels", n.panels).putBoolean("look.swipe", n.swipe)
                .putBoolean("look.drawerTags", n.drawerTags).putBoolean("look.subfolders", n.subfolders)
                .apply()
        }
    }
}
