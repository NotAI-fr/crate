package app.crate.player.ui

import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import app.crate.player.library.Song
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class RadioWaitingTest : ScreenTest() {
    private val gate = CompletableDeferred<Unit>()

    override fun moreSongs(music: File): List<Song> = List(60) { index ->
        val file = File(music, "Various").apply { mkdir() }.resolve("$index.mp3").apply { writeText("$index") }
        Song(file.path, file.length(), file.lastModified(), "Song $index", artist = "Artist ${index % 9}", album = "Singles", durationMs = 180_000)
    }

    override suspend fun soundOf(file: File): FloatArray {
        if (file.path == slow.path) gate.await()
        return super.soundOf(file)
    }

    private val slow get() = songs.first { it.title == "Low Water" }

    private fun waitFor(text: String) = screen.waitUntil(10_000) { screen.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }

    @Test
    fun aRadioFromASongThatIsNotAnalysedYetSaysWhatItIsWaitingFor() {
        runBlocking { library.songs.value!!.values.filter { it.path != slow.path }.forEach { sounds.hurry(it) } }
        screen.onNode(hasContentDescription("Folders") or hasText("Folders")).performClick()
        screen.onNodeWithText("Night Ferry").performClick()
        screen.waitForIdle()
        button("More for Low Water").performClick()
        waitFor("Start radio")
        screen.onNodeWithText("Start radio").performClick()
        waitFor("Analysing Low Water for its radio")
        save("radio-waiting")
        assertEquals("Harbour Lights", queue.state.value?.current?.song?.title)

        gate.complete(Unit)
        waitFor("Radio from Low Water")
        screen.onNodeWithText("Analysing Low Water for its radio").assertDoesNotExist()
        assertEquals("Low Water", queue.state.value?.current?.song?.title)
    }
}
