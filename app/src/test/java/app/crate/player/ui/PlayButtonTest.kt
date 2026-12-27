package app.crate.player.ui

import android.content.Context
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.core.content.edit
import app.crate.player.history.Known
import app.crate.player.library.Song
import app.crate.player.settings.HomePart
import app.crate.player.settings.Settings
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The big button on Home for who only wants to hear music. */
class PlayButtonTest : ScreenTest() {
    private val loved = listOf("Slow Current", "Paper Boats", "Undertow", "Glass Weather")
    private val titles = loved + listOf("North Pier", "Salt and Static", "Lanterns", "Half a Mile Out", "Second Tide", "Driftwood", "Signal Fires", "Shallow Sleep")

    override fun moreSongs(music: File): List<Song> = titles.mapIndexed { index, title ->
        val file = File(music, "Various").apply { mkdir() }.resolve("$title.mp3").apply { writeText(title) }
        val artist = listOf("Ossia", "The Low Tides", "Juno Vale", "Kestrel")[index % 4]
        Song(file.path, file.length(), file.lastModified(), title, artist = artist, album = "Singles", durationMs = 180_000L + index * 3000, cover = coverOf(artist))
    }

    private fun waitFor(text: String) = screen.waitUntil(10_000) { screen.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }

    private fun getReady() {
        runBlocking { sounds.work() }
        screen.waitUntil(10_000) { sounds.progress.value?.isEnough == true && sounds.all.value.size == 16 }
        val day = 24 * 60 * 60 * 1000L
        val now = System.currentTimeMillis()
        known.value = library.songs.value!!.mapValues { (_, song) ->
            when (song.title) {
                "Slow Current" -> Known(plays = 6.0, lately = 4.0, lastAt = now - 2 * day)
                "Paper Boats" -> Known(plays = 6.0, lastAt = now - day - 1000)
                in loved -> Known(plays = 6.0, lastAt = now - 40 * day)
                "North Pier" -> Known()
                else -> Known(plays = 1.0, lastAt = now - 9 * day)
            }
        }
        screen.waitForIdle()
    }

    private val radio get() = queue.state.value!!.radio?.title

    @Test
    fun oneTapPlaysAndTheNextGoesSomewhereElse() {
        getReady()
        waitFor("Starts with a song you love")
        save("play-button")
        screen.onNodeWithText("Play").performClick()
        waitFor("Something else")
        val first = radio
        assertTrue(first in loved)
        assertEquals(first, queue.state.value!!.current!!.song.title)
        assertTrue(queue.state.value!!.playing)
        assertEquals(15, queue.state.value!!.next.size)
        screen.onNodeWithText("Playing songs like $first").assertIsDisplayed()
        waitFor("Radio from $first")
        save("play-button-on")

        screen.onNodeWithText("Something else").performClick()
        screen.waitUntil(10_000) { radio != first }
        assertTrue(radio in loved)
        assertNotEquals(first, radio)
        waitFor("Radio from $radio")
        screen.onNodeWithText("Undo").performClick()
        screen.waitUntil(10_000) { radio == first }

        // Any other queue isn't a radio.
        queue.play(songs)
        waitFor("Play")
        screen.onAllNodesWithText("Something else").assertCountEquals(0)
    }

    @Test
    fun saysWhenItIsNotReady() {
        waitFor("Starts with one of your songs")
        screen.onNodeWithText("Play").performClick()
        waitFor("Radio isn't ready yet")
        screen.onNodeWithText("For the Play button").assertIsDisplayed()
        save("play-button-not-ready")
        screen.onNodeWithText("Analyse now").performClick()
        waitFor("Radio is ready")
        screen.onNodeWithText("Start radio").performClick()
        waitFor("Something else")
    }

    @Test
    fun suggestionsAreAnOption() {
        getReady()
        screen.onAllNodesWithText("Or start with").assertCountEquals(0)
        button("Settings").performClick()
        screen.onNodeWithText("Home & tabs").performClick()
        screen.waitForIdle()
        screen.onNodeWithText("Suggestions").performScrollTo().performClick()
        screen.waitForIdle()
        assertTrue(settings.home.value.suggestions)
        assertEquals(settings.home.value, Settings(context.getSharedPreferences("ui", Context.MODE_PRIVATE)).home.value)
        save("play-button-settings")
        back()
        back()
        waitFor("Or start with")
        screen.onNodeWithText("More like Paper Boats").assertIsDisplayed()
        screen.onNodeWithText("Barely played yet").assertIsDisplayed()
        save("play-button-suggestions")
        screen.onNodeWithText("On repeat lately").performClick()
        waitFor("Radio from Slow Current")
        assertEquals("Slow Current", radio)
        waitFor("Something else")
        // That one is on now, so it isn't suggested any more.
        screen.waitUntil(10_000) { screen.onAllNodesWithText("On repeat lately").fetchSemanticsNodes().isEmpty() }

        button("Settings").performClick()
        screen.onNodeWithText("Home & tabs").performClick()
        screen.waitForIdle()
        button("Hide Play button").performScrollTo().performClick()
        screen.waitForIdle()
        screen.onAllNodes(hasText("Suggestions")).assertCountEquals(0)
    }

    @Test
    fun comesToAHomeThatWasArrangedBeforeButNotAgainOnceHidden() {
        val saved = context.getSharedPreferences("older", Context.MODE_PRIVATE)
        saved.edit { putString("home parts", "Pinned CarryOn") }
        val settings = Settings(saved)
        assertEquals(listOf(HomePart.Play, HomePart.Pinned, HomePart.CarryOn), settings.home.value.parts)
        settings.changeHome { copy(parts = parts - HomePart.Play) }
        assertEquals(listOf(HomePart.Pinned, HomePart.CarryOn), Settings(saved).home.value.parts)
        saved.edit { clear().putString("home parts", "") }
        assertEquals(emptyList<HomePart>(), Settings(saved).home.value.parts)
    }
}
