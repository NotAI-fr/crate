package app.crate.player.playback

import android.net.Uri
import android.util.AtomicFile
import android.util.Log
import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession.MediaItemsWithStartPosition
import app.crate.player.library.Song
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** One place in the queue. The same song can be in it twice, so each place has its own [id]. */
data class QueueEntry(val id: String, val song: Song)

enum class Repeat { Off, All, One }

data class QueueState(
    val entries: List<QueueEntry> = emptyList(),
    val index: Int = 0,
    val playing: Boolean = false,
    /** The upcoming songs were put in random order. */
    val shuffled: Boolean = false,
    val consume: Boolean = false,
    val repeat: Repeat = Repeat.Off,
) {
    val current: QueueEntry? get() = entries.getOrNull(index)
    val next: List<QueueEntry> get() = entries.drop(index + 1)

    /** Where the next and previous buttons lead. Null when there is nowhere to go. */
    val following: QueueEntry? get() = entries.getOrNull(index + 1) ?: entries.firstOrNull().takeIf { repeat == Repeat.All }
    val preceding: QueueEntry? get() = entries.getOrNull(index - 1) ?: entries.lastOrNull().takeIf { repeat == Repeat.All }
}

typealias Undo = () -> Unit

/**
 * The queue and its modes. The player's own list is the only copy of the queue: everything shown
 * on screen, in the notification and saved to disk is derived from it. Main thread only.
 */
@OptIn(UnstableApi::class)
class PlayQueue(
    val player: ExoPlayer,
    private val scope: CoroutineScope,
    file: File,
    private val artwork: (Song) -> Uri?,
    /** Called when music starts, so the background service can be started. */
    private val onStarted: () -> Unit = {},
) {
    private val _state = MutableStateFlow<QueueState?>(null)

    /** Null until the saved queue is back. Nothing here may be called before that. */
    val state: StateFlow<QueueState?> = _state.asStateFlow()

    private val _unplayable = MutableSharedFlow<Song>(extraBufferCapacity = 8)

    /** Songs that were skipped because they couldn't be played. */
    val unplayable: SharedFlow<Song> = _unplayable.asSharedFlow()

    private val savedQueue = AtomicFile(file)
    private val saving = Mutex()
    private val restored = CompletableDeferred<Unit>()
    private var pendingSave: Job? = null

    private var shuffled = false
    private var consume = false

    /** The last song ended and the queue went back to its start, waiting to be played again. */
    private var finished = false
    private var failuresInARow = 0

    val positionMs: Long get() = player.currentPosition

    init {
        player.addListener(Listener())
        scope.launch {
            // Closing the app gives no reliable warning, so the position is noted along the way.
            while (true) {
                delay(15_000)
                if (player.isPlaying) save()
            }
        }
    }

    // Playing

    fun play(songs: List<Song>, startAt: Int = 0): Undo = replace(songs, startAt, shuffle = false)

    fun shuffle(songs: List<Song>): Undo = replace(songs.shuffled(), 0, shuffle = true)

    private fun replace(songs: List<Song>, startAt: Int, shuffle: Boolean): Undo {
        if (songs.isEmpty()) return {}
        val undo = restorePoint()
        finished = false
        shuffled = shuffle
        player.setMediaItems(songs.map { it.toMediaItem() }, startAt, 0)
        resume()
        return undo
    }

    fun togglePlaying() = if (player.playWhenReady) player.pause() else resume()

    private fun resume() {
        failuresInARow = 0
        if (player.playbackState == Player.STATE_IDLE) player.prepare()
        player.play()
    }

    fun next() = player.seekToNextMediaItem()

    /** What a previous button does: back to the start of the song, or the one before when it just started. */
    fun previous() = player.seekToPrevious()

    /** Straight to the song before. Without one, the song starts again. */
    fun previousSong() = if (player.hasPreviousMediaItem()) player.seekToPreviousMediaItem() else player.seekTo(0)

    fun seekTo(positionMs: Long) = player.seekTo(positionMs)

    fun jumpTo(id: String) {
        val index = indexOf(id) ?: return
        player.seekTo(index, 0)
        resume()
    }

    // Changing the queue

    fun add(songs: List<Song>): Undo {
        val wasFinished = finished
        val firstNew = player.mediaItemCount
        val undo = insert(firstNew, songs)
        // After the queue has run out, the new songs are what should play next, not the old ones.
        if (wasFinished && firstNew > 0 && songs.isNotEmpty()) player.seekTo(firstNew, 0)
        return undo
    }

    fun playNext(songs: List<Song>): Undo =
        insert(if (player.mediaItemCount == 0) 0 else player.currentMediaItemIndex + 1, songs)

    private fun insert(at: Int, songs: List<Song>): Undo {
        val items = songs.map { it.toMediaItem() }
        player.addMediaItems(at, items)
        if (player.playbackState == Player.STATE_IDLE) player.prepare()
        val added = items.mapTo(HashSet(), MediaItem::mediaId)
        return {
            for (index in player.mediaItemCount - 1 downTo 0) {
                if (player.getMediaItemAt(index).mediaId in added) player.removeMediaItem(index)
            }
        }
    }

    fun remove(id: String): Undo {
        val index = indexOf(id) ?: return {}
        val item = player.getMediaItemAt(index)
        if (player.mediaItemCount == 1) return clear()
        player.removeMediaItem(index)
        return { player.addMediaItem(index.coerceAtMost(player.mediaItemCount), item) }
    }

    /** Moves a song to right below [aboveId], or to the top of the upcoming songs. */
    fun moveAfter(id: String, aboveId: String?) {
        val from = indexOf(id) ?: return
        val above = if (aboveId == null) player.currentMediaItemIndex else indexOf(aboveId) ?: return
        val to = if (from > above) above + 1 else above
        if (to != from) player.moveMediaItem(from, to)
    }

    fun clear(): Undo {
        val undo = restorePoint()
        empty()
        return undo
    }

    private fun empty() {
        finished = false
        shuffled = false
        player.pause()
        player.stop()
        player.clearMediaItems()
    }

    // Modes

    /** Puts the upcoming songs in a new random order. The song that is playing stays. */
    fun shuffleUpcoming() {
        val first = player.currentMediaItemIndex + 1
        val count = player.mediaItemCount
        if (first >= count) return
        shuffled = true
        player.replaceMediaItems(first, count, (first until count).map(player::getMediaItemAt).shuffled())
        publish()
    }

    fun toggleConsume() {
        consume = !consume
        // Repeating everything makes no sense for songs that leave the queue, so consume wins.
        if (consume && player.repeatMode == Player.REPEAT_MODE_ALL) player.repeatMode = Player.REPEAT_MODE_OFF
        publish()
    }

    fun cycleRepeat() {
        player.repeatMode = when (player.repeatMode) {
            Player.REPEAT_MODE_OFF -> if (consume) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    }

    private inner class Listener : Player.Listener {
        override fun onTimelineChanged(timeline: Timeline, reason: Int) {
            if (reason == Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) publish()
        }

        override fun onMediaItemTransition(item: MediaItem?, reason: Int) {
            if (consume && player.currentMediaItemIndex > 0) player.removeMediaItems(0, player.currentMediaItemIndex)
            publish()
        }

        override fun onRepeatModeChanged(repeatMode: Int) = publish()

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (playWhenReady) {
                finished = false
                onStarted()
            }
            publish()
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isPlaying) failuresInARow = 0
        }

        override fun onPlaybackStateChanged(state: Int) {
            if (state != Player.STATE_ENDED || player.mediaItemCount == 0) return
            if (consume) {
                empty()
            } else {
                player.pause()
                player.seekTo(0, 0)
                finished = true
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            val song = player.currentMediaItem?.song ?: return
            Log.w("Crate", "Could not play a song", error)
            _unplayable.tryEmit(song)
            failuresInARow++
            // One bad file is skipped. When everything fails, such as with the SD card taken out,
            // racing through the whole queue would lose the user's place.
            if (failuresInARow < MAX_FAILURES && player.hasNextMediaItem()) {
                player.seekToNextMediaItem()
                player.prepare()
            } else {
                player.pause()
            }
        }
    }

    private fun publish() {
        if (!restored.isCompleted) return
        _state.value = QueueState(
            entries = List(player.mediaItemCount) { index ->
                player.getMediaItemAt(index).let { QueueEntry(it.mediaId, it.song) }
            },
            index = player.currentMediaItemIndex,
            playing = player.playWhenReady,
            shuffled = shuffled,
            consume = consume,
            repeat = when (player.repeatMode) {
                Player.REPEAT_MODE_ALL -> Repeat.All
                Player.REPEAT_MODE_ONE -> Repeat.One
                else -> Repeat.Off
            },
        )
        saveSoon()
    }

    private fun restorePoint(): Undo {
        val items = List(player.mediaItemCount, player::getMediaItemAt)
        val index = player.currentMediaItemIndex
        val position = player.currentPosition
        val wasPlaying = player.playWhenReady
        val wasShuffled = shuffled
        val wasFinished = finished
        return {
            if (items.isEmpty()) {
                empty()
            } else {
                shuffled = wasShuffled
                player.setMediaItems(items, index, position)
                if (wasPlaying) resume() else player.pause()
                if (player.playbackState == Player.STATE_IDLE) player.prepare()
                finished = wasFinished
            }
        }
    }

    private fun indexOf(id: String): Int? =
        (0 until player.mediaItemCount).firstOrNull { player.getMediaItemAt(it).mediaId == id }

    private fun Song.toMediaItem(): MediaItem = MediaItem.Builder()
        .setMediaId(UUID.randomUUID().toString())
        .setUri(File(path).toUri())
        .setTag(this)
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(title)
                .setArtist(artist)
                .setAlbumTitle(album)
                .setAlbumArtist(albumArtist)
                .setDurationMs(durationMs.takeIf { it > 0 })
                .setArtworkUri(artwork(this))
                .build(),
        )
        .build()

    private val MediaItem.song: Song get() = localConfiguration!!.tag as Song

    // Remembering

    /** Brings back the queue from last time. Songs that are no longer in the library are left out. */
    suspend fun restore(library: Map<String, Song>) {
        val saved = withContext(Dispatchers.IO) {
            try {
                JSONObject(savedQueue.readFully().decodeToString())
            } catch (e: IOException) {
                null // Nothing saved yet.
            } catch (e: JSONException) {
                Log.w("Crate", "The saved queue is damaged", e)
                null
            }
        }
        if (saved != null) {
            val paths = saved.getJSONArray("songs").let { list -> List(list.length(), list::getString) }
            val savedIndex = saved.getInt("index")
            val songs = paths.mapNotNull(library::get)
            val index = paths.take(savedIndex).count { it in library }.coerceAtMost((songs.size - 1).coerceAtLeast(0))
            val sameSong = paths.getOrNull(savedIndex)?.let { it in library } == true

            shuffled = saved.getBoolean("shuffled")
            consume = saved.getBoolean("consume")
            finished = saved.optBoolean("finished")
            player.repeatMode = when (Repeat.valueOf(saved.getString("repeat"))) {
                Repeat.Off -> Player.REPEAT_MODE_OFF
                Repeat.All -> Player.REPEAT_MODE_ALL
                Repeat.One -> Player.REPEAT_MODE_ONE
            }
            if (songs.isNotEmpty()) {
                player.setMediaItems(songs.map { it.toMediaItem() }, index, if (sameSong) saved.getLong("position") else 0)
                player.prepare()
            }
        }
        restored.complete(Unit)
        publish()
    }

    /** The queue for a headset or car that asks to carry on while the app was closed. */
    suspend fun forResumption(): MediaItemsWithStartPosition {
        restored.await()
        val items = List(player.mediaItemCount, player::getMediaItemAt)
        return MediaItemsWithStartPosition(items, player.currentMediaItemIndex, player.currentPosition)
    }

    private fun saveSoon() {
        pendingSave?.cancel()
        pendingSave = scope.launch {
            delay(500)
            save()
        }
    }

    fun save() {
        if (!restored.isCompleted) return
        val state = _state.value ?: return
        val position = player.currentPosition.takeIf { it != C.TIME_UNSET } ?: 0
        val wasFinished = finished
        scope.launch(Dispatchers.IO) {
            saving.withLock {
                val json = JSONObject()
                    .put("songs", JSONArray(state.entries.map { it.song.path }))
                    .put("index", state.index)
                    .put("position", position)
                    .put("shuffled", state.shuffled)
                    .put("consume", state.consume)
                    .put("finished", wasFinished)
                    .put("repeat", state.repeat.name)
                try {
                    val out = savedQueue.startWrite()
                    try {
                        out.write(json.toString().encodeToByteArray())
                        savedQueue.finishWrite(out)
                    } catch (e: IOException) {
                        savedQueue.failWrite(out)
                        throw e
                    }
                } catch (e: IOException) {
                    Log.w("Crate", "Could not save the queue", e)
                }
            }
        }
    }

    private companion object {
        const val MAX_FAILURES = 5
    }
}
