package app.crate.player.ui

import android.content.Context
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import app.crate.player.settings.ColourPair
import app.crate.player.settings.Colours
import app.crate.player.settings.Mode
import app.crate.player.settings.Settings
import app.crate.player.settings.Strength
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** How far the slider reaches past the end of its line, where the mark can be. */
private const val GRIP_PX = 20f

/** The settings, and what the whole app looks like with them. */
class SettingsScreensTest : ScreenTest() {
    private val appearance get() = settings.appearance.value

    private fun tap(text: String) {
        // Buttons at the top of a screen, in a sheet or in a message don't scroll.
        val target = screen.onNodeWithText(text)
        if (!runCatching { target.assertIsDisplayed() }.isSuccess) target.performScrollTo()
        target.performClick()
        screen.waitForIdle()
    }

    private fun openAppearance() {
        button("Settings").performClick()
        screen.waitForIdle()
        tap("Look")
    }

    @Test
    fun everyScreenLeadsBackToTheOneAbove() {
        button("Settings").performClick()
        save("settings")
        for (page in listOf("Look", "Home & tabs", "Now playing", "Lyrics", "Playback", "Queue & gestures", "Music & backup")) {
            tap(page)
            save("settings-$page")
            screen.onAllNodes(hasScrollToNodeAction() or SemanticsMatcher.keyIsDefined(SemanticsActions.ScrollBy)).onFirst()
                .performTouchInput { swipeUp(durationMillis = 100) }
            screen.waitForIdle()
            save("settings-$page-below")
            button("Back").performClick()
            screen.waitForIdle()
        }
        tap("Look")
        tap("Custom")
        button("Back").performClick()
        screen.waitForIdle()
        screen.onNodeWithText("Pure black background").assertIsDisplayed()
        button("Back").performClick()
        screen.waitForIdle()
        button("Back").performClick()
        screen.waitForIdle()
        button("Settings").assertIsDisplayed()
    }

    @Test
    fun choicesTakeEffectAndAreRemembered() {
        openAppearance()
        save("appearance")
        assertEquals(Strength.Medium, appearance.strengths.of(Colours.MaterialYou, dark = true))
        tap("Monochrome")
        save("appearance-monochrome")
        button("Strength").performScrollTo().performTouchInput { down(Offset(width - GRIP_PX, centerY)); repeat(5) { moveBy(Offset(-width * 0.1f, 0f)) }; up() }
        screen.waitForIdle()
        assertEquals(Strength.Medium, appearance.strengths.of(Colours.Monochrome, dark = true))
        assertEquals(Strength.Medium, appearance.strengths.of(Colours.Monochrome, dark = false))
        tap("Light")
        button("Strength").performTouchInput { down(center); up() }
        button("Strength").performTouchInput { down(Offset(GRIP_PX, centerY)); up() }
        screen.waitForIdle()
        assertEquals(Strength.VeryLow, appearance.strengths.of(Colours.Monochrome, dark = false))
        assertEquals(Strength.Medium, appearance.strengths.of(Colours.Monochrome, dark = true))
        tap("Pure black background")
        assertTrue(appearance.pureBlack)
        save("appearance-light")
        assertEquals(appearance, Settings(context.getSharedPreferences("ui", Context.MODE_PRIVATE)).appearance.value)
    }

    @Test
    fun customColoursCanBePickedSwappedAndSaved() {
        openAppearance()
        tap("Custom")
        assertEquals(Colours.Custom, appearance.colours)
        save("custom")
        button("Main colour: Lime").performClick()
        button("Second colour: Violet").performScrollTo().performClick()
        assertEquals(ColourPair(0xC5F05A, 0x7B5BD6), appearance.custom)
        button("Swap the two colours").performScrollTo().performClick()
        val swapped = ColourPair(0x7B5BD6, 0xC5F05A)
        assertEquals(swapped, appearance.custom)
        button("Save this pair").performScrollTo().performClick()
        assertTrue(swapped in appearance.savedPairs)
        button("Remove this pair").performScrollTo().performClick()
        assertFalse(swapped in appearance.savedPairs)
        tap("Undo")
        assertTrue(swapped in appearance.savedPairs)

        button("Main colour: pick any colour").performScrollTo().performClick()
        screen.waitForIdle()
        save("picker")
        screen.onNode(hasText("Code")).performTextReplacement("#3366")
        screen.onNode(hasText("Code")).performTextReplacement("#336699")
        tap("Use this colour")
        assertEquals(0x336699, appearance.custom.main)
        save("custom-own-colour")
        button("Second colour: pick any colour").performScrollTo().performClick()
        screen.onNodeWithContentDescription("Lightness and strength of the colour")
            .performTouchInput { down(center); moveTo(topRight); up() }
        screen.onNode(hasContentDescription("Colour")).performTouchInput { down(center); up() }
        tap("Use this colour")
        assertEquals(0x00FFFF, appearance.custom.second)
    }

    @Test
    fun pausingCanBeSwitched() {
        button("Settings").performClick()
        tap("Playback")
        tap("The volume reaches zero")
        tap("Headphones or Bluetooth disconnect")
        assertTrue(settings.behaviour.value.pauseAtZeroVolume)
        assertFalse(settings.behaviour.value.pauseOnDisconnect)
        assertEquals(settings.behaviour.value, Settings(context.getSharedPreferences("ui", Context.MODE_PRIVATE)).behaviour.value)
    }

    @Test
    fun messagesAreShortAndCanBeSwitchedOff() {
        val pushDown = {
            screen.onNode(SemanticsMatcher("mini") {
                it.config.getOrNull(SemanticsActions.OnClick)?.label == "Open now playing"
            }).performTouchInput { swipeDown(startY = 10f, endY = 150f) }
            screen.waitForIdle()
        }
        pushDown()
        screen.onNodeWithText("Stopped").assertIsDisplayed()
        save("message")
        screen.mainClock.advanceTimeBy(3000)
        screen.onNodeWithText("Stopped").assertDoesNotExist()

        queue.togglePlaying()
        screen.waitForIdle()
        button("Settings").performClick()
        tap("Queue & gestures")
        tap("Pop-up messages")
        save("messages-off")
        assertFalse(settings.behaviour.value.messages)
        assertFalse(Settings(context.getSharedPreferences("ui", Context.MODE_PRIVATE)).behaviour.value.messages)
        pushDown()
        assertTrue(queue.state.value!!.stopped)
        screen.onNodeWithText("Stopped").assertDoesNotExist()
    }

    /** Pictures of the main screens in every look. They only show that nothing crashes. */
    @Test
    fun everyLookCanBeShown() {
        queue.toggleConsume()
        queue.seekTo(84_000)
        queue.togglePlaying()
        val tab = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)
        for (colours in Colours.entries) for (mode in listOf(Mode.Dark, Mode.Light)) for (strength in Strength.entries) {
            settings.change {
                copy(
                    colours = colours, mode = mode, custom = ColourPair(0xC5F05A, 0x7B5BD6),
                    strengths = strengths.with(colours, mode == Mode.Dark, strength),
                )
            }
            val name = "$colours-$mode-$strength"
            fun look(what: String) {
                // The mark of the last touch is gone by then.
                screen.mainClock.advanceTimeBy(1000)
                save("look-$name-$what")
            }
            look("folders")
            screen.onNode(hasText("Queue") and tab).performClick()
            look("queue")
            screen.onNode(SemanticsMatcher("mini") {
                it.config.getOrNull(SemanticsActions.OnClick)?.label == "Open now playing"
            }).performClick()
            look("playing")
            screen.onNodeWithText("Mara Quill").performTouchInput { down(center); repeat(6) { moveBy(Offset(0f, 120f)) }; up() }
            screen.waitForIdle()
            screen.onNode(hasText("Folders") and tab).performClick()
        }
    }
}
