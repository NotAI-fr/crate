package app.crate.player.ui

import android.content.Context
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import app.crate.player.equaliser.Output
import app.crate.player.equaliser.OutputKind
import app.crate.player.equaliser.Point
import app.crate.player.equaliser.Preset
import app.crate.player.settings.Mode
import app.crate.player.settings.PlayerButton
import app.crate.player.settings.Settings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.annotation.Config

/** The equaliser's pages in settings, and the panel on now playing. */
class EqualiserScreensTest : ScreenTest() {
    private val tuning get() = settings.equaliser.value.tuning(output.value.key)

    /** Scrolls to it, unless it's in a part that stays in place. */
    private fun SemanticsNodeInteraction.intoView() = apply { runCatching { performScrollTo() } }

    private fun tap(text: String) {
        screen.onAllNodes(hasText(text)).onLast().intoView().performClick()
        screen.waitForIdle()
    }

    private fun openPlayer() {
        screen.onNode(SemanticsMatcher("mini") { it.config.getOrNull(SemanticsActions.OnClick)?.label == "Open now playing" }).performClick()
        screen.waitForIdle()
    }

    private fun openPanel() {
        button("Speaker and sound").assertIsDisplayed().performClick()
        screen.waitForIdle()
    }

    private fun slide(name: String, right: Boolean) {
        button(name).intoView().performTouchInput {
            down(center)
            repeat(6) { moveBy(Offset(width * if (right) 0.1f else -0.1f, 0f)) }
            up()
        }
        screen.waitForIdle()
    }

    private fun wholePanel(name: String) {
        openPlayer()
        save("$name-player")
        openPanel()
        save("$name-panel")
        slide("Bass", right = true)
        assertTrue(tuning.on && tuning.bass > 0)
        assertNotNull(equaliser.curve)
        slide("Crate's volume", right = false)
        assertTrue(settings.behaviour.value.volume < 60)
        slide("Crate's volume", right = true)
        assertTrue(settings.behaviour.value.volume > 100)
        assertEquals(settings.behaviour.value, Settings(context.getSharedPreferences("ui", Context.MODE_PRIVATE)).behaviour.value)
        tap("Flat")
        save("$name-panel-presets")
        tap("Warm")
        assertEquals("Warm", tuning.preset)
        save("$name-panel-changed")
        tap("Full equaliser")
        screen.onNodeWithText("Advanced").intoView().assertIsDisplayed()
        save("$name-equaliser")
        tap("Advanced")
        save("$name-advanced")
    }

    @Test
    fun panelChangesTheSoundAndLeadsToThePages() = wholePanel("eq")

    @Test
    @Config(qualifiers = "w320dp-h480dp-night-xhdpi")
    fun panelOnASmallPhone() = wholePanel("eq-small")

    @Test
    @Config(qualifiers = "w820dp-h360dp-land-night-xhdpi")
    fun panelOnAPhoneHeldSideways() = wholePanel("eq-sideways")

    @Test
    fun panelInLight() {
        settings.change { copy(mode = Mode.Light) }
        wholePanel("eq-light")
    }

    @Test
    @Config(qualifiers = "w1280dp-h800dp-land-night-xhdpi")
    fun panelOnATablet() {
        openPanel()
        save("eq-wide-panel")
        tap("Full equaliser")
        save("eq-wide-equaliser")
    }

    @Test
    fun theHiddenButtonMovesToTheMenu() {
        settings.changeDetails { copy(hiddenButtons = setOf(PlayerButton.Speaker)) }
        openPlayer()
        screen.onAllNodesWithContentDescription("Speaker and sound").assertCountEquals(0)
        button("More for Harbour Lights").performClick()
        screen.waitForIdle()
        save("eq-hidden-menu")
        tap("Speaker and sound")
        screen.onNodeWithText("Full equaliser").assertExists()
    }

    @Test
    fun pagesSaveRenameAndDeleteAPreset() {
        button("Settings").performClick()
        tap("Playback")
        save("eq-playback")
        tap("Equaliser")
        tap("Advanced")
        button("1k hertz").intoView().performTouchInput {
            down(center)
            repeat(5) { moveBy(Offset(0f, height * 0.05f)) }
            up()
        }
        screen.waitForIdle()
        assertTrue(tuning.bands[5] < -1)
        tap("Save as preset")
        save("eq-name")
        screen.onNode(hasSetTextAction()).performTextReplacement("Mine")
        tap("Save")
        assertEquals("Mine", tuning.preset)
        assertTrue(!tuning.isChanged)
        back()
        tap("Mine")
        save("eq-presets")
        button("More for Mine").performClick()
        tap("Rename")
        screen.onNode(hasSetTextAction()).performTextReplacement("Better")
        tap("Rename")
        assertEquals("Better", tuning.preset)
        button("More for Better").performClick()
        tap("Delete")
        assertEquals("Flat", tuning.preset)
        tap("Undo")
        assertEquals("Better", tuning.preset)
    }

    @Test
    fun everyDeviceHasItsOwnAndCanBeForgotten() {
        equaliser.add(listOf(Preset("Gate - like Chu 2", listOf(Point(100.0, 2.0)))))
        equaliser.choose(output.value.key, "Warm")
        output.value = Output(OutputKind.Wired, "Wired earphones")
        equaliser.choose(output.value.key, "Gate - like Chu 2")
        output.value = Output.speaker
        assertNull(equaliser.curve)
        button("Settings").performClick()
        tap("Playback")
        tap("Equaliser")
        tap("Built-in speaker")
        screen.onNodeWithText("Wired earphones").assertIsDisplayed()
        screen.onNodeWithText("Gate - like Chu 2").assertIsDisplayed()
        save("eq-devices")
        // Another one can be set while it isn't in use.
        tap("Sony WF-C510")
        screen.onNodeWithText("Not in use now").assertIsDisplayed()
        save("eq-other-device")
        assertNull(equaliser.curve)
        tap("Sony WF-C510")
        button("More for Sony WF-C510").performClick()
        tap("Forget")
        screen.onNode(hasText("Sony WF-C510")).assertDoesNotExist()
    }
}
