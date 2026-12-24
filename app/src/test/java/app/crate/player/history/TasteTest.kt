package app.crate.player.history

import app.crate.player.library.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TasteTest {
    private val now = 1_800_000_000_000
    private val day = 24 * 60 * 60 * 1000L
    private val song = Song("/m/Low Water.mp3", 1, 1, title = "Low Water", artist = "Mara Quill", durationMs = 200_000)
    private val other = song.copy(path = "/m/Undertow.mp3", title = "Undertow", artist = "Ossia feat. Mara Quill")

    private fun play(heardMs: Long?, ended: Ended, path: String? = song.path, daysAgo: Int = 0) =
        Play(0, now - daysAgo * day, "Low Water", "Mara Quill", null, path, if (path == null) 0 else 200_000, heardMs, ended)

    private fun learn(vararg plays: Play) = learn(plays.toList(), listOf(song, other).associateBy { it.path }, setOf(other.path), now)

    @Test
    fun playsAndEarlySkipsAreCounted() {
        val known = learn(
            play(200_000, Ended.Finished),
            play(10_000, Ended.Skipped),
            // Late in the song a skip says nothing against it.
            play(150_000, Ended.Skipped),
            play(5_000, Ended.Other),
        ).getValue(song.path)
        assertEquals(2.0, known.plays, 0.01)
        assertEquals(1.0, known.skips, 0.01)
        assertEquals(now, known.lastAt)
    }

    @Test
    fun onlyTheLatestTurnSaysWhetherItWasJustSkipped() {
        val skip = play(5_000, Ended.Skipped, daysAgo = 2)
        assertEquals(true, learn(play(null, Ended.Unknown, daysAgo = 3), skip).getValue(song.path).justSkipped)
        assertEquals(false, learn(skip, play(null, Ended.Unknown, daysAgo = 1)).getValue(song.path).justSkipped)
        assertEquals(false, learn().getValue(song.path).justSkipped)
    }

    @Test
    fun playsFromElsewhereAndOfMovedFilesFindTheirSong() {
        val known = learn(play(null, Ended.Unknown, path = null, daysAgo = 3), play(200_000, Ended.Finished, path = "/old/a.mp3", daysAgo = 5))
        assertEquals(now - 3 * day, known.getValue(song.path).lastAt)
        assertTrue(known.getValue(song.path).plays > 1.9)
        assertNull(known.getValue(other.path).lastAt)
        assertTrue(known.getValue(other.path).liked)
    }

    @Test
    fun longAgoCountsForLessAndAMomentIsNotATurn() {
        assertEquals(0.5, learn(play(200_000, Ended.Finished, daysAgo = 120)).getValue(song.path).plays, 0.01)
        assertNull(learn(play(5_000, Ended.Other)).getValue(song.path).lastAt)
        assertEquals(now, learn(play(5_000, Ended.Skipped)).getValue(song.path).lastAt)
    }

    @Test
    fun artistsAreKnownByTheFirstOfThem() {
        assertEquals("mara quill", learn().getValue(song.path).artist)
        assertEquals("ossia", learn().getValue(other.path).artist)
    }

    @Test
    fun versionsOfASongAreRecognised() {
        val work = workOf("Low Water", "mara quill")
        for (title in listOf("Low Water [v3]", "Low Water (Demo) [V1]", "Low Water v2", "Low Water - Live at Home", "Low Water (feat. Ossia)", "Low Water - Slowed")) {
            assertEquals(title, work, workOf(title, "mara quill"))
        }
        for (title in listOf("High Water", "Low Water Mark", "Mara Quill - Low Water", "(Water)")) assertNotEquals(work, workOf(title, "mara quill"))
        assertNotEquals(work, workOf("Low Water", "ossia"))
        assertNotEquals(workOf("Mara Quill - Undertow", null), workOf("Mara Quill - Low Water", null))
    }
}
