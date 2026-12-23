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
 * the real one already goes on to the next. That way the queue never has to know. Main thread only.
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
    private val newTail: () -> ExoPlayer,
) {
    var loudness = Loudness.Off
        set(value) {
            if (field == value) return
            field = value
            volumes.clear()
            evenOut()
        }

    /** For how long two songs are heard together. 0 is off. */
    var crossfadeMs = 0L
        set(value) {
            if (field == value) return
            field = value
            stopBlending()
            if (value == 0L) {
                tail?.release()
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

    private var tail: ExoPlayer? = null

    /** The place in the queue whose end [tail] has ready, and where that starts. */
    private var readyFor: String? = null
    private var watching: Job? = null
    private var blending: Job? = null
    private var movingOn = false

    init {
        player.addListener(object : Player.Listener {
            override fun onMediaItemTransition(item: MediaItem?, reason: Int) = evenOut()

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
        player.volume = volume * fadedIn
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
        if (blending != null) tail?.playWhenReady = sounding.value
        watch()
    }

    private fun watch() {
        watching?.cancel()
        watching = null
        if (crossfadeMs == 0L || !sounding.value) return
        watching = scope.launch { while (true) delay(lookAhead()) }
    }

    /** Gets the end of the song ready, and starts blending when it is time. Returns when to look again. */
    private suspend fun lookAhead(): Long {
        if (blending != null || player.playbackState != Player.STATE_READY) return LOOK_MS
        val item = player.currentMediaItem ?: return LOOK_MS
        val length = blendLength() ?: return LOOK_MS
        val start = player.duration - length
        val left = start - player.currentPosition
        if (left > AHEAD_MS) return (left - AHEAD_MS).coerceAtMost(LOOK_MS)
        if (readyFor != "${item.mediaId} $start") {
            // After a jump to the very end there is no time for it.
            if (left < 0) return LOOK_MS
            val ending = tail ?: newTail().also { tail = it }
            readyFor = "${item.mediaId} $start"
            ending.volume = 0f
            ending.playWhenReady = false
            ending.setMediaItem(item, start)
            ending.prepare()
        }
        if (left > SOON_MS) return (left - SOON_MS).coerceAtMost(LOOK_MS)
        if (left > 0) return left
        // When it isn't ready, or this came too late, the next song just follows as usual.
        if (left > -LATE_MS && tail?.playbackState == Player.STATE_READY) blend(tail!!, start, length)
        return LOOK_MS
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

    private fun blend(ending: ExoPlayer, start: Long, length: Long) {
        val loud = volume
        blending = scope.launch {
            ending.volume = 0f
            ending.play()
            // The same sound goes from one player to the other, quickly but without a click.
            for (step in 1..HAND_OVER_STEPS) {
                delay(HAND_OVER_STEP_MS)
                val done = step / HAND_OVER_STEPS.toFloat()
                ending.volume = loud * done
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
                ending.volume = loud * cos(done * PI.toFloat() / 2)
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
        readyFor = null
        tail?.run {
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
        tail?.release()
        tail = null
    }

    private companion object {
        const val LOOK_MS = 1000L
        const val AHEAD_MS = 5000L
        const val SOON_MS = 60L
        const val LATE_MS = 500L
        const val SHORTEST_MS = 500L
        const val HAND_OVER_STEPS = 6
        const val HAND_OVER_STEP_MS = 20L
        const val STEP_MS = 30L
    }
}
