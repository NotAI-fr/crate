package app.crate.player.radio

import app.crate.player.history.Known
import app.crate.player.library.Song
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FavouritesTest {
    private val now = 1_000L * DAY
    private val songs = List(100) { Song("/$it", 1, 1, "$it", artist = "Artist ${it % 7}") }

    private fun known(what: (Int) -> Known) = songs.indices.associate { "/$it" to what(it) }

    private fun pick(known: Map<String, Known>, tried: List<Song> = emptyList(), playing: Song? = null, seed: Int = 1, from: List<Song> = songs, apart: (Song, Song) -> Float = { _, _ -> 1f }) =
        pickFavourite(from, known, tried, playing, apart, now, Random(seed))

    @Test
    fun startsWithALovedSongThatWasNotHeardToday() {
        val known = known {
            when {
                it < 10 -> Known(plays = 9.0, lastAt = now - DAY / 2)
                it < 20 -> Known(plays = 9.0, lastAt = now - 3 * DAY)
                it < 30 -> Known(plays = 5.0, skips = 5.0, lastAt = now - 9 * DAY)
                it == 30 -> Known(liked = true)
                else -> Known(plays = 1.0, lastAt = now - 9 * DAY)
            }
        }
        val picked = (1..300).map { pick(known, seed = it)!!.title.toInt() }.toSet()
        assertEquals((10..19).toSet() + 30, picked)
    }

    @Test
    fun tappingAgainLeadsSomewhereElse() {
        val known = known { Known(plays = if (it < 40) 5.0 else 0.0, work = "work ${it / 2}") }
        val tried = mutableListOf<Song>()
        // Songs with an even number sound nothing like those with an odd one.
        repeat(8) { tried += pick(known, tried, seed = it) { a, b -> if (a.title.toInt() % 2 == b.title.toInt() % 2) 0.5f else 1.5f }!! }
        assertEquals(8, tried.map { it.title.toInt() / 2 }.distinct().size)
        tried.zipWithNext { a, b -> assertNotEquals(a.title.toInt() % 2, b.title.toInt() % 2) }
        repeat(50) { assertNotEquals(0, pick(known, playing = songs[1], seed = it)!!.title.toInt() / 2) }
    }

    @Test
    fun alwaysFindsSomethingInASmallOrUnknownLibrary() {
        assertTrue(pick(emptyMap()) != null)
        val heardToday = known { Known(plays = 5.0, lastAt = now - 1000) }
        assertTrue(pick(heardToday, tried = songs) != null)
        // The only one that is loved is on already.
        assertNotEquals("0", pick(known { Known(liked = it == 0) }, playing = songs[0])!!.title)
        assertEquals("1", pick(emptyMap(), tried = songs.take(2), playing = songs[0], from = songs.take(2))!!.title)
        assertNull(pick(emptyMap(), playing = songs[0], from = songs.take(1)))
    }

    @Test
    fun suggestsOneSongForEachReason() {
        val known = known {
            when (it) {
                0 -> Known(plays = 6.0, lately = 5.0, lastAt = now - DAY)
                1 -> Known(plays = 4.0, lately = 1.0, lastAt = now - DAY)
                2 -> Known(plays = 4.0, lastAt = now - 60 * DAY)
                3 -> Known(plays = 0.5, lastAt = now - 60 * DAY)
                4 -> Known(skips = 3.0, lastAt = now - 60 * DAY)
                else -> Known(plays = 1.5, lastAt = now - 9 * DAY)
            }
        }
        fun of(without: Set<String> = emptySet(), known: Map<String, Known>) = suggest(songs, known, without, now, Random(1)).associate { it.hint to it.song.title }
        val all = mapOf(Suggested.MoreLike to "1", Suggested.NotLately to "2", Suggested.OnRepeat to "0", Suggested.BarelyPlayed to "3")
        assertEquals(all, of(known = known))
        assertEquals(all - Suggested.NotLately, of(setOf("/2"), known))
        assertEquals(Suggested.entries, of(known = known).keys.toList())
        // A new library has nothing but songs that were never played.
        assertEquals(setOf(Suggested.BarelyPlayed), of(known = emptyMap()).keys)
        assertFalse(Known(plays = 1.0).isLoved)
    }

    private companion object {
        const val DAY = 24 * 60 * 60 * 1000L
    }
}
