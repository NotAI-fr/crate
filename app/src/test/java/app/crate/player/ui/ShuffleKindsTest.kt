package app.crate.player.ui

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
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
}
