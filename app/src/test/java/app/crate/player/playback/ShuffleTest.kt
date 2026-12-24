package app.crate.player.playback

import app.crate.player.history.Known
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ShuffleTest {
    private val now = 1_800_000_000_000
    private val day = 24 * 60 * 60 * 1000L
    private val names = List(100) { "$it" }

    private fun order(kind: ShuffleKind, known: Map<String, Known>, seed: Int = 1, after: String? = null, songs: List<String> = names) =
        Shuffle(known, after, now, Random(seed)).order(songs, kind) { it }.also { assertEquals(songs.sorted(), it.sorted()) }

    /** How often [song] is among the first 20 of 1000 shuffles. */
    private fun comesUp(song: String, known: Map<String, Known>) =
        (1..1000).count { song in order(ShuffleKind.Smart, known, it).take(20) }

    @Test
    fun freshStartsWithSongsNeverHeardAndEndsWithTheLatest() {
        val known = names.drop(40).associateWith { Known(lastAt = now - it.toInt() * day) }
        val order = order(ShuffleKind.Fresh, known)
        assertEquals(names.take(40).toSet(), order.take(40).toSet())
        // 40 was heard last. The order is loose, but the newest never come before the oldest.
        val heard = order.drop(40).map { it.toInt() }
        assertTrue("$heard", heard.take(12).all { it > 70 })
        assertTrue("$heard", heard.takeLast(12).all { it < 70 })
        assertTrue(heard != heard.sortedDescending())
        assertTrue(order != order(ShuffleKind.Fresh, known, seed = 2))
    }

    @Test
    fun freshGetsThroughEverythingInPiecesBeforeAnythingRepeats() {
        val known = mutableMapOf<String, Known>()
        val heard = mutableListOf<String>()
        repeat(5) { evening ->
            order(ShuffleKind.Fresh, known, evening).take(20).forEach {
                heard += it
                known[it] = Known(lastAt = now + heard.size)
            }
        }
        assertEquals(100, heard.toSet().size)
    }

    @Test
    fun theSongThatWasJustPlayingDoesNotComeFirstAgain() {
        assertEquals("7", order(ShuffleKind.Fresh, emptyMap(), after = "7").last())
    }

    @Test
    fun smartPrefersFavouritesAndHardlyMindsOneSkip() {
        val plain = comesUp("0", emptyMap())
        assertTrue("$plain", plain in 150..250)
        val loved = comesUp("0", mapOf("0" to Known(plays = 10.0, liked = true)))
        assertTrue("$loved", loved > plain * 3)
        val skippedOnce = comesUp("0", mapOf("0" to Known(skips = 1.0)))
        assertTrue("$skippedOnce", skippedOnce > plain * 0.65)
        val skippedOften = comesUp("0", mapOf("0" to Known(skips = 20.0)))
        assertTrue("$skippedOften", skippedOften in 10..plain / 2)
        val justHeard = comesUp("0", mapOf("0" to Known(plays = 1.0, lastAt = now)))
        assertTrue("$justHeard", justHeard < plain / 2)
    }

    @Test
    fun smartAlwaysMixesInSongsThatAreRarelyPlayed() {
        val known = names.take(80).associateWith { Known(plays = 500.0, liked = true) }
        repeat(50) { seed ->
            val rare = order(ShuffleKind.Smart, known, seed).take(25).count { it.toInt() >= 80 }
            assertTrue("$rare", rare >= 3)
        }
    }

    @Test
    fun artistsDoNotFollowThemselvesAndVersionsStayApart() {
        val known = names.associateWith { name ->
            val number = name.toInt()
            Known(artist = "artist ${number % 5}", work = if (number < 5) "same" else name)
        }
        for (kind in listOf(ShuffleKind.Smart, ShuffleKind.Fresh)) repeat(50) { seed ->
            val order = order(kind, known, seed)
            // The very end can have too little left to choose from.
            order.dropLast(15).zipWithNext { a, b -> assertTrue(known[a]!!.artist != known[b]!!.artist) }
            val versions = order.dropLast(25).withIndex().filter { known[it.value]!!.work == "same" }.map { it.index }
            versions.zipWithNext { a, b -> assertTrue("$versions", b - a > 10) }
        }
    }

    @Test
    fun songsByOneArtistStillKeepVersionsApart() {
        val known = names.associateWith { Known(artist = "one", work = if (it.toInt() < 3) "same" else it) }
        repeat(50) { seed ->
            val places = order(ShuffleKind.Smart, known, seed).dropLast(20).withIndex().filter { it.value.toInt() < 3 }.map { it.index }
            places.zipWithNext { a, b -> assertTrue("$places", b - a > 10) }
        }
    }

    @Test
    fun largeFoldersThatWereHeardBeforeCanBeShuffledEveryTime() {
        val many = List(350) { "$it" }
        val known = many.associateWith { Known(artist = "one", work = it, plays = it.toInt() % 7.0, lastAt = now - it.toInt() * day) }
        for (kind in ShuffleKind.entries) repeat(500) { seed -> order(kind, known, seed, after = "3", songs = many) }
    }

    @Test
    fun smartIsNoticeableInAFolderWhereEverySongWasPlayed() {
        val many = List(360) { "$it" }
        val known = many.associateWith { Known(plays = 1.0 + it.toInt() % 12, lastAt = now - 10 * day) }
        val favourites = many.filter { known[it]!!.plays > 9 }.toSet()
        val share = (1..300).sumOf { seed ->
            order(ShuffleKind.Smart, known, seed, songs = many).take(20).count { it in favourites }
        } / (300 * 20.0)
        // A quarter of the songs. Fully random would give 0.25, and more than half would get boring.
        assertTrue("$share", share in 0.35..0.55)
    }
}
