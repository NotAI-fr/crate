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
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import app.crate.player.settings.BarShape
import app.crate.player.settings.Blur
import app.crate.player.settings.Corners
import app.crate.player.settings.Details
import app.crate.player.settings.Glide
import app.crate.player.settings.InfoLines
import app.crate.player.settings.LyricsPosition
import app.crate.player.settings.LyricsSize
import app.crate.player.settings.RowSize
import app.crate.player.settings.Settings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The appearance settings that aren't about colours, and what they do to the screens. */
class DetailSettingsTest : ScreenTest() {
    private val details get() = settings.details.value
    private val tab = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)
    private val choice = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton)

    private fun choose(text: String) {
        screen.onNode(hasText(text) and choice).performScrollTo().performClick()
        screen.waitForIdle()
    }

    /** Pulls the slider all the way to the left or right. */
    private fun slide(name: String, right: Boolean) {
        button(name).performScrollTo().performTouchInput {
            down(center)
            repeat(6) { moveBy(Offset(width * if (right) 0.1f else -0.1f, 0f)) }
            up()
        }
        screen.waitForIdle()
    }

    private fun openPlayer() {
        screen.onNode(SemanticsMatcher("mini") {
            it.config.getOrNull(SemanticsActions.OnClick)?.label == "Open now playing"
        }).performClick()
        screen.waitForIdle()
    }

    private fun play() {
        queue.seekTo(16_000)
        queue.togglePlaying()
        screen.mainClock.advanceTimeBy(1000)
    }

    @Test
    fun everyChoiceIsRemembered() {
        button("Settings").performClick()
        screen.onNodeWithText("Appearance").performClick()
        for (part in listOf("Cover corners", "Tab names")) {
            screen.onNodeWithText(part).performScrollTo()
            save("details before $part")
        }
        slide("Cover blur", right = false)
        slide("Cover corners", right = true)
        choose("Straight")
        choose("One line")
        choose("Compact")
        screen.onNodeWithText("Covers in the queue").performScrollTo().performClick()
        slide("Text size", right = true)
        choose("Centre")
        slide("Scrolling", right = true)
        screen.onNodeWithText("Tab names").performScrollTo().performClick()
        save("details-changed")
        val wanted = Details(
            Blur.Off, Corners.Round, BarShape.Straight, InfoLines.One, RowSize.Compact, queueCovers = false,
            LyricsSize.VeryLarge, LyricsPosition.Centre, Glide.VeryGentle, tabNames = false,
        )
        assertEquals(wanted, details)
        assertEquals(wanted, Settings(context.getSharedPreferences("ui", Context.MODE_PRIVATE)).details.value)
    }

    @Test
    fun rowsAndTabsChange() {
        fun rowHeight() = screen.onNodeWithText("Last Boat Out").fetchSemanticsNode().boundsInRoot.height
        screen.onNode(hasText("Queue") and tab).performClick()
        screen.waitForIdle()
        val normal = rowHeight()
        save("rows-normal")
        settings.changeDetails { copy(rows = RowSize.Large) }
        screen.waitForIdle()
        assertTrue(rowHeight() > normal)
        save("rows-large")
        settings.changeDetails { copy(rows = RowSize.Compact, queueCovers = false, tabNames = false) }
        screen.waitForIdle()
        assertTrue(rowHeight() < normal)
        save("rows-compact")
        // Without names the icons still say what they are.
        screen.onNode(hasContentDescription("Folders") and tab).performClick()
        screen.waitForIdle()
        save("rows-compact-folders")
    }

    @Test
    fun nowPlayingChanges() {
        openPlayer()
        play()
        val about = "Night Ferry, 2024, track 3 of 12"
        for (blur in Blur.entries) {
            settings.changeDetails { copy(blur = blur) }
            screen.mainClock.advanceTimeBy(1000)
            save("playing-$blur")
        }
        settings.changeDetails { copy(corners = Corners.Round, bar = BarShape.Straight, info = InfoLines.One) }
        screen.mainClock.advanceTimeBy(1000)
        save("playing-round")
        screen.onNodeWithText(about).assertIsDisplayed()
        screen.onNodeWithText("FLAC, 1012 kbps, 44.1 kHz").assertDoesNotExist()
        settings.changeDetails { copy(corners = Corners.Square, info = InfoLines.Off, blur = Blur.Off) }
        screen.mainClock.advanceTimeBy(1000)
        save("playing-square")
        screen.onNodeWithText(about).assertDoesNotExist()
    }

    @Test
    fun lyricsFollowTheSongInEveryStyle() {
        openPlayer()
        play()
        button("Lyrics").performClick()
        for ((size, position, glide) in listOf(
            Triple(LyricsSize.Small, LyricsPosition.Left, Glide.Quick),
            Triple(LyricsSize.VeryLarge, LyricsPosition.Centre, Glide.VeryGentle),
        )) {
            settings.changeDetails { copy(lyricsSize = size, lyricsPosition = position, glide = glide) }
            for ((second, line) in listOf(16 to "And every light along the bay", 21 to "Is counting down the miles for me")) {
                queue.seekTo(second * 1000L)
                screen.waitUntil(10_000) {
                    screen.onAllNodes(hasText(line), useUnmergedTree = true).fetchSemanticsNodes().any {
                        it.config.getOrNull(SemanticsProperties.Selected) == true
                    }
                }
                screen.mainClock.advanceTimeBy(3000)
                screen.onNode(hasText(line), useUnmergedTree = true).assertIsDisplayed()
            }
            save("lyrics-$size-$position")
        }
    }
}
