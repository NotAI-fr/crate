package app.crate.player.playback

import android.os.SystemClock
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
import app.crate.player.history.Known
import app.crate.player.library.Song
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlin.math.abs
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
    /** Songs that Consume took out of the queue, oldest first. */
    val consumed: List<QueueEntry> = emptyList(),
    val playing: Boolean = false,
    /** The upcoming songs were put in random order. */
    val shuffled: Boolean = false,
    /** How they are shuffled, now or the next time. */
    val shuffleKind: ShuffleKind = ShuffleKind.Normal,
    val consume: Boolean = false,
    val repeat: Repeat = Repeat.Off,
    /** Stopped on purpose. The queue is kept, but the mini player and notification are gone. */
    val stopped: Boolean = false,
    val stopAfterThis: Boolean = false,
    /** When the sleep timer goes off, by [SystemClock.elapsedRealtime]. */
    val sleepAt: Long? = null,
    /** Places that the user didn't put there, but autoplay. */
    val autoplayed: Set<String> = emptySet(),
    /** The song that the queue is a radio of. */
    val radioFrom: Song? = null,
) {
    val current: QueueEntry? get() = entries.getOrNull(index)

    /** The song to mark in lists. Null after stopping, because nothing is on then. */
    val playingPath: String? get() = current?.song?.path.takeUnless { stopped }
    val next: List<QueueEntry> get() = entries.subList((index + 1).coerceAtMost(entries.size), entries.size)

    /** The song whose radio is on. Null once that is over and autoplay has taken over. */
    val radio: Song? get() = radioFrom.takeIf { current != null && !stopped && current?.id !in autoplayed }

    /** How many of the [next] songs the user chose, before autoplay takes over. */
    val chosenNext: Int get() = next.indexOfLast { it.id !in autoplayed } + 1

    /** Whether the music is about to end by itself, without anyone having asked for that. */
    val isEnding: Boolean
        get() = current != null && next.isEmpty() && playing && !stopped && !stopAfterThis && repeat == Repeat.Off

    /** What came before the current song, whether or not it is still in the queue. */
    val played: List<QueueEntry> get() = consumed + entries.subList(0, index.coerceAtMost(entries.size))

    /** Where the next and previous buttons lead. Null when there is nowhere to go. */
    val following: QueueEntry? get() = entries.getOrNull(index + 1) ?: entries.firstOrNull().takeIf { repeat == Repeat.All }
    val preceding: QueueEntry? get() = entries.getOrNull(index - 1) ?: entries.lastOrNull().takeIf { repeat == Repeat.All }
}

typealias Undo = () -> Unit

internal val MediaItem.songOrNull: Song? get() = localConfiguration?.tag as? Song

/**
 * The queue and its modes. The player's own list is the only copy of the queue: everything shown
 * on screen, in the notification and saved to disk is derived from it. Main thread only.
 */
@OptIn(UnstableApi::class)
class PlayQueue(
    val player: ExoPlayer,
    private val scope: CoroutineScope,
    file: File,
    /** Called when music starts, so the background service can be started. */
    private val onStarted: () -> Unit = {},
    /** Called when the user is done listening, so the service and its notification can go. */
    private val onStopped: () -> Unit = {},
    /** What the listening history says about each song, by its path. */
    private val known: () -> Map<String, Known> = { emptyMap() },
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

    /** While shuffled, the place of each song by its id in the normal order. Null when not shuffled. */
    private var normalPlaces: Map<String, Int>? = null
    private val shuffled get() = normalPlaces != null
    private var shuffleKind = ShuffleKind.Normal
    private var consume = false
    private var autoplayed: Set<String> = emptySet()
    private var radioFrom: Song? = null

    /** Kept only to be looked at and played again. The player no longer knows these. */
    private var consumed: List<QueueEntry> = emptyList()
    private var stopped = false
    private var stopAfterThis = false
    private var sleepAt: Long? = null
    private var sleepTimer: Job? = null

    /** The player's list as last read. Null when that has changed, because reading a long one takes a while. */
    private var entries: List<QueueEntry>? = null

    /** The last song ended and the queue went back to its start, waiting to be played again. */
    private var finished = false
    private var failuresInARow = 0

    /** Songs couldn't be played, so the music stopped without anyone asking for that. */
    private var gaveUp = false

    /** Pauses when the volume is turned all the way down. */
    var pauseAtZeroVolume = false

    /** Carries on when what it was playing on comes back, see [reconnected]. */
    var resumeOnReconnect = false
    private var pausedByDisconnect = false

    /** The songs as they are now, by path. */
    private var library = emptyMap<String, Song>()

    /** The place in the queue whose file was changed while it is playing. It finishes the way it was. */
    private var outdated: String? = null

    /** Whether the song that is playing is still the one in its file. */
    val isIntact: Boolean get() = outdated == null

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

    fun shuffle(songs: List<Song>): Undo = replace(songs, 0, shuffle = true)

    private fun replace(songs: List<Song>, startAt: Int, shuffle: Boolean): Undo {
        if (songs.isEmpty()) return {}
        val undo = restorePoint()
        finished = false
        consumed = emptyList()
        autoplayed = emptySet()
        radioFrom = null
        val items = songs.map { it.toMediaItem() }
        normalPlaces = if (shuffle) placesOf(items) else null
        player.setMediaItems(if (shuffle) mixed(items) else items, startAt, 0)
        resume()
        return undo
    }

    /** Plays [song] and then the others. When it is on already it isn't disturbed, and only what comes after it is replaced. */
    fun startRadio(song: Song, then: List<Song>): Undo {
        if (stopped || player.currentMediaItem?.song?.path != song.path) {
            return play(listOf(song) + then).also {
                radioFrom = song
                publish()
            }
        }
        val undo = restorePoint()
        radioFrom = song
        finished = false
        normalPlaces = null
        autoplayed = emptySet()
        player.replaceMediaItems(player.currentMediaItemIndex + 1, player.mediaItemCount, then.map { it.toMediaItem() })
        // On repeat it would never come to the others.
        if (player.repeatMode == Player.REPEAT_MODE_ONE) player.repeatMode = Player.REPEAT_MODE_OFF
        if (!player.playWhenReady) resume()
        publish()
        return undo
    }

    fun togglePlaying() = if (player.playWhenReady) player.pause() else resume()

    private fun resume() {
        failuresInARow = 0
        if (player.playbackState == Player.STATE_IDLE) player.prepare()
        player.play()
    }

    /** Ends playback fully but keeps the queue and the place in the song, to carry on later. */
    fun stop(): Undo {
        val wasPlaying = player.playWhenReady
        stopped = true
        gaveUp = false
        pausedByDisconnect = false
        player.pause()
        player.stop()
        setSleepTimer(null)
        onStopped()
        publish()
        return {
            if (wasPlaying) {
                resume()
            } else {
                stopped = false
                player.prepare()
                publish()
            }
        }
    }

    /** Bluetooth headphones, a speaker or a car came back. Only matters when losing them is what paused the music. */
    fun reconnected() {
        if (resumeOnReconnect && pausedByDisconnect && !stopped && player.mediaItemCount > 0) resume()
        pausedByDisconnect = false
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

    /** Plays a song from [QueueState.played]. One that has left the queue comes back for it, and the rest carries on after. */
    fun playAgain(id: String) {
        val entry = consumed.find { it.id == id } ?: return jumpTo(id)
        consumed = consumed - entry
        val item = entry.song.toMediaItem()
        placeNew(listOf(item), last = false)
        val at = if (player.mediaItemCount == 0) 0 else player.currentMediaItemIndex + 1
        player.addMediaItem(at, item)
        player.seekTo(at, 0)
        resume()
    }

    // Changing the queue

    fun add(songs: List<Song>): Undo {
        val wasFinished = finished
        // What the user chooses comes before what autoplay did.
        val firstNew = upcomingAutoplayed().firstOrNull() ?: player.mediaItemCount
        val undo = insert(firstNew, songs, last = true)
        // After the queue has run out, the new songs are what should play next, not the old ones.
        if (wasFinished && firstNew > 0 && songs.isNotEmpty()) player.seekTo(firstNew, 0)
        return undo
    }

    fun playNext(songs: List<Song>): Undo =
        insert(if (player.mediaItemCount == 0) 0 else player.currentMediaItemIndex + 1, songs, last = false)

    /** Plays one song straight away. The queue carries on after it. */
    fun playNow(song: Song): Undo {
        if (player.mediaItemCount == 0) return play(listOf(song))
        val undo = restorePoint()
        val at = player.currentMediaItemIndex + 1
        val item = song.toMediaItem()
        placeNew(listOf(item), last = false)
        player.addMediaItem(at, item)
        player.seekTo(at, 0)
        resume()
        return undo
    }

    /** Adds songs to carry on with after the song at [afterId], unless something else happened to the queue in the meantime. */
    fun carryOn(afterId: String, songs: List<Song>) {
        val now = _state.value ?: return
        if (!now.isEnding || now.current?.id != afterId || songs.isEmpty()) return
        val items = songs.map { it.toMediaItem() }
        autoplayed = items.mapTo(HashSet(), MediaItem::mediaId)
        placeNew(items, last = true)
        player.addMediaItems(items)
    }

    /** Takes out what autoplay added and that isn't playing yet. */
    fun dropAutoplayed() {
        for (index in upcomingAutoplayed().asReversed()) player.removeMediaItem(index)
    }

    private fun upcomingAutoplayed(): List<Int> =
        if (autoplayed.isEmpty()) emptyList()
        else (player.currentMediaItemIndex + 1 until player.mediaItemCount).filter { player.getMediaItemAt(it).mediaId in autoplayed }

    private fun insert(at: Int, songs: List<Song>, last: Boolean): Undo {
        val items = songs.map { it.toMediaItem() }
        placeNew(items, last)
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
        if (player.mediaItemCount == 1) return restorePoint().also { empty() }
        player.removeMediaItem(index)
        return { player.addMediaItem(index.coerceAtMost(player.mediaItemCount), item.latest()) }
    }

    /** Moves a song to right below [aboveId], or to the top of the upcoming songs. */
    fun moveAfter(id: String, aboveId: String?) {
        val from = indexOf(id) ?: return
        // Now it is where the user wants it.
        autoplayed = autoplayed - id
        val above = if (aboveId == null) player.currentMediaItemIndex else indexOf(aboveId) ?: return
        val to = if (from > above) above + 1 else above
        if (to != from) player.moveMediaItem(from, to)
    }

    fun clear(): Undo {
        val undo = restorePoint()
        consumed = emptyList()
        empty()
        publish()
        return undo
    }

    private fun empty() {
        finished = false
        gaveUp = false
        normalPlaces = null
        autoplayed = emptySet()
        radioFrom = null
        stopped = false
        player.pause()
        player.stop()
        player.clearMediaItems()
    }

    // Songs whose files were changed

    /**
     * Shows new titles, covers and so on, and makes sure that a song whose file was changed is read
     * again. The one that is playing goes over to the new file when it got longer or shorter. If it is
     * past the new end, or still as long, it isn't disturbed and uses the new file the next time.
     */
    fun follow(library: Map<String, Song>) {
        this.library = library
        for (index in 0 until player.mediaItemCount) refresh(index)
        val played = consumed.map { it.latest() }
        if (played != consumed) {
            consumed = played
            publish()
        }
    }

    private fun refresh(index: Int) {
        val item = player.getMediaItemAt(index)
        val old = item.song
        val new = library[old.path]?.takeIf { it != old } ?: return
        if (index != player.currentMediaItemIndex) return player.replaceMediaItem(index, new.toMediaItem(item.mediaId))
        val sameFile = new.size == old.size && new.modified == old.modified
        if (sameFile || !player.playWhenReady || player.playbackState == Player.STATE_IDLE) return useLatest(index, player.currentPosition, reload = !sameFile)
        val position = player.currentPosition
        val cut = new.durationMs > 0 && abs(new.durationMs - old.durationMs) >= 500
        // The file can be written over while the player reads it, so what is left of the old one may never be heard.
        if (cut && position < new.durationMs - 1000) return useLatest(index, position)
        outdated = item.mediaId
        // It still sounds the way it did.
        val shown = new.copy(size = old.size, modified = old.modified, durationMs = old.durationMs, bitrate = old.bitrate, sampleRate = old.sampleRate)
        if (shown != old) player.replaceMediaItem(index, shown.toMediaItem(item.mediaId, item.fileVersion))
    }

    /** Goes over to what is now in the file of the current song, at [positionMs] or before its new end. */
    private fun useLatest(index: Int, positionMs: Long, reload: Boolean = true) {
        outdated = null
        val item = player.getMediaItemAt(index)
        val song = library[item.song.path] ?: item.song
        // With another version the player would take it for another song, and go to the next.
        player.replaceMediaItem(index, song.toMediaItem(item.mediaId, item.fileVersion))
        if (!reload || player.playbackState == Player.STATE_IDLE && player.playerError == null) return
        player.stop()
        player.seekTo(if (song.durationMs > 0) positionMs.coerceIn(0, (song.durationMs - 1000).coerceAtLeast(0)) else positionMs)
        player.prepare()
    }

    private val MediaItem.fileVersion: String? get() = localConfiguration?.customCacheKey

    private fun QueueEntry.latest() = library[song.path]?.let { copy(song = it) } ?: this

    private fun MediaItem.latest() = library[song.path]?.takeIf { it != song }?.toMediaItem(mediaId) ?: this

    // Modes

    /** Pauses once the song that is playing ends. */
    fun toggleStopAfterThis() {
        stopAfterThis = !stopAfterThis
        player.pauseAtEndOfMediaItems = stopAfterThis
        publish()
    }

    /** Pauses after [minutes], or never when null. */
    fun setSleepTimer(minutes: Int?) {
        sleepTimer?.cancel()
        sleepAt = minutes?.let { SystemClock.elapsedRealtime() + it * 60_000L }
        sleepTimer = sleepAt?.let { end ->
            scope.launch {
                // Looks at the clock now and then, because waiting takes longer while the phone sleeps.
                while (true) {
                    val left = end - SystemClock.elapsedRealtime()
                    if (left <= 0) break
                    delay(left.coerceAtMost(10_000))
                }
                sleepAt = null
                player.pause()
                publish()
            }
        }
        publish()
    }

    /** Puts the upcoming songs in a random order, or back in their normal one. The song that is playing stays. */
    fun toggleShuffle() {
        val places = normalPlaces
        if (places == null) {
            shuffleUpcoming()
        } else {
            normalPlaces = null
            orderUpcoming { upcoming -> upcoming.sortedBy { places[it.mediaId] } }
        }
        publish()
    }

    /** Shuffles this way from now on, starting with the upcoming songs. */
    fun shuffleAs(kind: ShuffleKind) {
        if (shuffled && kind == shuffleKind) return
        shuffleKind = kind
        shuffleUpcoming()
        publish()
    }

    private fun shuffleUpcoming() {
        if (player.currentMediaItemIndex + 1 >= player.mediaItemCount) return
        if (!shuffled) normalPlaces = placesOf(List(player.mediaItemCount, player::getMediaItemAt))
        orderUpcoming(::mixed)
    }

    private fun orderUpcoming(order: (List<MediaItem>) -> List<MediaItem>) {
        val first = player.currentMediaItemIndex + 1
        val upcoming = (first until player.mediaItemCount).map(player::getMediaItemAt)
        if (upcoming.isNotEmpty()) player.replaceMediaItems(first, player.mediaItemCount, order(upcoming))
    }

    private fun mixed(items: List<MediaItem>): List<MediaItem> =
        Shuffle(known(), after = player.currentMediaItem?.song?.path).order(items, shuffleKind) { it.song.path }

    private fun placesOf(items: List<MediaItem>) = items.withIndex().associate { (place, item) -> item.mediaId to place }

    /** Gives songs that join a shuffled queue a normal place too: after all others, or before them to play next. */
    private fun placeNew(items: List<MediaItem>, last: Boolean) {
        val places = normalPlaces ?: return
        val first = if (last) (places.values.maxOrNull() ?: -1) + 1 else (places.values.minOrNull() ?: 0) - items.size
        normalPlaces = places + items.withIndex().associate { (index, item) -> item.mediaId to first + index }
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
        // Only what the user chose is worth repeating, and with that there is no end to carry on from.
        if (player.repeatMode != Player.REPEAT_MODE_OFF) dropAutoplayed()
    }

    private inner class Listener : Player.Listener {
        override fun onTimelineChanged(timeline: Timeline, reason: Int) {
            if (reason != Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) return
            entries = null
            publish()
        }

        override fun onMediaItemTransition(item: MediaItem?, reason: Int) {
            // It was about the song before.
            if (stopAfterThis) toggleStopAfterThis()
            outdated?.let { id ->
                if (item?.mediaId == id) {
                    useLatest(player.currentMediaItemIndex, 0)
                } else {
                    outdated = null
                    indexOf(id)?.let(::refresh)
                }
            }
            if (consume && player.currentMediaItemIndex > 0) {
                noteConsumed(player.currentMediaItemIndex)
                player.removeMediaItems(0, player.currentMediaItemIndex)
            }
            publish()
        }

        override fun onPositionDiscontinuity(old: Player.PositionInfo, new: Player.PositionInfo, reason: Int) {
            // This may open the file again, and the place where the player looks is no longer right.
            if (reason == Player.DISCONTINUITY_REASON_SEEK && outdated != null && new.mediaItem?.mediaId == outdated) {
                useLatest(new.mediaItemIndex, new.positionMs)
            }
            // Going to another song is asking for music again. Also comes from the notification, straight to the player.
            if (reason == Player.DISCONTINUITY_REASON_SEEK && gaveUp && old.mediaItem?.mediaId != new.mediaItem?.mediaId) resume()
        }

        override fun onRepeatModeChanged(repeatMode: Int) = publish()

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            pausedByDisconnect = !playWhenReady && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY
            if (playWhenReady) {
                gaveUp = false
                finished = false
                stopped = false
                // A timer that ran out while nothing was playing mustn't stop the music now.
                if (sleepAt?.let { it <= SystemClock.elapsedRealtime() } == true) setSleepTimer(null)
                onStarted()
            } else if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM) {
                stopAfterThis = false
                player.pauseAtEndOfMediaItems = false
                // Ready for the next time play is pressed.
                when {
                    finished -> Unit // The end of the queue was noticed first, and already dealt with.
                    player.repeatMode == Player.REPEAT_MODE_ONE -> player.seekTo(0)
                    player.hasNextMediaItem() -> player.seekToNextMediaItem()
                    else -> queueEnded()
                }
            }
            publish()
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isPlaying) failuresInARow = 0
        }

        /** Only hears about changes, so pressing play with the volume at zero still plays. */
        override fun onDeviceVolumeChanged(volume: Int, muted: Boolean) {
            if (pauseAtZeroVolume && (volume == 0 || muted)) player.pause()
        }

        override fun onPlaybackStateChanged(state: Int) {
            if (state == Player.STATE_ENDED && player.mediaItemCount > 0) queueEnded()
        }

        override fun onPlayerError(error: PlaybackException) {
            val song = player.currentMediaItem?.song ?: return
            // The file was changed under its hands, so it isn't a bad one.
            if (player.currentMediaItem?.mediaId == outdated) return useLatest(player.currentMediaItemIndex, player.currentPosition)
            Log.w("Crate", "Could not play a song", error)
            _unplayable.tryEmit(song)
            failuresInARow++
            // One bad file is skipped. When everything fails, such as with the SD card taken out,
            // racing through the whole queue would lose the user's place.
            when {
                failuresInARow >= MAX_FAILURES -> {
                    player.pause()
                    gaveUp = true
                }
                player.hasNextMediaItem() -> {
                    player.seekToNextMediaItem()
                    player.prepare()
                }
                else -> {
                    queueEnded()
                    // Else it stays in this error, and going to another song does nothing.
                    if (player.mediaItemCount > 0) player.prepare()
                }
            }
        }
    }

    private fun queueEnded() {
        if (consume) {
            noteConsumed(player.mediaItemCount)
            empty()
        } else {
            player.pause()
            player.seekTo(0, 0)
            finished = true
        }
    }

    /** Remembers the first [count] songs, which are about to leave the queue. */
    private fun noteConsumed(count: Int) {
        val leaving = List(count) { index -> player.getMediaItemAt(index).let { QueueEntry(it.mediaId, it.song).latest() } }
        consumed = (consumed + leaving).takeLast(MAX_CONSUMED)
    }

    private fun publish() {
        if (!restored.isCompleted) return
        _state.value = QueueState(
            entries = readEntries(),
            index = player.currentMediaItemIndex,
            consumed = consumed,
            playing = player.playWhenReady,
            shuffled = shuffled,
            shuffleKind = shuffleKind,
            consume = consume,
            repeat = when (player.repeatMode) {
                Player.REPEAT_MODE_ALL -> Repeat.All
                Player.REPEAT_MODE_ONE -> Repeat.One
                else -> Repeat.Off
            },
            stopped = stopped,
            stopAfterThis = stopAfterThis,
            sleepAt = sleepAt,
            autoplayed = autoplayed,
            radioFrom = radioFrom,
        )
        saveSoon()
    }

    private fun readEntries(): List<QueueEntry> =
        // Songs that Consume took out just now haven't been reported as a change yet.
        entries?.takeIf { it.size == player.mediaItemCount }
            ?: List(player.mediaItemCount) { index -> player.getMediaItemAt(index).let { QueueEntry(it.mediaId, it.song) } }
                .also { entries = it }

    private fun restorePoint(): Undo {
        val items = List(player.mediaItemCount, player::getMediaItemAt)
        val index = player.currentMediaItemIndex
        val position = player.currentPosition
        val wasPlaying = player.playWhenReady
        val hadPlaces = normalPlaces
        val hadAutoplayed = autoplayed
        val wasRadioFrom = radioFrom
        val wasFinished = finished
        val wasConsumed = consumed
        return {
            consumed = wasConsumed.map { it.latest() }
            if (items.isEmpty()) {
                empty()
                publish()
            } else {
                normalPlaces = hadPlaces
                autoplayed = hadAutoplayed
                radioFrom = wasRadioFrom
                player.setMediaItems(items.map { it.latest() }, index, position)
                if (wasPlaying) resume() else player.pause()
                if (player.playbackState == Player.STATE_IDLE) player.prepare()
                finished = wasFinished
            }
        }
    }

    private fun indexOf(id: String): Int? =
        (0 until player.mediaItemCount).firstOrNull { player.getMediaItemAt(it).mediaId == id }

    private fun Song.toMediaItem(
        id: String = UUID.randomUUID().toString(),
        /** The player reads a file again when this is different. */
        fileVersion: String? = "$size $modified",
    ): MediaItem = MediaItem.Builder()
        .setMediaId(id)
        .setUri(File(path).toUri())
        .setCustomCacheKey(fileVersion)
        .setTag(this)
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(title)
                .setArtist(artist)
                .setAlbumTitle(album)
                .setAlbumArtist(albumArtist)
                .setDurationMs(durationMs.takeIf { it > 0 })
                .setCover(cover)
                .build(),
        )
        .build()

    private val MediaItem.song: Song get() = songOrNull!!

    // Remembering

    /** Brings back the queue from last time. Songs that are no longer in the library are left out. */
    suspend fun restore(library: Map<String, Song>) {
        this.library = library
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
            val kept = paths.indices.filter { paths[it] in library }
            val songs = kept.map { library.getValue(paths[it]) }
            val items = songs.map { it.toMediaItem() }
            val index = paths.take(savedIndex).count { it in library }.coerceAtMost((songs.size - 1).coerceAtLeast(0))
            val sameSong = paths.getOrNull(savedIndex)?.let { it in library } == true

            if (saved.getBoolean("shuffled")) {
                // Queues saved before 0.9 don't know their normal order, so they keep the one they have.
                val places = saved.optJSONArray("normalPlaces")
                normalPlaces = items.indices.associate { items[it].mediaId to (places?.getInt(kept[it]) ?: it) }
            }
            saved.optJSONArray("autoplayed")?.let { list ->
                autoplayed = items.indices.filter { list.optBoolean(kept[it]) }.mapTo(HashSet()) { items[it].mediaId }
            }
            shuffleKind = ShuffleKind.entries.find { it.name == saved.optString("shuffleKind") } ?: ShuffleKind.Normal
            consume = saved.getBoolean("consume")
            consumed = saved.optJSONArray("consumed")?.let { list -> List(list.length(), list::getString) }.orEmpty()
                .mapNotNull(library::get).map { QueueEntry(UUID.randomUUID().toString(), it) }
            finished = saved.optBoolean("finished")
            stopped = saved.optBoolean("stopped")
            player.repeatMode = when (Repeat.valueOf(saved.getString("repeat"))) {
                Repeat.Off -> Player.REPEAT_MODE_OFF
                Repeat.All -> Player.REPEAT_MODE_ALL
                Repeat.One -> Player.REPEAT_MODE_ONE
            }
            if (songs.isNotEmpty()) {
                player.setMediaItems(items, index, if (sameSong) saved.getLong("position") else 0)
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
        val places = normalPlaces
        scope.launch(Dispatchers.IO) {
            saving.withLock {
                val json = JSONObject()
                    .put("songs", JSONArray(state.entries.map { it.song.path }))
                    .put("index", state.index)
                    .put("position", position)
                    .put("shuffled", places != null)
                    .put("normalPlaces", places?.let { JSONArray(state.entries.map { entry -> it[entry.id] ?: 0 }) })
                    .put("autoplayed", JSONArray(state.entries.map { it.id in state.autoplayed }))
                    .put("shuffleKind", state.shuffleKind.name)
                    .put("consume", state.consume)
                    .put("consumed", JSONArray(state.consumed.map { it.song.path }))
                    .put("finished", wasFinished)
                    .put("stopped", state.stopped)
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
        const val MAX_CONSUMED = 500
    }
}
