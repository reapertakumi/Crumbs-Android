package io.github.reapertakumi.crumbs

import android.content.Context
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Opens the app in each layout and uses it. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-420dpi")
class ScreensTest {
    @get:Rule val rule = createEmptyComposeRule()
    private val c: Context get() = ApplicationProvider.getApplicationContext()

    @Before fun fill() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(true)
        signIn(c)
    }

    private fun tab(name: String) = rule.onNode(hasText(name) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab))

    private fun app(look: (Look) -> Look = { it }, use: () -> Unit) {
        Look.set(c) { look(Look(web = it.web, dark = "dark")) }
        ActivityScenario.launch(MainActivity::class.java).use {
            rule.waitForIdle()
            Thread.sleep(if (System.getProperty("crumbs.shots") != null) 900 else 50) // pictures load on their own threads
            rule.waitForIdle()
            use()
        }
    }

    @Test fun bottomBar() = app({ it.copy(layout = "bar") }) {
        rule.shot("bar-1home")
        tab("Folders").performClick()
        rule.onNodeWithText("Dev").assertIsDisplayed()
        rule.shot("bar-2folders")
        rule.onNodeWithText("Dev").performClick()
        rule.onNodeWithContentDescription("Back to Home").assertIsDisplayed()
        rule.shot("bar-3folder")
        tab("You").performClick()
        rule.shot("bar-4you")
        tab("Home").performClick()
        rule.onNodeWithContentDescription("Back to Home").performClick()
        rule.onNodeWithContentDescription("Add crumb").performClick()
        rule.shot("bar-5add")
        rule.onNodeWithText("Save").assertExists()
    }

    @Test fun searchAtTheBottom() = app({ it.copy(layout = "dock") }) {
        rule.shot("dock-1home")
        rule.onNodeWithContentDescription("Menu").performClick()
        rule.onNodeWithText("Trash").assertExists()
        rule.shot("dock-2menu")
    }

    @Test fun compactList() = app({ it.copy(layout = "compact", view = "list", showTags = false, showDesc = false) }) {
        rule.shot("compact-1home")
        rule.onNodeWithContentDescription("Menu").performClick()
        rule.shot("compact-2menu")
        rule.onNodeWithContentDescription("Settings").performClick()
        rule.shot("compact-3settings")
    }

    @Test fun sideMenu() = app({ it.copy(layout = "menu") }) {
        rule.shot("menu-1home")
        rule.onNode(hasSetTextAction()).performTextInput("zzz-nothing")
        rule.shot("menu-2search")
    }

    @Test fun settings() = app({ it.copy(layout = "bar") }) {
        tab("You").performClick()
        rule.onNodeWithText("Color themes").performScrollTo()
        rule.shot("settings-1theme")
        rule.onNodeWithText("Compact list").performScrollTo().performClick()
        assertEquals("list", Look.state.value.view)
        rule.onNodeWithText("Side menu").performScrollTo().performClick()
        assertEquals("grid", Look.state.value.view)
        rule.onNodeWithText("Check now").performScrollTo()
        rule.shot("settings-2updates")
    }

    @Test fun editing() = app({ it.copy(layout = "bar") }) {
        tab("Folders").performClick()
        rule.onNodeWithText("Dev").performClick()
        rule.waitForIdle()
        rule.onAllNodesWithContentDescription("More", substring = true)[1].performClick()
        rule.shot("edit-1menu")
        rule.onNodeWithText("Edit").performClick()
        rule.shot("edit-2full")
    }

    @Test fun login() {
        Prefs.p(c).edit().clear().commit()
        ActivityScenario.launch(MainActivity::class.java).use { rule.shot("login") }
    }

    @Test fun light() = app({ it.copy(layout = "bar", dark = "light", theme = "sk-reader") }) { rule.shot("light-reader") }
    @Test fun cinema() = app({ it.copy(layout = "dock", theme = "sk-cinema") }) { rule.shot("dark-cinema") }
    @Test @Config(fontScale = 1.6f) fun bigText() = app({ it.copy(layout = "bar") }) { rule.shot("big-text") }
    @Test @Config(qualifiers = "w891dp-h411dp-land-420dpi") fun sideways() = app({ it.copy(layout = "bar") }) { rule.shot("land") }

    @Test fun updateBar() {
        Updater.state.value = Updater.State(Updater.Release("99.0.0", "https://github.com/${Updater.REPO}/releases/download/v99.0.0/a.apk", "- Something **new**"))
        app {
            rule.onNodeWithText("Update").assertIsDisplayed()
            rule.shot("update-bar")
            rule.onNodeWithText("Tap to see what's new").performClick()
            rule.shot("update-notes")
            rule.onNodeWithText("Later").performClick()
        }
        Updater.state.value = Updater.State()
    }
}
