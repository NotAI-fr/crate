package app.crate.player.ui

import android.content.Context
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.crate.player.library.Song
import app.crate.player.radio.SoundDatabase
import app.crate.player.radio.Sounds
import app.crate.player.settings.RadioChoice
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.StateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RadioChoiceTest : ScreenTest() {
    private val gate = CompletableDeferred<Unit>()
    private var styled = 0

    override fun moreSongs(music: File): List<Song> = List(16) { index ->
        val file = File(music, "Song $index.mp3").apply { writeText("$index") }
        Song(file.path, file.length(), file.lastModified(), "Song $index", artist = "Ossia", durationMs = 180_000)
    }

    override fun stylesOf(songs: StateFlow<Map<String, Song>?>): Sounds {
        val context: Context = ApplicationProvider.getApplicationContext()
        val database = Room.inMemoryDatabaseBuilder(context, SoundDatabase::class.java).build()
        return Sounds(CoroutineScope(Dispatchers.Default + Job()), database.sounds(), songs, works = true, reader = { file ->
            if (++styled > 5) gate.await()
            FloatArray(384) { file.name.hashCode() % (it + 5) / 10f }
        })
    }

    private fun waitFor(text: String) = screen.waitUntil(10_000) { screen.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }

    @Test
    fun theTwoRadiosCanBeComparedOnceBothAreReady() {
        button("Settings").performClick()
        screen.onNodeWithText("Playback").performClick()
        screen.waitForIdle()
        screen.onNodeWithText("Analyse now").performScrollTo().performClick()
        waitFor("20 of 20 songs analysed")
        waitFor("Preparing Radio A and Radio B: 5 of 20 songs. After that you can compare them here.")
        waitFor("Analysing your songs")
        assertTrue(sounds.isUnfinished())
        screen.onNodeWithText("Analysing your songs").performScrollTo()
        save("radio-preparing")
        gate.complete(Unit)
        waitFor("All songs are analysed")
        screen.onNodeWithText("Radio B").performScrollTo()
        save("radio-choice")
        screen.onNodeWithText("Radio B").performClick()
        assertEquals(RadioChoice.B, settings.behaviour.value.radio)
        screen.onNodeWithText("Radio A").performClick()
        assertEquals(RadioChoice.A, settings.behaviour.value.radio)
    }
}
