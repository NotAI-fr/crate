package app.crate.player.history

import app.crate.player.library.Song
import kotlin.math.ln
import kotlin.math.pow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn

/** What the history and the likes say about one song, for [app.crate.player.playback.Shuffle]. */
data class Known(
    /** To tell artists apart. Null when not known. */
    val artist: String? = null,
    /** The same for all versions of a song. Null when not known. */
    val work: String? = null,
    /** How often it was heard, where one long ago counts for less. */
    val plays: Double = 0.0,
    /** The same, but nearly only for the last week or two. */
    val lately: Double = 0.0,
    /** How often it was skipped early on, counted the same way. */
    val skips: Double = 0.0,
    /** When it last came up. Null when it never did, as far as Crate knows. */
    val lastAt: Long? = null,
    val liked: Boolean = false,
    /** Whether it was skipped early on when it last came up. */
    val justSkipped: Boolean = false,
) {
    /** How much the user seems to like it. Never 0, because every song deserves a chance. */
    val affection: Double
        get() {
            // Starts out as if it was enjoyed a few times, so that a single skip hardly matters.
            val enjoyed = (plays + BENEFIT) / (plays + skips + BENEFIT)
            // Strong enough to notice when every song was played now and then, as in a folder one listens to a lot.
            val favourite = (1 + ln(1 + plays)).pow(3)
            return enjoyed * favourite * if (liked) 2.0 else 1.0
        }
}

/** Keeps ready what is known about each song, by its path, so that shuffling never has to wait. */
fun tasteOf(
    scope: CoroutineScope,
    history: History,
    songs: Flow<Map<String, Song>?>,
    liked: Flow<Set<String>>,
): StateFlow<Map<String, Known>> =
    // Only the latest matters when they come in faster than this goes.
    combine(history.plays.conflate(), songs.filterNotNull(), liked) { plays, library, likes ->
        learn(plays, library, likes, System.currentTimeMillis())
    }
        .flowOn(Dispatchers.Default)
        .stateIn(scope, SharingStarted.Eagerly, emptyMap())

internal fun learn(plays: List<Play>, songs: Map<String, Song>, liked: Set<String>, now: Long): Map<String, Known> {
    val names = Names()
    val finder by lazy { SongFinder(songs.values) }
    val found = HashMap<Triple<String, String, String?>, Song?>()
    fun songOf(play: Play): Song? {
        songs[play.path]?.let { return it }
        // Played elsewhere, or the file has moved since.
        val artist = play.artist ?: return null
        return found.getOrPut(Triple(play.title, artist, play.album)) { finder.find(play.title, artist, play.album) }
    }

    class Sum(var plays: Double = 0.0, var lately: Double = 0.0, var skips: Double = 0.0, var lastAt: Long? = null, var justSkipped: Boolean = false)
    val sums = HashMap<String, Sum>()
    for (play in plays) {
        val sum = sums.getOrPut((songOf(play) ?: continue).path, ::Sum)
        val age = (now - play.startedAt).coerceAtLeast(0)
        val weight = 0.5.pow(age / HALF_LIFE_MS)
        val heard = play.howMuch()
        if (heard >= HALF) {
            sum.plays += weight
            sum.lately += 0.5.pow(age / LATELY_MS)
        }
        // Later on in the song it says little.
        val skipped = play.ended == Ended.Skipped && heard < EARLY
        if (skipped) sum.skips += weight
        // A song that was only touched for a moment hasn't had its turn, but one that was skipped has.
        val cameUp = play.ended != Ended.Other || heard >= HALF || (play.heardMs ?: 0) >= HAD_ITS_TURN_MS
        if (cameUp && play.startedAt >= (sum.lastAt ?: 0)) {
            sum.lastAt = play.startedAt
            sum.justSkipped = skipped
        }
    }
    return songs.mapValues { (path, song) ->
        val sum = sums[path]
        val artist = (song.artist ?: song.albumArtist)?.let { names.artists(it).last() }
        Known(
            artist, workOf(song.title, artist, names), sum?.plays ?: 0.0, sum?.lately ?: 0.0, sum?.skips ?: 0.0, sum?.lastAt,
            path in liked, sum?.justSkipped == true,
        )
    }
}

/** From 0 to 1. Last.fm only knows of songs that were heard for at least half. */
private fun Play.howMuch(): Double = when {
    ended == Ended.Finished || heardMs == null -> 1.0
    durationMs > 0 -> (heardMs.toDouble() / durationMs).coerceAtMost(1.0)
    else -> if (heardMs >= 60_000) HALF else 0.0
}

private const val VERSION = "(v\\.?\\s?\\d+|ver(sion)?|remix|mix|edit|live|demo|acoustic|instrumental|og|original|alt(ernate)?|extended|slowed|sped up|remaster(ed)?|leak|snippet)"

/** "[v2]", "(Demo)" and anything else in brackets, "- Live at Home", and "v2" at the end. */
private val version = Regex("\\s*[(\\[][^)\\]]*[)\\]]|\\s+[-–]\\s+([^-–]*\\s)?$VERSION\\b.*$|\\s+v\\.?\\d+$", RegexOption.IGNORE_CASE)

/** What a song and its other versions have in common. */
internal fun workOf(title: String, artist: String?, names: Names = Names()): String =
    names.title(title.replace(version, "").ifBlank { title }) + "\n" + artist.orEmpty()

private const val BENEFIT = 4.0
private const val HALF_LIFE_MS = 120.0 * 24 * 60 * 60 * 1000
private const val LATELY_MS = 7.0 * 24 * 60 * 60 * 1000
private const val HALF = 0.5
private const val EARLY = 0.3
private const val HAD_ITS_TURN_MS = 30_000L
