package app.crate.player.library

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LyricsTest {
    @get:Rule
    val temp = TemporaryFolder()

    private fun lines(text: String) = parseLyrics(text)!!.lines.map { it.startMs to it.text }

    @Test
    fun readsTimesInEveryCommonSpelling() {
        assertEquals(
            listOf(1_000L to "one", 2_500L to "two", 3_120L to "three", 64_123L to "four", 6_000_000L to "five"),
            lines("[00:01]one\n[00:02.5] two \r\n[00:03.12]three\n[1:04:123]four\n[100:00.00]five"),
        )
    }

    @Test
    fun sortsRepeatedLinesAndJoinsOnesSungTogether() {
        assertEquals(
            listOf(1_000L to "chorus", 2_000L to "verse\ntranslation", 3_000L to "chorus"),
            lines("[00:01.00][00:03.00]chorus\n[00:02.00]verse\n[00:02.00]translation"),
        )
    }

    @Test
    fun leavesOutLabelsAndWordTimesAndAppliesTheOffset() {
        assertEquals(
            listOf(500L to "Hello there"),
            lines("\uFEFF[ti:Song]\n[ar:Someone]\n[offset:+500]\n[00:01.00]<00:01.00>Hello <00:01.40>there\nnot timed".drop(1)),
        )
    }

    @Test
    fun findsTheLineBeingSung() {
        val lyrics = parseLyrics("[00:01.00]one\n[00:02.00]\n[00:03.00]three")!!
        assertTrue(lyrics.synced)
        assertEquals(listOf(-1, 0, 0, 1, 2, 2), listOf(0L, 1_000, 1_999, 2_000, 3_000, 99_000).map(lyrics::lineAt))
    }

    @Test
    fun showsLyricsWithoutTimesAsTheyAre() {
        val lyrics = parseLyrics("\n[Chorus]\nOne\n\nTwo\n")!!
        assertFalse(lyrics.synced)
        assertEquals(listOf("[Chorus]", "One", "", "Two"), lyrics.lines.map { it.text })
        assertNull(parseLyrics(" \n[ar:Someone]\n[00:01.00]\n"))
    }

    @Test
    fun prefersTheFileNextToTheSongAndUnderstandsOldEncodings() {
        val song = temp.newFile("Song v1.2.flac")
        val beside = File(temp.root, "Song v1.2.lrc")
        fun first() = findLyrics(song) { listOf("inside") }?.lines?.first()?.text

        assertEquals("inside", first())
        beside.writeBytes("[00:01.00]Café".toByteArray(Charsets.ISO_8859_1))
        assertEquals("Café", first())
        beside.writeBytes("\uFEFF[00:01.00]Été".toByteArray(Charsets.UTF_8))
        assertEquals("Été", first())
        beside.writeBytes("\uFEFF[00:01.00]Größe".toByteArray(Charsets.UTF_16LE))
        assertEquals("Größe", first())
        beside.writeText("")
        assertEquals("inside", first())
    }

    @Test
    fun keepsHeadingsAndTreatsLinesThatAllStartAtZeroAsPlain() {
        assertEquals(
            listOf("[Chorus: Someone]", "One"),
            parseLyrics("[ar:Someone]\n[Chorus: Someone]\nOne")!!.lines.map { it.text },
        )
        val lyrics = parseLyrics("[ti:Song]\n[00:00.00]One\n[00:00.00]\n[00:00.00]Two\n[00:00.00]One")!!
        assertFalse(lyrics.synced)
        assertEquals(listOf("One", "", "Two", "One"), lyrics.lines.map { it.text })
    }

    @Test
    fun findsLyricsInEveryPlaceTheyCanBe() {
        val song = temp.newFile("Song.mp3")
        var inside = emptyList<String>()
        fun first() = findLyrics(song) { inside }?.lines?.first()?.text

        assertNull(first())
        File(temp.root, "Song.txt").writeText("from the text file")
        assertEquals("from the text file", first())
        inside = listOf("inside")
        assertEquals("inside", first())
        inside = listOf("inside", "[00:01.00]with times")
        assertEquals("with times", first())
        File(temp.root, "Song.lrc").writeText("from the lrc file")
        assertEquals("from the lrc file", first())
    }

    @Test
    fun readsTheSampleSizeOfFlacFiles() {
        fun flac(bits: Int) = temp.newFile("$bits.flac").apply {
            val numbers = (44_100 shl 12) or (1 shl 9) or ((bits - 1) shl 4)
            writeBytes("fLaC".toByteArray() + ByteArray(14) + ByteArray(4) { (numbers ushr (24 - 8 * it)).toByte() })
        }
        assertEquals(16, flacBits(flac(16)))
        assertEquals(24, flacBits(flac(24)))
        assertNull(flacBits(temp.newFile("short.flac")))
        assertNull(flacBits(temp.newFile("song.mp3")))
    }
}
