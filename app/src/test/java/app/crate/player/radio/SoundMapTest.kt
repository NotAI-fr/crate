package app.crate.player.radio

import app.crate.player.history.Known
import app.crate.player.library.Song
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SoundMapTest {
    private val random = Random(5)

    /** Three kinds of music with 40 songs each, by eight artists who all make every kind. */
    private val songs = List(120) { Song("/m/$it.mp3", 1, 1, "Song $it", artist = "Artist ${it % 8}", durationMs = 200_000) }
    private val sounds = songs.indices.map { sound(kind = it / 40) }
    private val known = songs.associate { it.path to Known(artist = it.artist, work = it.title) }

    private fun sound(kind: Int) = FloatArray(23) { column ->
        val middle = if (column == 0) 0.2f else Random(kind * 100 + column).nextFloat() - 0.5f
        middle + (random.nextFloat() - 0.5f) * 0.2f
    }

    private fun kindOf(song: Song) = songs.indexOfFirst { it.path == song.path } / 40

    private fun wave(from: Int, without: Set<String> = emptySet(), seed: Int = 1, map: SoundMap = SoundMap(songs, sounds, known)) =
        map.wave(listOf(songs[from]), songs[from], without, random = Random(seed))

    @Test
    fun staysWithTheKindOfMusicItStartedWith() {
        for (from in listOf(3, 47, 110)) {
            val wave = wave(from)
            assertEquals(10, wave.size)
            assertEquals(10, wave.distinct().size)
            assertTrue(songs[from] !in wave)
            assertTrue(wave.all { kindOf(it) == from / 40 })
        }
    }

    @Test
    fun noArtistTakesOver() {
        repeat(5) { seed ->
            val artists = wave(3, seed = seed).map { it.artist }
            assertTrue("$artists", artists.groupingBy { it }.eachCount().values.max() <= 3)
            assertTrue("$artists", artists.windowed(3).none { it.toSet().size == 1 })
        }
    }

    @Test
    fun leavesOutWhatWasHeardAndItsOtherVersions() {
        val first = wave(3)
        // Every song that isn't left out is a version of one that is.
        val works = known.toMutableMap()
        val spare = songs.filter { kindOf(it) == 0 && it !in first && it != songs[3] }
        spare.take(10).zip(first).forEach { (other, heard) -> works[other.path] = works.getValue(other.path).copy(work = heard.title) }
        val next = wave(3, without = first.mapTo(HashSet()) { it.path }, map = SoundMap(songs, sounds, works))
        assertTrue(next.none { it in first || it in spare.take(10) })
    }

    @Test
    fun isNotTheSameEveryTime() = assertTrue(wave(3, seed = 1).toSet() != wave(3, seed = 2).toSet())

    /** How often the songs that [taste] knows about come up in forty radios. */
    private fun comesUp(taste: Map<String, Known>): Int {
        val map = SoundMap(songs, sounds, known)
        return (0 until 40).sumOf { seed ->
            map.wave(listOf(songs[3]), songs[3], emptySet(), taste = taste, now = NOW, random = Random(seed)).count { it.path in taste }
        }
    }

    @Test
    fun whatWasHeardLatelyOrIsAlwaysSkippedComesUpLess() {
        // Of the kind that the radio is about.
        fun some(what: Known) = songs.subList(5, 20).associate { it.path to what }
        val usually = comesUp(some(Known()))
        val lately = comesUp(some(Known(plays = 1.0, lastAt = NOW)))
        val longAgo = comesUp(some(Known(plays = 1.0, lastAt = NOW - 30L * 24 * 60 * 60 * 1000)))
        val skippedOnce = comesUp(some(Known(plays = 2.0, skips = 1.0)))
        val alwaysSkipped = comesUp(some(Known(skips = 12.0)))
        val all = "$usually usually, $lately lately, $longAgo long ago, $skippedOnce skipped once, $alwaysSkipped always skipped"
        assertTrue(all, lately < usually * 0.8)
        assertTrue(all, longAgo > usually * 0.9)
        assertTrue(all, alwaysSkipped < usually * 0.8)
        assertTrue(all, skippedOnce > alwaysSkipped)
        // They aren't banned.
        assertTrue(all, lately > 0 && alwaysSkipped > 0)
    }

    @Test
    fun buildsUpAndComesBackDown() {
        // All alike, but from soft to loud.
        val steps = List(120) { FloatArray(23) { 0f }.apply { this[8] = it / 60f - 1 } }
        val from = 60
        val wave = wave(from, map = SoundMap(songs, steps, known)).map { song -> steps[songs.indexOf(song)][8] }
        assertTrue("$wave", wave.subList(3, 6).average() > wave.first())
        assertTrue("$wave", wave.subList(3, 6).average() > wave.last())
    }

    @Test
    fun worksWithNextToNothing() {
        fun mapOf(count: Int) = SoundMap(songs.take(count), sounds.take(count), known)
        assertEquals(emptyList<Song>(), wave(0, map = mapOf(0)))
        assertEquals(emptyList<Song>(), wave(0, map = mapOf(1)))
        assertEquals(listOf(songs[1]), wave(0, map = mapOf(2)))
        assertEquals(4, wave(0, map = mapOf(5)).size)
        // One artist for everything, and one sound.
        val one = songs.map { it.copy(artist = "One") }
        val same = List(120) { FloatArray(23) }
        assertEquals(10, SoundMap(one, same, emptyMap()).wave(listOf(one[0]), one[0], emptySet()).size)
    }

    private companion object {
        const val NOW = 1_800_000_000_000L
    }
}
