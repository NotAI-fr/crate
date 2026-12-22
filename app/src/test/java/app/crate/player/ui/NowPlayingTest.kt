package app.crate.player.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeUp
import app.crate.player.library.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Now playing, the queue in it, the lyrics and the mini player. */
class NowPlayingTest : ScreenTest() {
    private val current get() = queue.state.value?.current?.song?.title

    private fun open() {
        screen.onNode(SemanticsMatcher("opens now playing") {
            it.config.getOrNull(SemanticsActions.OnClick)?.label == "Open now playing"
        }).performClick()
        button("Cover").assertIsDisplayed()
    }

    private fun isClosed() = screen.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.ContentDescription, listOf("Lyrics")))
        .fetchSemanticsNodes().isEmpty()

    @Test
    fun showsTheSongAndItsDetails() {
        open()
        screen.onNodeWithText("Mara Quill").assertIsDisplayed()
        screen.onNodeWithText("Night Ferry, 2024, track 3 of 12").assertIsDisplayed()
        screen.onNodeWithText("FLAC, 1012 kbps, 44.1 kHz").assertIsDisplayed()
        queue.toggleConsume()
        queue.seekTo(84_000)
        queue.togglePlaying()
        screen.mainClock.advanceTimeBy(1000)
        save("now-playing")
    }

    @Test
    fun swipingTheCoverChangesTheSong() {
        open()
        button("Cover").performTouchInput { swipeLeft() }
        screen.waitForIdle()
        assertEquals("Last Boat Out", current)
        button("Cover").performTouchInput { swipeRight() }
        screen.waitForIdle()
        button("Cover").performTouchInput { swipeRight() }
        screen.waitForIdle()
        assertEquals("Low Water", current)
        // A small nudge does nothing.
        button("Cover").performTouchInput { swipeLeft(startX = centerX, endX = centerX - 60, durationMillis = 1000) }
        screen.waitForIdle()
        assertEquals("Low Water", current)
        save("after-swiping")
    }

    @Test
    fun tappingTheCoverShowsLyricsAndTappingThoseGoesBack() {
        open()
        queue.seekTo(16_000)
        button("Cover").performClick()
        screen.waitUntil(10_000) {
            screen.onAllNodes(hasText("And every light along the bay"), useUnmergedTree = true).fetchSemanticsNodes().any {
                it.config.getOrNull(SemanticsProperties.Selected) == true
            }
        }
        screen.mainClock.advanceTimeBy(2000)
        save("lyrics")
        screen.onNodeWithText("And every light along the bay", useUnmergedTree = true).performTouchInput { down(center); up() }
        button("Cover").assertIsDisplayed()

        queue.next()
        button("Lyrics").performClick()
        screen.waitUntil(10_000) { screen.onAllNodes(hasText("Words of Last Boat Out")).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun aTapLeavesTheLyricsEvenWhileTheyScroll() {
        open()
        queue.seekTo(1_000)
        button("Lyrics").performClick()
        screen.waitUntil(10_000) { screen.onAllNodes(hasText("And every light along the bay")).fetchSemanticsNodes().isNotEmpty() }
        screen.waitForIdle()
        screen.mainClock.autoAdvance = false
        queue.seekTo(41_000)
        // Long enough to notice the jump and start scrolling, not long enough to arrive.
        screen.mainClock.advanceTimeBy(350)
        screen.onRoot().performTouchInput { down(center); up() }
        screen.mainClock.autoAdvance = true
        screen.waitForIdle()
        button("Cover").assertIsDisplayed()
    }

    @Test
    fun draggingTheBarMovesTheSong() {
        open()
        screen.onNode(SemanticsMatcher("bar") { it.config.getOrNull(SemanticsProperties.ProgressBarRangeInfo) is ProgressBarRangeInfo })
            .performTouchInput { down(center.copy(x = width * 0.1f)); moveTo(center); moveTo(center.copy(x = width * 0.75f)); up() }
        screen.waitForIdle()
        assertTrue("${queue.positionMs}", queue.positionMs in 160_000..185_000)

        // Also when the mark is taken hold of at the very start.
        queue.seekTo(0)
        screen.onNode(SemanticsMatcher("bar") { it.config.getOrNull(SemanticsProperties.ProgressBarRangeInfo) is ProgressBarRangeInfo })
            .performTouchInput { down(center.copy(x = 22f)); moveTo(center.copy(x = width * 0.3f)); moveTo(center); up() }
        screen.waitForIdle()
        assertTrue("${queue.positionMs}", queue.positionMs in 100_000..130_000)
    }

    @Test
    fun swipingDownClosesAndUpSlidesTheQueueInPlace() {
        open()
        screen.onNodeWithText("Mara Quill").performTouchInput { swipeDown(endY = 900f) }
        screen.waitForIdle()
        assertTrue(isClosed())

        screen.onNodeWithContentDescription("Next song").performTouchInput { swipeUp(endY = -900f) }
        screen.waitForIdle()
        button("Cover").assertIsDisplayed()

        val queueButton = button("Queue").fetchSemanticsNode().boundsInRoot
        screen.onNodeWithText("Mara Quill").performTouchInput { swipeUp(endY = -900f) }
        screen.onNodeWithText("Next songs (1)").assertIsDisplayed()
        save("queue-panel")
        assertEquals(queueButton, button("Queue").fetchSemanticsNode().boundsInRoot)
        // Pulling down closes the queue first.
        screen.onNodeWithText("Last Boat Out").performTouchInput { swipeDown(endY = 700f) }
        button("Cover").assertIsDisplayed()
        button("Queue").performClick()
        screen.onNodeWithText("Next songs (1)").assertIsDisplayed()
        button("Lyrics").performClick()
        screen.waitForIdle()
        assertEquals(queueButton, button("Queue").fetchSemanticsNode().boundsInRoot)
    }

    @Test
    fun pushingTheMiniPlayerDownStopsAndTheQueueCanCarryOn() {
        val mini = SemanticsMatcher("mini") { it.config.getOrNull(SemanticsActions.OnClick)?.label == "Open now playing" }
        // The tab, not the button on the folder.
        screen.onNode(hasText("Queue") and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)).performClick()
        screen.waitForIdle()
        save("queue")
        // On the Queue tab as well, in its usual place.
        screen.onNode(mini).performTouchInput { swipeDown(startY = 10f, endY = 150f) }
        screen.waitForIdle()
        assertTrue(queue.state.value!!.stopped)
        assertEquals(0, screen.onAllNodes(mini).fetchSemanticsNodes().size)
        save("stopped")

        button("Play").performClick()
        screen.waitForIdle()
        screen.onNode(mini).assertIsDisplayed()
        assertEquals("Harbour Lights", current)
    }

    @Test
    fun theMenuOffersWhatHasNoButton() {
        open()
        button("More for Harbour Lights").performClick()
        listOf("Go to folder", "Stop after this song", "Sleep timer", "Song details", "Stop").forEach {
            screen.onNodeWithText(it).assertIsDisplayed()
        }
        save("menu")
        screen.onNodeWithText("Sleep timer").performClick()
        screen.onNodeWithText("30 minutes").performClick()
        screen.waitForIdle()
        assertTrue(queue.state.value!!.sleepAt != null)
        button("More for Harbour Lights").performClick()
        screen.onNodeWithText("Stop").performClick()
        screen.waitForIdle()
        assertTrue(isClosed())
        assertTrue(queue.state.value!!.stopped)
    }

    /** The next swipe can begin while the cover of the last one is still sliding. */
    @Test
    fun everyFastSwipeCounts() {
        queue.play(List(3) { songs }.flatten())
        open()
        screen.mainClock.autoAdvance = false
        val finger = screen.onNode(isRoot())
        repeat(6) {
            finger.performTouchInput { down(Offset(centerX + 150, 400f)) }
            repeat(7) {
                screen.mainClock.advanceTimeByFrame()
                finger.performTouchInput { moveBy(Offset(-43f, 0f), delayMillis = 16) }
            }
            finger.performTouchInput { up() }
            screen.mainClock.advanceTimeBy(100)
        }
        screen.mainClock.autoAdvance = true
        screen.waitForIdle()
        assertEquals(6, queue.state.value!!.index)
    }

    @Test
    fun theQueueInNowPlayingOpensAtTheNextSong() {
        queue.play(List(8) { songs }.flatten(), startAt = 6)
        open()
        button("Queue").performClick()
        screen.waitForIdle()
        button("Queue").performClick()
        screen.waitForIdle()
        queue.previousSong()
        button("Queue").performClick()
        screen.waitForIdle()
        val top = screen.onNodeWithText("Next songs (26)").fetchSemanticsNode().boundsInRoot.bottom
        // The song that was playing before is the next one again.
        val first = screen.onAllNodesWithContentDescription("Remove Harbour Lights").onFirst().fetchSemanticsNode().boundsInRoot
        val second = screen.onAllNodesWithContentDescription("Remove Last Boat Out").onFirst().fetchSemanticsNode().boundsInRoot
        assertTrue(first.top >= top && first.top < second.top)
    }

    @Test
    fun swipingTheMiniPlayerChangesTheSong() {
        save("mini-player")
        screen.onNode(SemanticsMatcher("mini") {
            it.config.getOrNull(SemanticsActions.OnClick)?.label == "Open now playing"
        }).performTouchInput { swipeLeft(startX = width * 0.6f, endX = 20f) }
        screen.waitForIdle()
        assertEquals("Last Boat Out", current)
        assertTrue(isClosed())
    }
}
