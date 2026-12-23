package app.crate.player.playback

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** The second player, which takes over the end of a song from the first one. */
class Tail(
    val player: ExoPlayer,
    /** How many ms it is ahead of the first one, going by what is heard. Null when that isn't known yet. */
    val lead: suspend () -> Long?,
)

/** Compares what two players are playing of the same song. */
@OptIn(UnstableApi::class)
class Comparison(private val main: ExoPlayer, private val mainEar: Ear, private val tail: ExoPlayer, private val tailEar: Ear) {
    private var offset: Long? = null
    private var offsetOf = -1

    suspend fun lead(): Long? {
        val stretch = tailEar.stretch
        if (stretch != offsetOf) offset = null
        val apart = offset ?: find()?.also {
            offset = it
            offsetOf = stretch
        } ?: return null
        val tailHears = tailEar.hearing() ?: return null
        val mainHears = mainEar.hearing() ?: return null
        return (tailHears + apart - mainHears) / 1000
    }

    private suspend fun find(): Long? {
        val tailHears = tailEar.hearing() ?: return null
        val mainHears = mainEar.hearing() ?: return null
        val expected = (mainHears - main.currentPosition * 1000) - (tailHears - tail.currentPosition * 1000)
        return withContext(Dispatchers.Default) { offsetBetween(mainEar.recording(), tailEar.recording(), expected) }
    }
}

/** What [lineUp] can do with the second player. */
interface Follower {
    /** How many ms it is ahead of the first. Null when that isn't known yet. */
    suspend fun lead(): Long?

    fun pause()

    fun play()

    /** Starts it again, about this many ms ahead of the first. */
    fun startAhead(ms: Long)
}

/**
 * Gets the second player to the same point as the first, and returns once it is. It starts ahead and then
 * waits for the first one: waiting can be done to the millisecond, starting at the right time can't.
 */
suspend fun lineUp(follower: Follower) {
    var ahead = START_AHEAD_MS
    follower.startAhead(ahead)
    // How much longer than asked a wait turns out, which depends on the phone and the headphones.
    var extra = 0L
    var waited = false
    while (true) {
        // What is heard is only known well after playing for a moment.
        delay(SETTLE_MS)
        var lead = follower.lead()
        while (lead == null) {
            delay(LISTEN_MS)
            lead = follower.lead()
        }
        if (waited) extra -= lead
        if (abs(lead) <= CLOSE_MS) return
        val wait = lead - extra
        waited = wait > 0 && lead > 0
        if (waited) {
            follower.pause()
            delay(wait)
            follower.play()
        } else {
            ahead += abs(lead)
            follower.startAhead(ahead)
        }
    }
}

private const val START_AHEAD_MS = 1000L
private const val SETTLE_MS = 800L
private const val LISTEN_MS = 300L

/** Closer together than this, the same sound twice is heard as one. */
private const val CLOSE_MS = 15L
