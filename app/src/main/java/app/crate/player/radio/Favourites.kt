package app.crate.player.radio

import app.crate.player.history.Known
import app.crate.player.library.Song
import kotlin.math.ln
import kotlin.math.sqrt
import kotlin.random.Random

/** Liked, or often heard to the end. */
val Known.isLoved: Boolean get() = liked || plays >= OFTEN && plays > skips * 2

/**
 * A song to start with for someone who only wants to hear music: one they love but haven't heard in the last
 * day, and that sounds different from the one before.
 *
 * @param songs those that a radio can start with.
 * @param tried the songs this led to earlier, the latest at the end.
 * @param apart how different two songs sound, where 1 is usual.
 */
internal fun pickFavourite(
    songs: Collection<Song>,
    known: Map<String, Known>,
    tried: List<Song>,
    playing: Song?,
    apart: (Song, Song) -> Float,
    now: Long = System.currentTimeMillis(),
    random: Random = Random.Default,
): Song? {
    fun of(song: Song) = known[song.path] ?: nothing
    val others = songs.filter { it.path != playing?.path }
    // Of a large collection only the best, but always enough of them to come up with something new.
    val often = others.filter { of(it).plays >= OFTEN }.size
    val loved = others.filter { of(it).isLoved }.sortedByDescending { of(it).affection }
        .let { all -> all.take(maxOf(AT_LEAST, often / 4)) + all.drop(maxOf(AT_LEAST, often / 4)).filter { of(it).liked } }
    // Without a history yet, any song will do.
    val choice = loved.ifEmpty { others.filter { of(it).plays > 0 } }.ifEmpty { others }

    val before = tried.takeLast(minOf(REMEMBERED, choice.size / 2))
    val works = (before + listOfNotNull(playing)).mapNotNullTo(HashSet()) { of(it).work }
    val new = choice.filter { song -> before.none { it.path == song.path } && of(song).work !in works }.ifEmpty { choice }
    val rested = new.filter { song -> of(song).lastAt.let { it == null || now - it >= DAY_MS } }.ifEmpty { new }

    // The more it is loved, the sooner it comes up on average. Not by much, or it would always be the same few.
    val drawn = rested.sortedByRandom(random) { sqrt(of(it).affection) }.take(DRAWN)
    val last = tried.lastOrNull() ?: return drawn.firstOrNull()
    return drawn.firstOrNull { apart(last, it) >= 1 } ?: drawn.maxByOrNull { apart(last, it) }
}

/** Other ways to start than with any song they love. */
enum class Suggested { MoreLike, NotLately, OnRepeat, BarelyPlayed }

/** A radio to start from [song], and why that one. */
data class Suggestion(val hint: Suggested, val song: Song)

/** One song for each [Suggested] that there is one for. */
internal fun suggest(
    songs: Collection<Song>,
    known: Map<String, Known>,
    without: Set<String>,
    now: Long = System.currentTimeMillis(),
    random: Random = Random.Default,
): List<Suggestion> {
    fun of(song: Song) = known[song.path] ?: nothing
    fun age(song: Song) = of(song).lastAt?.let { now - it }
    val left = songs.filterTo(LinkedHashSet()) { it.path !in without }
    val loved = left.filter { of(it).isLoved }
    // The one with the fewest to choose from comes first, so that the others don't take its songs.
    return listOf(Suggested.OnRepeat, Suggested.MoreLike, Suggested.NotLately, Suggested.BarelyPlayed).mapNotNull { hint ->
        val choice = when (hint) {
            Suggested.OnRepeat -> left.filter { of(it).lately >= ON_REPEAT }.sortedByDescending { of(it).lately }.take(10)
            Suggested.MoreLike -> loved.filter { it in left && !of(it).justSkipped && age(it).let { age -> age != null && age < 2 * DAY_MS } }
            Suggested.NotLately -> loved.filter { it in left && age(it).let { age -> age != null && age > A_WHILE_MS } }
            // A song that was just added counts too, but not one that was given a chance and skipped.
            Suggested.BarelyPlayed -> left.filter { of(it).plays < 1 && of(it).skips < 1 }
        }
        choice.sortedByRandom(random) { sqrt(of(it).affection) }.firstOrNull()?.let {
            left -= it
            Suggestion(hint, it)
        }
    }.sortedBy { it.hint }
}

private fun List<Song>.sortedByRandom(random: Random, weight: (Song) -> Double): List<Song> =
    map { it to -ln(1 - random.nextDouble()) / weight(it) }.sortedBy { it.second }.map { it.first }

private val nothing = Known()
private const val OFTEN = 2.0
private const val AT_LEAST = 20
private const val REMEMBERED = 20
private const val DRAWN = 8
private const val ON_REPEAT = 2.0
private const val DAY_MS = 24 * 60 * 60 * 1000L
private const val A_WHILE_MS = 21 * DAY_MS
