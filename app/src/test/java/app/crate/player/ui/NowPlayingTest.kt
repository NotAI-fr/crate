package app.crate.player.ui

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import app.crate.player.settings.Settings
import android.content.Context
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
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
    fun songsInTheQueueOnlyMoveAfterHoldingTheHandle() {
        screen.runOnUiThread { queue.play(songs) }
        screen.onNode(hasText("Queue") and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)).performClick()
        screen.waitForIdle()
        fun next() = queue.state.value!!.next.map { it.song.title }
        val before = next()
        button("Drag Low Water").performTouchInput { drag(200f, hold = false) }
        screen.waitForIdle()
        assertEquals(before, next())
        button("Drag Low Water").performTouchInput { drag(200f) }
        screen.waitForIdle()
        assertEquals(before.toSet(), next().toSet())
        assertNotEquals("Low Water", next().first())
        // Holding it without moving changes nothing either.
        val after = next()
        button("Drag Low Water").performTouchInput { down(center); advanceEventTime(1000); up() }
        screen.waitForIdle()
        assertEquals(after, next())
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
    fun lyricsWithoutTimesAreScrolledByHand() {
        val song = File(songs[3].path)
        song.resolveSibling("${song.nameWithoutExtension}.lrc").writeText(
            (1..6).joinToString("\n\n") { verse -> "[Verse $verse: Mara Quill]\nThe last boat out is leaving slow\nWith nobody I used to know\nLine $verse of the tide" },
        )
        open()
        queue.next()
        button("Lyrics").performClick()
        fun shows(text: String) = screen.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()
        screen.waitUntil(10_000) { shows("[Verse 1: Mara Quill]") }
        // They stay where they are while the song plays.
        queue.seekTo(200_000)
        screen.mainClock.advanceTimeBy(3000)
        screen.onNodeWithText("[Verse 1: Mara Quill]").assertIsDisplayed()
        save("lyrics-plain")
        screen.onNodeWithText("Line 1 of the tide").performTouchInput { swipeUp(startY = 0f, endY = -1500f, durationMillis = 400) }
        screen.waitForIdle()
        assertFalse(shows("[Verse 1: Mara Quill]"))
        // They don't go back up by themselves either.
        screen.mainClock.advanceTimeBy(6000)
        assertFalse(shows("[Verse 1: Mara Quill]"))
        save("lyrics-plain-below")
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
        // Swiping down closes the queue first.
        screen.onNodeWithText("Mara Quill").performTouchInput { swipeDown(endY = 900f) }
        screen.waitForIdle()
        button("Cover").assertIsDisplayed()

        // The list itself can be pulled down for that when it has no played songs above it.
        queue.play(songs.takeLast(2))
        button("Queue").performClick()
        screen.waitForIdle()
        screen.onNodeWithText("Next songs (1)").assertIsDisplayed()
        screen.onAllNodesWithText("Last Boat Out").onLast().performTouchInput { swipeDown(endY = 700f) }
        screen.waitForIdle()
        button("Cover").assertIsDisplayed()
        button("Queue").performClick()
        screen.onNodeWithText("Next songs (1)").assertIsDisplayed()
        button("Lyrics").performClick()
        screen.waitForIdle()
        assertEquals(queueButton, button("Queue").fetchSemanticsNode().boundsInRoot)
    }

    private fun queueIsOpen(): Boolean {
        screen.waitForIdle()
        return screen.onAllNodesWithText("Next songs (1)").fetchSemanticsNodes().isNotEmpty()
    }

    /** Swipes from [from], in dp on the 360 by 820 screen, by [by] in steps of 16 ms. */
    private fun swipe(from: Offset, by: Offset, steps: Int = 8, end: TouchInjectionScope.() -> Unit = { up() }) =
        screen.onRoot().performTouchInput {
            down(from * density)
            repeat(steps) { moveBy(by * density / steps.toFloat(), 16) }
            end()
        }

    @Test
    fun aSwipeHomeDoesNotOpenTheQueue() {
        open()
        // Begins at the edge, or a little above it.
        swipe(Offset(180f, 815f), Offset(0f, -300f))
        assertFalse(queueIsOpen())
        swipe(Offset(180f, 785f), Offset(0f, -300f))
        assertFalse(queueIsOpen())
        // Android takes the touch over halfway.
        swipe(Offset(180f, 700f), Offset(0f, -300f)) { cancel() }
        assertFalse(queueIsOpen())
        button("Cover").assertIsDisplayed()
        swipe(Offset(180f, 700f), Offset(0f, -300f))
        assertTrue(queueIsOpen())
        // Neither does it close it.
        swipe(Offset(180f, 600f), Offset(0f, 200f)) { cancel() }
        assertTrue(queueIsOpen())
    }

    @Test
    fun onlyAClearSwipeUpOpensTheQueue() {
        open()
        // Sideways with some height, over the title and over the buttons.
        swipe(Offset(300f, 600f), Offset(-200f, -120f))
        assertFalse(queueIsOpen())
        swipe(Offset(300f, 740f), Offset(-200f, -120f))
        assertFalse(queueIsOpen())
        // A twitch, however quick.
        swipe(Offset(180f, 600f), Offset(0f, -30f), steps = 2)
        assertFalse(queueIsOpen())
        // Short and quick, slow and long, or a little slanted is fine.
        swipe(Offset(180f, 600f), Offset(0f, -70f), steps = 4)
        assertTrue(queueIsOpen())
        button("Queue").performClick()
        assertFalse(queueIsOpen())
        swipe(Offset(180f, 700f), Offset(60f, -160f), steps = 60)
        assertTrue(queueIsOpen())
    }

    @Test
    fun aSwipeHomeOverTheTabsDoesNotChangeThem() {
        screen.onNode(hasText("Library") and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)).performClick()
        screen.waitForIdle()
        swipe(Offset(300f, 790f), Offset(-90f, -300f))
        swipe(Offset(300f, 790f), Offset(-200f, 0f)) { cancel() }
        screen.waitForIdle()
        assertFalse(queueIsOpen())
        swipe(Offset(300f, 790f), Offset(-200f, 0f))
        assertTrue(queueIsOpen())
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

    /** The song itself waits for the slide to end, but its title and details shouldn't. */
    @Test
    fun theTitleChangesWhileTheCoverStillSlides() {
        open()
        screen.waitForIdle()
        screen.mainClock.autoAdvance = false
        button("Cover").performTouchInput { swipeLeft(durationMillis = 100) }
        repeat(4) { screen.mainClock.advanceTimeByFrame() }
        assertEquals("Harbour Lights", current)
        screen.onNodeWithText("Night Ferry, 2024, track 4 of 12").assertExists()
        assertTrue(screen.onAllNodes(hasText("Last Boat Out")).fetchSemanticsNodes().isNotEmpty())
        screen.mainClock.autoAdvance = true
        screen.waitForIdle()
        assertEquals("Last Boat Out", current)
        screen.onNodeWithText("Last Boat Out").assertIsDisplayed()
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
    fun playedSongsAreInAPaneAboveTheQueue() {
        // With Consume on they are no longer in the queue itself.
        queue.toggleConsume()
        queue.play(List(4) { songs }.flatten())
        repeat(9) { queue.next(); screen.waitForIdle() }
        screen.onNode(hasText("Queue") and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)).performClick()
        screen.mainClock.advanceTimeBy(1000)
        checkPanes("queue", "Playing now")

        // Playing one again leads back to the upcoming songs.
        button("Played (9)").performClick()
        screen.waitForIdle()
        screen.onAllNodesWithText("Cast Off").onLast().performClick()
        screen.waitForIdle()
        assertEquals("Cast Off", current)
        screen.onNodeWithText("Playing now").assertIsDisplayed()

        open()
        button("Queue").performClick()
        screen.mainClock.advanceTimeBy(1000)
        checkPanes("panel", "Next songs (6)")
    }

    /** Pulls to the played songs and back again. */
    private fun checkPanes(picture: String, heading: String) {
        val line = button("Played (9)").fetchSemanticsNode().boundsInRoot
        val list = screen.onNodeWithText(heading)
        save("$picture-next")
        // A short pull springs back.
        list.performTouchInput { swipe(center, center + Offset(0f, 60f), durationMillis = 600) }
        screen.waitForIdle()
        assertEquals(line, button("Played (9)").fetchSemanticsNode().boundsInRoot)

        list.performTouchInput { down(center); repeat(10) { moveBy(Offset(0f, 30f)) } }
        screen.waitForIdle()
        save("$picture-pulling")
        list.performTouchInput { advanceEventTime(200); up() }
        screen.waitForIdle()
        val below = screen.onAllNodes(hasContentDescriptionStarting("Up next")).onLast()
        below.assertIsDisplayed()
        assertTrue(below.fetchSemanticsNode().boundsInRoot.top > line.bottom)
        assertEquals(0, screen.onAllNodes(hasText(heading)).fetchSemanticsNodes().size)
        save("$picture-played")

        screen.onAllNodesWithText("Last Boat Out").onLast().performTouchInput { swipe(center, center - Offset(0f, 320f), durationMillis = 300) }
        screen.waitForIdle()
        assertEquals(line, button("Played (9)").fetchSemanticsNode().boundsInRoot)
    }

    private fun hasContentDescriptionStarting(start: String) = SemanticsMatcher("starts with $start") { node ->
        node.config.getOrNull(SemanticsProperties.ContentDescription)?.any { it.startsWith(start) } == true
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

    @Test
    fun nowPlayingComesBackWithTheCoverAfterTheQueue() {
        open()
        button("Queue").performClick()
        screen.waitForIdle()
        button("More for Harbour Lights").performClick()
        screen.onNodeWithText("Stop").performClick()
        screen.waitForIdle()
        queue.play(songs)
        screen.waitForIdle()
        // Pulled up from the mini player instead of tapped.
        screen.onNode(SemanticsMatcher("mini") { it.config.getOrNull(SemanticsActions.OnClick)?.label == "Open now playing" })
            .performTouchInput { swipeUp(endY = -900f) }
        screen.waitForIdle()
        button("Cover").assertIsDisplayed()
        assertEquals("Off", button("Queue").fetchSemanticsNode().config[SemanticsProperties.StateDescription])
    }

    @Test
    fun longTitlesScrollUnlessThatIsSwitchedOff() {
        val title = "Harbour Lights (feat. Lena Voss, Ossia and the Night Ferry Orchestra)"
        queue.play(listOf(songs[2].copy(title = title)))
        screen.mainClock.advanceTimeBy(1000)
        save("long-mini-start")
        screen.mainClock.advanceTimeBy(4000)
        save("long-mini-later")
        open()
        screen.mainClock.advanceTimeBy(6000)
        save("long-title")
        settings.changeDetails { copy(scrollTitles = false) }
        screen.waitForIdle()
        save("long-title-cut")
        assertFalse(Settings(context.getSharedPreferences("ui", Context.MODE_PRIVATE)).details.value.scrollTitles)
    }
}
