package app.crate.player.ui

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import app.crate.player.playback.ShuffleKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShuffleKindsTest : ScreenTest() {
    private val state get() = queue.state.value!!

    @Test
    fun holdingTheShuffleButtonChoosesHowToShuffle() {
        screen.onNode(SemanticsMatcher("opens now playing") {
            it.config.getOrNull(SemanticsActions.OnClick)?.label == "Open now playing"
        }).performClick()
        screen.waitForIdle()
        queue.previousSong()
        for (kind in listOf(ShuffleKind.Smart, ShuffleKind.Fresh)) {
            button("Shuffle").performTouchInput { longClick() }
            screen.waitForIdle()
            screen.waitUntil(5000) { screen.onAllNodes(hasText("Fully random")).fetchSemanticsNodes().isNotEmpty() }
            if (kind == ShuffleKind.Fresh) save("shuffle-kinds")
            screen.onNodeWithText(kind.name).performClick()
            screen.waitForIdle()
            assertEquals(kind, state.shuffleKind)
            assertTrue(state.shuffled)
            screen.onNode(hasContentDescription("Shuffle") and SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "On, $kind")).assertExists()
            screen.mainClock.advanceTimeBy(1000)
            save("shuffle-$kind")
        }
        // A tap is still only on or off.
        button("Shuffle").performClick()
        screen.waitForIdle()
        assertFalse(state.shuffled)
        button("Shuffle").performClick()
        screen.waitForIdle()
        assertTrue(state.shuffled)
        assertEquals(ShuffleKind.Fresh, state.shuffleKind)
    }

    @Test
    fun aShortHoldIsEnough() {
        screen.onNode(SemanticsMatcher("opens now playing") {
            it.config.getOrNull(SemanticsActions.OnClick)?.label == "Open now playing"
        }).performClick()
        screen.waitForIdle()
        button("Shuffle").performTouchInput { down(center); advanceEventTime(150); up() }
        screen.waitForIdle()
        assertTrue(state.shuffled)
        assertTrue(screen.onAllNodes(hasText("Fully random")).fetchSemanticsNodes().isEmpty())
        screen.mainClock.autoAdvance = false
        button("Shuffle").performTouchInput { down(center) }
        screen.mainClock.advanceTimeBy(240)
        // The sheet slides in while the finger is still down.
        repeat(20) {
            screen.mainClock.advanceTimeByFrame()
            screen.waitForIdle()
        }
        screen.onNodeWithText("Fully random").assertIsDisplayed()
    }

    @Test
    fun swipingTheShuffleButtonChangesTheKindAtOnce() {
        screen.onNode(SemanticsMatcher("opens now playing") {
            it.config.getOrNull(SemanticsActions.OnClick)?.label == "Open now playing"
        }).performClick()
        screen.waitForIdle()
        fun swipe(by: Float) {
            button("Shuffle").performTouchInput { swipe(center, center.copy(x = center.x + by), durationMillis = 100) }
            screen.waitForIdle()
        }
        val song = state.current
        swipe(-80f)
        assertEquals(ShuffleKind.Smart, state.shuffleKind)
        assertTrue(state.shuffled)
        assertTrue(screen.onAllNodes(hasText("Smart shuffle")).fetchSemanticsNodes().isNotEmpty())
        save("shuffle-swiped")
        // One step for each swipe, however long it is.
        swipe(-300f)
        assertEquals(ShuffleKind.Fresh, state.shuffleKind)
        swipe(-80f)
        assertEquals(ShuffleKind.Normal, state.shuffleKind)
        swipe(80f)
        assertEquals(ShuffleKind.Fresh, state.shuffleKind)
        assertTrue(state.shuffled)
        assertEquals(song, state.current)
        // Neither the menu nor a tap comes out of it.
        assertTrue(screen.onAllNodes(hasText("Fully random")).fetchSemanticsNodes().isEmpty())
    }
}
