package app.crate.player.library

import android.content.SharedPreferences
import androidx.core.content.edit
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray

sealed interface ScanState {
    data object Idle : ScanState
    data object Looking : ScanState
    data class Reading(val done: Int, val total: Int) : ScanState
}

/**
 * The songs in the folders the user chose, without those in folders to ignore. Shows what was saved last time at once, then looks for
 * changes in the background and only opens files that are new or changed.
 */
class Library(
    private val scope: CoroutineScope,
    private val dao: SongDao,
    private val covers: Covers,
    private val settings: SharedPreferences,
    private val reader: TagReader = TagLibReader,
    private val arrivalOf: (File) -> Long = ::arrivalOf,
    newWatcher: (FolderWatcher.Listener) -> FolderWatcher = ::InotifyWatcher,
    /** Without access every folder looks empty, which must not wipe the library. */
    private val hasAccess: () -> Boolean,
) {
    private val _roots = MutableStateFlow(savedFolders(ROOTS))
    val roots: StateFlow<List<String>> = _roots.asStateFlow()

    private val _ignored = MutableStateFlow(savedFolders(IGNORED))

    /** Folders to skip. Kept when the music folder around them is taken out, in case that comes back. */
    val ignored: StateFlow<List<String>> = _ignored.asStateFlow()

    private val _known = MutableStateFlow<Map<String, Song>?>(null)

    /**
     * [songs] and what was read before its folder was ignored. Those are kept, so that a queue can still
     * have them and they are back at once when the folder is.
     */
    val known: StateFlow<Map<String, Song>?> = _known.asStateFlow()

    private val _songs = MutableStateFlow<Map<String, Song>?>(null)

    /** Songs by path, or null until the saved library is loaded. */
    val songs: StateFlow<Map<String, Song>?> = _songs.asStateFlow()

    private val _scan = MutableStateFlow<ScanState>(ScanState.Idle)
    val scan: StateFlow<ScanState> = _scan.asStateFlow()

    private var job: Job? = null

    /** Only one at a time looks at files and changes the songs. */
    private val turn = Mutex()

    private val changes = Channel<String>(Channel.UNLIMITED)
    private val watcher = newWatcher(::onChange)

    /** Whether changes are noticed as they happen, see [follow]. */
    @Volatile
    var isFollowing = false
        private set

    @Volatile
    private var playlistFolder: String? = null

    private val _playlistFileChanges = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /** Something else changed the playlist files. */
    val playlistFileChanges: SharedFlow<Unit> = _playlistFileChanges.asSharedFlow()

    /**
     * The pictures of artists in the music folders, each with something that is different once the file is.
     * Complete whenever [edits] changes.
     */
    @Volatile
    var artistPictures: Map<String, String> = emptyMap()
        private set

    private val _edits = MutableStateFlow(0)

    /** Another number whenever songs, or files next to them such as lyrics, may have changed. */
    val edits: StateFlow<Int> = _edits.asStateFlow()

    init {
        scope.launch { setKnown(withContext(Dispatchers.IO) { dao.all() }.associateBy(Song::path)) }
        scope.launch(Dispatchers.Default) { followChanges() }
    }

    private fun setKnown(songs: Map<String, Song>) {
        _known.value = songs
        showSongs()
    }

    @Synchronized
    private fun showSongs() {
        val ignored = _ignored.value
        _songs.value = _known.value?.let { known ->
            if (ignored.isEmpty()) known else known.filterKeys { !isInsideAny(it, ignored) }
        }
    }

    fun addRoot(folder: String) {
        // Choosing a folder says more than having ignored it, or one around it, before.
        setIgnored(_ignored.value.filterNot { isInside(folder, it) })
        setRoots(addFolder(_roots.value, folder))
    }

    fun removeRoot(folder: String) = setRoots(_roots.value - folder)

    fun ignore(folder: String) = setIgnored(addFolder(_ignored.value, folder))

    fun stopIgnoring(folder: String) = setIgnored(_ignored.value - folder)

    private fun setIgnored(folders: List<String>) {
        if (folders == _ignored.value) return
        settings.edit { putString(IGNORED, JSONArray(folders).toString()) }
        _ignored.value = folders
        showSongs()
        rescan()
    }

    private fun setRoots(roots: List<String>) {
        if (roots == _roots.value) return
        settings.edit { putString(ROOTS, JSONArray(roots).toString()) }
        _roots.value = roots
        rescan()
    }

    private fun savedFolders(key: String): List<String> {
        val saved = JSONArray(settings.getString(key, "[]"))
        return List(saved.length(), saved::getString)
    }

    /**
     * Keeps the library up to date with every change in the music folders as it happens, until this is
     * called with false. Starts with a look for what changed before.
     */
    fun follow(changes: Boolean) {
        if (isFollowing == changes) return
        isFollowing = changes
        if (changes) {
            watchPlaylists()
            rescan()
        } else {
            watcher.stop()
        }
    }

    /** Also watches this folder, for [playlistFileChanges]. */
    fun watchPlaylistsIn(folder: String?) {
        val before = playlistFolder
        playlistFolder = folder
        // Below a music folder, that one's songs still need it.
        if (before != null && before != folder && !isInsideAny(before, _roots.value)) watcher.stop { it == before }
        watchPlaylists()
    }

    private fun watchPlaylists() {
        playlistFolder?.takeIf { isFollowing && hasAccess() }?.let { watcher.watch(File(it)) }
    }

    fun rescan() {
        if (!hasAccess()) return
        val previous = job
        // At once, so that nobody takes the songs for complete when folders were just changed.
        _scan.value = ScanState.Looking
        job = scope.launch {
            previous?.cancelAndJoin()
            try {
                turn.withLock { scan(_roots.value, _ignored.value) }
            } finally {
                _scan.value = ScanState.Idle
            }
            _edits.update { it + 1 }
        }
    }

    private class Changed(val file: File, val size: Long, val modified: Long)

    private fun look(file: File) = Changed(file, file.length(), file.lastModified())

    private fun List<File>.withMarks() = associate { it.path to "${it.length()} ${it.lastModified()}" }

    private fun Changed.differsFrom(old: Song?) = old == null || old.size != size || old.modified != modified

    private suspend fun scan(roots: List<String>, ignored: List<String>) {
        val known = this.known.filterNotNull().first()
        _scan.value = ScanState.Looking

        val gone = mutableListOf<String>()
        val undated = mutableListOf<Song>()
        val changed = withContext(Dispatchers.IO) {
            val folders = HashSet<String>()
            val found = findSongs(roots.map(::File), ignored.toSet()) {
                // Before it is listed, so that nothing can slip in between.
                ensureActive()
                folders += it.path
                if (isFollowing) watcher.watch(it)
            }
            artistPictures = found.artistPictures.withMarks()
            watcher.stop { !isFollowing || (it !in folders && it != playlistFolder) }
            val present = found.songs.mapTo(HashSet(), File::getPath)
            known.keys.filterTo(gone) { path ->
                !isInsideAny(path, roots) ||
                    (path !in present && !isInsideAny(path, ignored) && found.unreadable.none { isInside(path, it.path) })
            }
            // From before Crate kept this.
            known.values.filter { it.added == 0L && it.path in present }
                .mapTo(undated) { it.copy(added = arrivalOf(File(it.path))) }
            found.songs.map(::look).filter { it.differsFrom(known[it.file.path]) }
        }
        if (undated.isNotEmpty()) {
            withContext(Dispatchers.IO) { dao.save(undated) }
            setKnown(_known.value.orEmpty() + undated.associateBy(Song::path))
        }
        // A few songs are there before anyone could read how far it is.
        update(changed, gone) { done -> if (changed.size > FEW) _scan.value = ScanState.Reading(done, changed.size) }
    }

    /** Reads [changed] and forgets [gone]. */
    private suspend fun update(changed: List<Changed>, gone: List<String>, onProgress: (done: Int) -> Unit = {}) {
        if (changed.isEmpty() && gone.isEmpty()) return
        val before = _known.value.orEmpty()
        val done = AtomicInteger()
        // In batches, so songs appear along the way and closing the app loses little.
        val batches = changed.chunked(BATCH).ifEmpty { listOf(emptyList()) }
        for ((index, batch) in batches.withIndex()) {
            onProgress(done.get())
            val read = coroutineScope {
                batch.chunked((BATCH + READERS - 1) / READERS).map { part ->
                    async(Dispatchers.IO) {
                        part.map { item ->
                            val song = readSong(item.file, item.size, item.modified, reader, covers::save)
                            // A song with new tags isn't a new song.
                            val added = before[song.path]?.added?.takeIf { it > 0 } ?: arrivalOf(item.file)
                            song.copy(added = added).also { onProgress(done.incrementAndGet()) }
                        }
                    }
                }.awaitAll().flatten()
            }
            // Together with the first ones, so that a song with a new name isn't gone in between.
            val leaving = if (index == 0) gone else emptyList()
            withContext(Dispatchers.IO) {
                leaving.chunked(500).forEach { dao.delete(it) }
                dao.save(read)
            }
            setKnown(_known.value.orEmpty() - leaving.toSet() + read.associateBy(Song::path))
        }
        val used = _known.value.orEmpty().values.mapNotNullTo(HashSet(), Song::cover)
        withContext(Dispatchers.IO) { covers.deleteExcept(used) }
    }

    /** On a thread of the watcher. */
    private fun onChange(path: String, isFolder: Boolean, gone: Boolean) {
        val name = path.substringAfterLast('/')
        if (name.startsWith(".") && !isArtistPicture(name)) return
        // It may be somewhere else now, under a name that isn't known here.
        if (isFolder && gone) watcher.stop { isInside(it, path) && it != playlistFolder }
        if (isFolder || isSongFile(name) || isLyricsFile(name) || isPlaylistFile(name) || covers.isFolderPicture(name) || isArtistPicture(name)) changes.trySend(path)
    }

    /** Waits until nothing has happened to a file for a moment, because many programs save in several steps. */
    private suspend fun followChanges() {
        val quietSince = HashMap<String, Long>()
        while (true) {
            val wait = quietSince.values.minOrNull()?.let { (it + QUIET_MS - now()).coerceAtLeast(0) }
            val path = if (wait == null) changes.receive() else withTimeoutOrNull(wait) { changes.receive() }
            if (path != null) quietSince[path] = now()
            if (quietSince.values.none { now() - it >= QUIET_MS }) continue
            // With those that are nearly there, such as the other half of a new name.
            val ready = quietSince.filterValues { now() - it >= QUIET_MS / 2 }.keys.toSet()
            quietSince -= ready
            turn.withLock { check(ready) }
        }
    }

    private fun now() = System.nanoTime() / 1_000_000

    /** Brings the library up to date with these files and folders only. */
    private suspend fun check(paths: Set<String>) {
        if (!hasAccess()) return
        val known = this.known.filterNotNull().first()
        val roots = _roots.value
        val ignored = _ignored.value
        val gone = HashSet<String>()
        val changed = LinkedHashMap<String, Changed>()
        withContext(Dispatchers.IO) {
            for (path in paths) {
                if (!isInsideAny(path, roots) || isInsideAny(path, ignored)) continue
                val file = File(path)
                val name = file.name
                // What is there now is added below.
                artistPictures = artistPictures.filterKeys { !isInside(it, path) }
                when {
                    file.isDirectory -> {
                        val found = findSongs(listOf(file), ignored.toSet()) { if (isFollowing) watcher.watch(it) }
                        artistPictures += found.artistPictures.withMarks()
                        val present = found.songs.mapTo(HashSet(), File::getPath)
                        known.keys.filterTo(gone) { song ->
                            isInside(song, path) && song !in present && !isInsideAny(song, ignored) &&
                                found.unreadable.none { isInside(song, it.path) }
                        }
                        found.songs.map(::look).filter { it.differsFrom(known[it.file.path]) }.forEach { changed[it.file.path] = it }
                    }
                    isArtistPicture(name) && file.isFile -> artistPictures += listOf(file).withMarks()
                    // Also when its size and date are the same, because some programs keep both.
                    isSongFile(name) && file.isFile -> changed[path] = look(file)
                    covers.isFolderPicture(name) ->
                        known.keys.filter { it.substringBeforeLast('/') == file.parent }.map(::File).filter(File::isFile)
                            .forEach { changed[it.path] = look(it) }
                    // With the folder around it out of reach as well, it is the memory card that has gone.
                    !file.exists() && file.parentFile?.isDirectory == true -> known.keys.filterTo(gone) { isInside(it, path) }
                }
            }
        }
        update(changed.values.toList(), (gone - changed.keys).toList())
        if (paths.any { isPlaylistFile(it) && it.substringBeforeLast('/') == playlistFolder }) _playlistFileChanges.tryEmit(Unit)
        _edits.update { it + 1 }
    }

    companion object {
        const val ROOTS = "musicFolders"
        const val IGNORED = "ignoredFolders"
        private const val QUIET_MS = 1000L
        private const val FEW = 10
        private const val BATCH = 48
        private const val READERS = 3
    }
}
