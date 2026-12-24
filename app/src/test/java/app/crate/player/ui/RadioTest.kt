package app.crate.player.ui

import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import app.crate.player.library.Song
import app.crate.player.settings.Analyse
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RadioTest : ScreenTest() {
    private val titles = listOf(
        "Slow Current", "Paper Boats", "Undertow", "Glass Weather", "North Pier", "Salt and Static", "Lanterns", "Half a Mile Out",
        "Second Tide", "Driftwood", "Signal Fires", "Shallow Sleep", "Windward", "Blue Hour", "Anchor Street", "Long Way Round",
    )
    private val gate = CompletableDeferred<Unit>()
    private var heard = 0

    override fun moreSongs(music: File): List<Song> = titles.mapIndexed { index, title ->
        val file = File(music, "Various").apply { mkdir() }.resolve("$title.mp3").apply { writeText(title) }
        val artist = listOf("Ossia", "The Low Tides", "Juno Vale", "Kestrel")[index % 4]
        Song(file.path, file.length(), file.lastModified(), title, artist = artist, album = "Singles", durationMs = 180_000L + index * 3000, cover = coverOf(artist))
    }

    override suspend fun soundOf(file: File): FloatArray {
        // Halfway there is time to look at the screen.
        if (++heard > 8) gate.await()
        return super.soundOf(file)
    }

    private fun waitFor(text: String) = screen.waitUntil(10_000) { screen.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }

    private fun startRadio() {
        screen.onNode(hasContentDescription("Folders") or hasText("Folders")).performClick()
        screen.onNodeWithText("Night Ferry").performClick()
        screen.waitForIdle()
        button("More for Low Water").performClick()
        screen.waitForIdle()
        waitFor("Start radio")
    }

    @Test
    fun aRadioSaysWhenItIsNotReadyAndPlaysWhenItIs() {
        startRadio()
        save("radio-menu")
        screen.onNodeWithText("Start radio").performClick()
        waitFor("Radio isn't ready yet")
        waitFor("0 of 20 songs analysed")
        screen.onNodeWithText("Analyse now").performClick()
        waitFor("8 of 20 songs analysed")
        waitFor("OK")
        save("radio-not-ready")
        gate.complete(Unit)
        waitFor("Radio is ready")
        screen.onNodeWithText("Start radio").performClick()
        screen.waitUntil(10_000) { queue.state.value?.current?.song?.title == "Low Water" }
        val state = queue.state.value!!
        assertTrue(state.playing)
        assertEquals(19, state.next.size)
        assertTrue(state.autoplayed.isEmpty())
        waitFor("Radio from Low Water")
        save("radio-started")
    }

    @Test
    fun theSettingsShowHowFarItIs() {
        button("Settings").performClick()
        screen.onNodeWithText("Playback").performClick()
        screen.waitForIdle()
        screen.onNodeWithText("Analyse now").performScrollTo().performClick()
        waitFor("8 of 20 songs analysed")
        waitFor("Analysing your songs")
        save("radio-settings")
        screen.onNodeWithText("Autoplay").performClick()
        assertFalse(settings.behaviour.value.autoplay)
        // Which also stops what is going on.
        screen.onNodeWithText("Never").performScrollTo().performClick()
        assertEquals(Analyse.Never, settings.behaviour.value.analyse)
        waitFor("Analyse now")
        gate.complete(Unit)
        screen.onNodeWithText("Analyse now").performScrollTo().performClick()
        waitFor("All songs are analysed")
    }

    @Test
    fun theQueueShowsWhatAutoplayAdded() {
        gate.complete(Unit)
        runBlocking { sounds.work() }
        queue.play(songs.take(1))
        screen.waitForIdle()
        queue.carryOn(queue.state.value!!.current!!.id, library.songs.value!!.values.filter { it.title in titles.take(7) })
        queue.add(songs.drop(2).take(1))
        screen.waitForIdle()
        screen.onNode(hasContentDescription("Queue") or hasText("Queue")).performClick()
        screen.waitForIdle()
        waitFor("Autoplay, songs that sound similar")
        save("radio-autoplay")
    }
}
