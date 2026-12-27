package app.crate.player.playback

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import app.crate.player.library.Song
import app.crate.player.settings.Loudness
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * How loud everything sounds: songs evened out, and the end of one blended into the start of the next.
 *
 * A player can only be in one song at a time. To blend, a second one plays the end of the old song, while
 * the real one already goes on to the next. That way the queue never has to know. The second one first
 * plays along without being heard until both are at the same point, or a word would be heard twice.
 * Main thread only.
 */
@OptIn(UnstableApi::class)
class Sound(
    private val player: ExoPlayer,
    private val scope: CoroutineScope,
    /** Reads how far to turn a song down, from 0 to 1. */
    private val volumeOf: suspend (Song, Loudness) -> Float,
    /** Whether the end of the current song can be read from its file. */
    private val mayBlend: () -> Boolean = { true },
    /** Makes the second player. Only called once blending is wanted. */
    private val newTail: () -> Tail,
) {
    var loudness = Loudness.Off
        set(value) {
            if (field == value) return
            field = value
            volumes.clear()
            evenOut()
        }

    /** What the user turns everything down to, from 0 to 1. The phone's own volume stays as it is. */
    var own = 1f
        set(value) {
            if (field == value) return
            field = value
            apply()
        }

    /** For how long two songs are heard together. 0 is off. */
    var crossfadeMs = 0L
        set(value) {
            if (field == value) return
            field = value
            stopBlending()
            if (value == 0L) {
                tail?.player?.release()
                tail = null
            }
            watch()
        }

    /** By song, so that one with new tags is read again. */
    private val volumes = HashMap<Song, Float>()
    private var reading: Job? = null

    /** What evening out does to the song that is playing, and how far it has been blended in. */
    private var volume = 1f
    private var fadedIn = 1f

    private var tail: Tail? = null

    /** The place in the queue that [tail] plays along with, and whether it is at the same point yet. */
    private var alongWith: String? = null
    private var liningUp: Job? = null
    private var linedUp = false
    private var watching: Job? = null
    private var blending: Job? = null
    private var movingOn = false

    init {
        player.addListener(object : Player.Listener {
            override fun onMediaItemTransition(item: MediaItem?, reason: Int) {
                if (!movingOn) stopBlending()
                evenOut()
            }

            override fun onTimelineChanged(timeline: Timeline, reason: Int) {
                // The song that comes next may be another one now.
                if (reason == Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) evenOut()
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) = carryOnOrWait()

            override fun onPlaybackSuppressionReasonChanged(reason: Int) = carryOnOrWait()

            override fun onPositionDiscontinuity(old: Player.PositionInfo, new: Player.PositionInfo, reason: Int) {
                if (reason == Player.DISCONTINUITY_REASON_SEEK && !movingOn) stopBlending()
            }

            override fun onPlayerError(error: PlaybackException) = stopBlending()
        })
    }

    private fun apply() {
        player.volume = volume * fadedIn * own
    }

    /** Uses what is known about the current song at once, and reads the next one ahead. */
    private fun evenOut() {
        val song = player.currentMediaItem?.songOrNull
        if (loudness == Loudness.Off || song == null) {
            reading?.cancel()
            volume = 1f
            return apply()
        }
        volumes[song]?.let {
            volume = it
            apply()
        }
        val next = player.nextMediaItemIndex.takeIf { it != C.INDEX_UNSET }?.let { player.getMediaItemAt(it).songOrNull }
        if (song in volumes && (next == null || next in volumes)) return
        reading?.cancel()
        reading = scope.launch {
            for (one in listOfNotNull(song, next)) {
                if (one !in volumes) volumes[one] = volumeOf(one, loudness)
                if (one == song) {
                    volume = volumes.getValue(one)
                    apply()
                }
            }
            volumes.keys.retainAll(listOfNotNull(song, next).toSet())
        }
    }

    /** Whether music is meant to be heard now. */
    private val sounding = MutableStateFlow(false)

    private fun carryOnOrWait() {
        sounding.value = player.playWhenReady && player.playbackSuppressionReason == Player.PLAYBACK_SUPPRESSION_REASON_NONE
        if (blending != null) tail?.player?.playWhenReady = sounding.value else if (!sounding.value) stopBlending()
        watch()
    }

    private fun watch() {
        watching?.cancel()
        watching = null
        if (crossfadeMs == 0L || !sounding.value) return
        watching = scope.launch { while (true) delay(lookAhead()) }
    }

    /** Gets the second player to play along, and starts blending when it is time. Returns when to look again. */
    private fun lookAhead(): Long {
        if (blending != null || player.playbackState != Player.STATE_READY) return LOOK_MS
        val item = player.currentMediaItem ?: return LOOK_MS
        val length = blendLength()
        if (length == null) {
            if (alongWith != null) stopBlending()
            return LOOK_MS
        }
        val rest = player.duration - player.currentPosition
        val left = rest - length
        if (left > AHEAD_MS) return (left - AHEAD_MS).coerceAtMost(LOOK_MS)
        // After a jump to the very end there is no time for it. The next song just follows as usual.
        if (rest < SHORTEST_MS) return LOOK_MS
        if (alongWith != item.mediaId) playAlong(item)
        if (left > 0) return left.coerceAtMost(LOOK_MS)
        // Better a shorter blend than a word heard twice.
        if (!linedUp) return SOON_MS
        blend(tail!!.player, minOf(length, rest))
        return LOOK_MS
    }

    private fun playAlong(item: MediaItem) {
        stopBlending()
        val along = tail ?: newTail().also { tail = it }
        alongWith = item.mediaId
        liningUp = scope.launch {
            lineUp(object : Follower {
                override suspend fun lead() = along.lead()

                override fun pause() = along.player.pause()

                override fun play() = along.player.play()

                override fun startAhead(ms: Long) = along.player.run {
                    volume = 0f
                    stop()
                    setMediaItem(item, player.currentPosition + ms)
                    prepare()
                    play()
                }
            })
            linedUp = true
        }
    }

    /** How long the current song and the next can be heard together. Null when they shouldn't. */
    private fun blendLength(): Long? {
        val next = player.nextMediaItemIndex
        if (next == C.INDEX_UNSET || player.repeatMode == Player.REPEAT_MODE_ONE || player.pauseAtEndOfMediaItems || !mayBlend()) return null
        if (player.duration == C.TIME_UNSET) return null
        val nextLength = player.getMediaItemAt(next).songOrNull?.durationMs?.takeIf { it > 0 } ?: return null
        // Short songs keep most of themselves.
        return minOf(crossfadeMs, player.duration / 3, nextLength / 3).takeIf { it >= SHORTEST_MS }
    }

    private fun blend(ending: ExoPlayer, length: Long) {
        val loud = volume
        val start = ending.currentPosition
        blending = scope.launch {
            // The same sound goes from one player to the other, quickly but without a click.
            for (step in 1..HAND_OVER_STEPS) {
                delay(HAND_OVER_STEP_MS)
                val done = step / HAND_OVER_STEPS.toFloat()
                ending.volume = loud * own * done
                fadedIn = 1 - done
                apply()
            }
            movingOn = true
            try {
                player.seekToNextMediaItem()
            } finally {
                movingOn = false
            }
            while (ending.playbackState == Player.STATE_READY || ending.playbackState == Player.STATE_BUFFERING) {
                val done = ((ending.currentPosition - start) / length.toFloat()).coerceIn(0f, 1f)
                if (done >= 1) break
                // Two different songs add up to the same loudness this way.
                ending.volume = loud * own * cos(done * PI.toFloat() / 2)
                fadedIn = sin(done * PI.toFloat() / 2)
                apply()
                delay(STEP_MS)
                // Paused halfway, which can take hours.
                sounding.first { it }
            }
            blending = null
            stopBlending()
        }
    }

    /** At once, because the user went somewhere else or it is over. */
    private fun stopBlending() {
        blending?.cancel()
        blending = null
        liningUp?.cancel()
        liningUp = null
        linedUp = false
        alongWith = null
        tail?.player?.run {
            stop()
            clearMediaItems()
        }
        if (fadedIn != 1f) {
            fadedIn = 1f
            apply()
        }
    }

    fun release() {
        watching?.cancel()
        stopBlending()
        tail?.player?.release()
        tail = null
    }

    private companion object {
        const val LOOK_MS = 1000L
        const val AHEAD_MS = 12_000L
        const val SOON_MS = 60L
        const val SHORTEST_MS = 500L
        const val HAND_OVER_STEPS = 3
        const val HAND_OVER_STEP_MS = 20L
        const val STEP_MS = 30L
    }
}
