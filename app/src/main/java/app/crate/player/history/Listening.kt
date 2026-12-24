package app.crate.player.history

import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import app.crate.player.library.Song
import app.crate.player.playback.songOrNull

/** Notes in the history what the player plays, for how long, and how it ended. Main thread only. */
class Listening(private val player: Player, private val history: History) {
    private inner class Current(val id: String, val song: Song) {
        private val note = history.Note()
        private val startedAt = System.currentTimeMillis()
        private var heardMs = 0L
        private var hearingSince: Long? = null

        fun hear() {
            if (hearingSince == null) hearingSince = SystemClock.elapsedRealtime()
        }

        fun save(ended: Ended) {
            hearingSince?.let { heardMs += SystemClock.elapsedRealtime() - it }
            hearingSince = null
            // Passing by on the way to another song isn't listening.
            if (heardMs < SHORTEST_MS) return
            note.save(Play(0, startedAt, song.title, song.artist, song.album, song.path, song.durationMs, heardMs, ended))
        }
    }

    private var current: Current? = null

    /** Where the player was before it last jumped or went on, and whether that led to a later song. */
    private var leftAtMs = 0L
    private var wentOn = false

    var on = false
        set(value) {
            if (field == value) return
            field = value
            if (value) hear(player.currentMediaItem) else end(Ended.Other)
        }

    init {
        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                // Paused may be the last that is heard of it, so it is saved as it is now.
                if (isPlaying) hear(player.currentMediaItem) else current?.save(Ended.Other)
            }

            override fun onPositionDiscontinuity(old: Player.PositionInfo, new: Player.PositionInfo, reason: Int) {
                leftAtMs = old.positionMs
                wentOn = new.mediaItemIndex > old.mediaItemIndex
            }

            override fun onMediaItemTransition(item: MediaItem?, reason: Int) {
                when (reason) {
                    Player.MEDIA_ITEM_TRANSITION_REASON_AUTO, Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT -> end(Ended.Finished)
                    Player.MEDIA_ITEM_TRANSITION_REASON_SEEK -> end(howItWasLeft())
                    // The song can have new tags, or the songs around it may have changed.
                    else -> if (item?.mediaId == current?.id) return else end(Ended.Other)
                }
                hear(item)
            }

            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_ENDED) end(Ended.Finished)
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM) end(Ended.Finished)
            }

            // Going on to the next song is then not the user's choice.
            override fun onPlayerError(error: PlaybackException) = end(Ended.Other)
        })
    }

    private fun hear(item: MediaItem?) {
        if (!on || !player.isPlaying) return
        val song = item?.songOrNull ?: return
        val now = current ?: Current(item.mediaId, song).also { current = it }
        now.hear()
    }

    private fun end(how: Ended) {
        current?.save(how)
        current = null
    }

    /** Crossfade goes on to the next song before the end of this one, just like someone who has heard enough of it. */
    private fun howItWasLeft(): Ended {
        val length = current?.song?.durationMs?.takeIf { it > 0 } ?: player.duration.takeIf { it != C.TIME_UNSET } ?: 0
        return when {
            length > 0 && length - leftAtMs <= minOf(LAST_PART_MS, length / 3) -> Ended.Finished
            wentOn -> Ended.Skipped
            else -> Ended.Other
        }
    }

    private companion object {
        const val SHORTEST_MS = 1000L

        /** A little more than the longest crossfade. */
        const val LAST_PART_MS = 12_000L
    }
}
