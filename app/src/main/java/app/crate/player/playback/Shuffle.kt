package app.crate.player.playback

import app.crate.player.history.Known
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow
import kotlin.random.Random

enum class ShuffleKind {
    /** Fully random. */
    Normal,

    /** Random, but what the user enjoys comes up sooner. */
    Smart,

    /** Songs that were never heard, and then those that were heard longest ago. */
    Fresh,
}

/**
 * Puts songs in a random order.
 *
 * @param known what the history says about songs, by path. A song without anything counts as never heard.
 * @param after path of the song they come after, which has just been heard.
 */
class Shuffle(
    private val known: Map<String, Known>,
    private val after: String? = null,
    private val now: Long = System.currentTimeMillis(),
    private val random: Random = Random.Default,
) {
    fun <T> order(items: List<T>, kind: ShuffleKind, pathOf: (T) -> String): List<T> {
        if (kind == ShuffleKind.Normal) return items.shuffled(random)
        val songs = items.shuffled(random).map { item ->
            val path = pathOf(item)
            val known = known[path] ?: nothing
            Entry(item, if (path == after) known.copy(lastAt = now) else known)
        }
        return (if (kind == ShuffleKind.Smart) smart(songs) else fresh(songs)).map { it.item }
    }

    private class Entry<T>(val item: T, val known: Known)

    private fun <T> smart(songs: List<Entry<T>>): List<Entry<T>> {
        // The higher the score, the sooner a song comes up on average. Every one has a chance.
        val drawn = songs.map { it to -ln(1 - random.nextDouble()) / score(it.known) }.sortedBy { it.second }.map { it.first }
        val (often, rarely) = drawn.partition { it.known.plays >= 1 }.let { (a, b) -> a.toMutableSet() to ArrayDeque(b) }
        // However strong the favourites are, one in five is something else for as long as there is any.
        val mixed = LinkedHashSet<Entry<T>>()
        var favourites = 0
        for (song in drawn) {
            if (song in mixed) continue
            if (song in often) {
                if (favourites == FAVOURITES_IN_A_ROW) {
                    while (rarely.isNotEmpty() && rarely.first() in mixed) rarely.removeFirst()
                    rarely.removeFirstOrNull()?.let(mixed::add)
                    favourites = 0
                }
                favourites++
            } else {
                favourites = 0
            }
            mixed += song
        }
        return apart(mixed.toList(), emptyList(), REACH)
    }

    private fun score(song: Known): Double {
        // Starts out as if it was enjoyed a few times, so that a single skip hardly matters.
        val enjoyed = (song.plays + BENEFIT) / (song.plays + song.skips + BENEFIT)
        // Strong enough to notice when every song was played now and then, as in a folder one listens to a lot.
        val favourite = (1 + ln(1 + song.plays)).pow(3)
        val liked = if (song.liked) 2.0 else 1.0
        val days = song.lastAt?.let { (now - it).coerceAtLeast(0) / DAY_MS }
        val rested = if (days == null) 1.0 else 1 - 0.98 * exp(-days)
        return enjoyed * favourite * liked * rested
    }

    private fun <T> fresh(songs: List<Entry<T>>): List<Entry<T>> {
        val (never, heard) = songs.partition { it.known.lastAt == null }
        // Each moves by a part of the list at most, so what was heard last can't come up soon.
        val play = heard.size / 5.0
        // Drawn once for each song beforehand: sorting fails when a song gets another place each time it is compared.
        val oldest = heard.sortedBy { it.known.lastAt }
            .mapIndexed { place, song -> song to place + random.nextDouble() * play }
            .sortedBy { it.second }.map { it.first }
        val first = apart(never, emptyList(), REACH)
        return first + apart(oldest, first, (heard.size / 5).coerceIn(2, REACH))
    }

    /**
     * Keeps songs by the same artist from following each other, and versions of the same song from
     * coming close together, by taking one of the next [reach] songs first where that helps.
     */
    private fun <T> apart(songs: List<Entry<T>>, before: List<Entry<T>>, reach: Int): List<Entry<T>> {
        val left = songs.toMutableList()
        val recent = ArrayDeque(before.takeLast(VERSIONS_APART).map { it.known })
        if (recent.isEmpty()) known[after]?.let(recent::add)
        return List(songs.size) {
            val next = left.subList(0, minOf(reach, left.size))
            fun newArtist(song: Known) = song.artist == null || song.artist != recent.lastOrNull()?.artist
            fun newWork(song: Known) = song.work == null || recent.none { it.work == song.work }
            val at = next.indexOfFirst { newArtist(it.known) && newWork(it.known) }.takeIf { it >= 0 }
                ?: next.indexOfFirst { newWork(it.known) }.takeIf { it >= 0 }
                ?: 0
            left.removeAt(at).also {
                recent += it.known
                if (recent.size > VERSIONS_APART) recent.removeFirst()
            }
        }
    }

    private companion object {
        val nothing = Known()
        const val BENEFIT = 4.0
        const val DAY_MS = 24 * 60 * 60 * 1000.0
        const val FAVOURITES_IN_A_ROW = 4
        const val REACH = 25

        /** How many songs are looked back at. */
        const val VERSIONS_APART = 15
    }
}
