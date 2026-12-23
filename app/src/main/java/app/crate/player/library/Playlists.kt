package app.crate.player.library

import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** The liked songs or one of the user's own lists. */
class Playlist(val id: Long, val name: String, val songs: List<Song>) {
    val durationMs: Long = songs.sumOf { it.durationMs }
}

/** The liked songs, latest first, and the user's own playlists by name. */
class AllPlaylists(val liked: Playlist, val own: List<Playlist>) {
    fun find(id: Long): Playlist? = if (id == liked.id) liked else own.find { it.id == id }
}

/** A list as it is saved. [edited] says that its file, if it has one, has yet to follow. */
data class StoredPlaylist(val name: String, val entries: List<SavedEntry>, val edited: Boolean = false)

/**
 * Likes and playlists. A song that has gone keeps its place out of sight, so that it is back in the
 * lists when the file is, or when its folder is no longer ignored. When it turns up elsewhere it is
 * recognised by its tags. Main thread only.
 */
class Playlists(
    private val scope: CoroutineScope,
    private val dao: PlaylistDao,
    songs: Flow<Map<String, Song>?>,
    /** Whether the library is complete. During a scan, a song that moved can't be told from a copy. */
    complete: Flow<Boolean>,
    /** Folders to ignore. Songs in there haven't moved, so they aren't looked for elsewhere. */
    ignored: Flow<List<String>>,
) {
    private class Known(val lists: Map<Long, StoredPlaylist>, val library: Map<String, Song>, val complete: Boolean, val ignored: List<String>)

    private val stored = MutableStateFlow<Map<Long, StoredPlaylist>?>(null)

    /** By id, with the songs that are out of sight. Null until it is loaded. */
    val saved: StateFlow<Map<Long, StoredPlaylist>?> = stored.asStateFlow()

    private val saving = Mutex()

    private val _all = MutableStateFlow<AllPlaylists?>(null)

    /** Null until the lists and the library are loaded. */
    val all: StateFlow<AllPlaylists?> = _all.asStateFlow()

    /** Paths of the liked songs. */
    val liked: Flow<Set<String>> = stored
        .map { lists -> lists?.get(LIKED)?.entries.orEmpty() }.distinctUntilChanged()
        .map { entries -> entries.mapTo(HashSet()) { it.path } }

    init {
        scope.launch {
            stored.value = withContext(Dispatchers.IO) {
                val entries = dao.entries().groupBy { it.playlist }
                dao.playlists().associate { it.id to StoredPlaylist(it.name, entries[it.id].orEmpty(), it.edited) }
            }
        }
        scope.launch {
            combine(stored.filterNotNull(), songs.filterNotNull(), complete.distinctUntilChanged(), ignored, ::Known)
                .collectLatest { now ->
                    val lists = now.lists
                    val (found, shown) = withContext(Dispatchers.Default) {
                        val found = if (now.complete) lists.findAgain(now.library, now.ignored) else lists
                        found to found.toPlaylists(now.library)
                    }
                    _all.value = shown
                    // Something may have changed while this was busy. Then it runs again anyway.
                    if (stored.value === lists) change { found }
                }
        }
    }

    // Changing them. Each returns a way back.

    fun toggleLiked(song: Song): () -> Unit = change(LIKED) {
        // The first one is the latest.
        if (entries.any { it.path == song.path }) without(song.path) else copy(entries = listOf(song.toEntry(LIKED)) + entries)
    }

    /** Makes a playlist and returns its id. */
    fun create(name: String, songs: List<Song> = emptyList()): Long = insert(name, songs.map { it.toEntry(0) })

    /** Like [create], for songs that may not be there. */
    fun insert(name: String, entries: List<SavedEntry>, edited: Boolean = true): Long {
        // Never one that was used before, because a deleted playlist can still come back.
        val id = maxOf(System.currentTimeMillis(), stored.value.orEmpty().keys.maxOrNull()?.plus(1) ?: 0)
        change { this + (id to StoredPlaylist(name, entries.distinctBy { it.path }.map { it.copy(playlist = id) }, edited)) }
        return id
    }

    /** Puts [new] in place of [old], or takes it out when null. Does nothing when it was changed in the meantime. */
    fun update(id: Long, old: StoredPlaylist, new: StoredPlaylist?): Boolean {
        if (stored.value?.get(id) != old) return false
        change { if (new == null) this - id else this + (id to new.copy(entries = new.entries.map { it.copy(playlist = id) })) }
        return true
    }

    /** Adds what isn't there yet and leaves the rest alone. Returns how many playlists were added. */
    fun bringBack(likes: List<SavedEntry>, own: List<StoredPlaylist>): Int {
        change(LIKED) { copy(entries = (entries + likes.map { it.copy(playlist = LIKED) }).distinctBy { it.path }) }
        return own.count { list ->
            val there = (stored.value.orEmpty() - LIKED).values
            fun isThere(name: String) = there.any { it.name == name && it.paths() == list.paths() }
            val otherName = "${list.name} (backup)"
            val new = !isThere(list.name) && !isThere(otherName)
            if (new) insert(if (there.any { it.name == list.name }) otherName else list.name, list.entries)
            new
        }
    }

    private fun StoredPlaylist.paths() = entries.map { it.path }

    /** Leaves out what is in there already. */
    fun add(id: Long, songs: List<Song>): () -> Unit = change(id) { copy(entries = entries + newTo(this, songs).map { it.toEntry(id) }) }

    /** How many of [songs] aren't in the playlist yet. */
    fun countNew(id: Long, songs: List<Song>): Int = stored.value?.get(id)?.let { newTo(it, songs).size } ?: 0

    private fun newTo(list: StoredPlaylist, songs: List<Song>): List<Song> {
        val there = list.entries.mapTo(HashSet()) { it.path }
        return songs.filter { there.add(it.path) }
    }

    fun remove(id: Long, song: Song): () -> Unit = change(id) { without(song.path) }

    /** Moves a song to right below [above], or to the top when null. */
    fun moveAfter(id: Long, song: Song, above: Song?) {
        change(id) {
            val moved = entries.find { it.path == song.path } ?: return@change this
            val others = entries - moved
            val at = if (above == null) 0 else others.indexOfFirst { it.path == above.path } + 1
            copy(entries = others.take(at) + moved + others.drop(at))
        }
    }

    fun rename(id: Long, name: String): () -> Unit = change(id) { copy(name = name) }

    fun delete(id: Long): () -> Unit {
        val before = stored.value?.get(id) ?: return {}
        change { this - id }
        return { change { this + (id to before) } }
    }

    private fun StoredPlaylist.without(path: String) = copy(entries = entries.filter { it.path != path })

    private fun change(id: Long, change: StoredPlaylist.() -> StoredPlaylist): () -> Unit {
        val before = stored.value?.get(id) ?: StoredPlaylist(if (id == LIKED) LIKED_NAME else return {}, emptyList())
        val after = before.change()
        if (after == before) return {}
        change { this + (id to after.copy(edited = true)) }
        return { change { this + (id to before.copy(edited = true)) } }
    }

    private fun change(change: Map<Long, StoredPlaylist>.() -> Map<Long, StoredPlaylist>) {
        val before = stored.value ?: return
        val after = before.change()
        if (after == before) return
        stored.value = after
        scope.launch(Dispatchers.IO) {
            saving.withLock {
                // Only what is different, and always the latest, so the order of saving can't matter.
                val latest = stored.value.orEmpty()
                for (id in before.keys + after.keys) {
                    if (before[id] == after[id]) continue
                    val list = latest[id]
                    if (list == null) {
                        dao.delete(id)
                    } else {
                        dao.replace(SavedPlaylist(id, list.name, list.edited), list.entries.mapIndexed { place, entry -> entry.copy(place = place) })
                    }
                }
            }
        }
    }

    /** Points entries at where their songs are now, and keeps up with corrected tags. */
    private fun Map<Long, StoredPlaylist>.findAgain(library: Map<String, Song>, ignored: List<String>): Map<Long, StoredPlaylist> {
        // Most of the time nothing has moved.
        val byTitle by lazy(LazyThreadSafetyMode.NONE) { library.values.groupBy { it.title } }
        return mapValues { (id, list) ->
            val taken = list.entries.mapTo(HashSet()) { it.path }
            list.copy(
                entries = list.entries.map { entry ->
                    val song = library[entry.path] ?: if (isInsideAny(entry.path, ignored)) null else byTitle[entry.title].orEmpty().find {
                        it.artist == entry.artist && it.album == entry.album &&
                            abs(it.durationMs - entry.durationMs) < 2000 && taken.add(it.path)
                    }
                    song?.toEntry(id)?.copy(place = entry.place) ?: entry
                },
            )
        }
    }

    private fun Map<Long, StoredPlaylist>.toPlaylists(library: Map<String, Song>): AllPlaylists {
        fun of(id: Long, list: StoredPlaylist) = Playlist(id, list.name, list.entries.mapNotNull { library[it.path] })
        return AllPlaylists(
            liked = of(LIKED, this[LIKED] ?: StoredPlaylist(LIKED_NAME, emptyList())),
            own = (this - LIKED).map { (id, list) -> of(id, list) }.sortedWith(compareBy(naturalOrder, Playlist::name)),
        )
    }

    companion object {
        const val LIKED = 1L
        const val LIKED_NAME = "Liked songs"
    }
}

fun Song.toEntry(playlist: Long) = SavedEntry(playlist, 0, path, title, artist, album, durationMs)
