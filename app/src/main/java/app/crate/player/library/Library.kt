package app.crate.player.library

import android.content.SharedPreferences
import android.os.SystemClock
import androidx.core.content.edit
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
    private var lastScan: Long? = null

    init {
        scope.launch { setKnown(withContext(Dispatchers.IO) { dao.all() }.associateBy(Song::path)) }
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

    /** Looks for changes, unless that was done a moment ago. */
    fun rescanIfStale() {
        val last = lastScan
        if (last == null || SystemClock.elapsedRealtime() - last > STALE_MS) rescan()
    }

    fun rescan() {
        if (!hasAccess()) return
        val previous = job
        lastScan = SystemClock.elapsedRealtime()
        // At once, so that nobody takes the songs for complete when folders were just changed.
        _scan.value = ScanState.Looking
        job = scope.launch {
            previous?.cancelAndJoin()
            try {
                scan(_roots.value, _ignored.value)
            } finally {
                _scan.value = ScanState.Idle
            }
        }
    }

    private class Changed(val file: File, val size: Long, val modified: Long)

    private suspend fun scan(roots: List<String>, ignored: List<String>) {
        val known = this.known.filterNotNull().first()
        _scan.value = ScanState.Looking

        val gone = mutableListOf<String>()
        val undated = mutableListOf<Song>()
        val changed = withContext(Dispatchers.IO) {
            val found = findSongs(roots.map(::File), ignored.toSet())
            val present = found.songs.mapTo(HashSet(), File::getPath)
            known.keys.filterTo(gone) { path ->
                !isInsideAny(path, roots) ||
                    (path !in present && !isInsideAny(path, ignored) && found.unreadable.none { isInside(path, it.path) })
            }
            // From before Crate kept this.
            known.values.filter { it.added == 0L && it.path in present }
                .mapTo(undated) { it.copy(added = arrivalOf(File(it.path))) }
            found.songs.map { Changed(it, it.length(), it.lastModified()) }.filter {
                val old = known[it.file.path]
                old == null || old.size != it.size || old.modified != it.modified
            }
        }
        if (gone.isNotEmpty()) {
            withContext(Dispatchers.IO) { gone.chunked(500).forEach { dao.delete(it) } }
            setKnown(known - gone.toSet())
        }
        if (undated.isNotEmpty()) {
            withContext(Dispatchers.IO) { dao.save(undated) }
            setKnown(_known.value.orEmpty() + undated.associateBy(Song::path))
        }

        val done = AtomicInteger()
        // Saved in batches, so songs appear along the way and closing the app loses little.
        for (batch in changed.chunked(BATCH)) {
            _scan.value = ScanState.Reading(done.get(), changed.size)
            val read = coroutineScope {
                batch.chunked((BATCH + READERS - 1) / READERS).map { part ->
                    async(Dispatchers.IO) {
                        part.map { item ->
                            val song = readSong(item.file, item.size, item.modified, reader, covers::save)
                            // A song with new tags isn't a new song.
                            val added = known[song.path]?.added?.takeIf { it > 0 } ?: arrivalOf(item.file)
                            song.copy(added = added).also {
                                _scan.value = ScanState.Reading(done.incrementAndGet(), changed.size)
                            }
                        }
                    }
                }.awaitAll().flatten()
            }
            withContext(Dispatchers.IO) { dao.save(read) }
            setKnown(_known.value.orEmpty() + read.associateBy(Song::path))
        }

        if (gone.isNotEmpty() || changed.isNotEmpty()) {
            val used = _known.value.orEmpty().values.mapNotNullTo(HashSet(), Song::cover)
            withContext(Dispatchers.IO) { covers.deleteExcept(used) }
        }
    }

    companion object {
        const val ROOTS = "musicFolders"
        const val IGNORED = "ignoredFolders"
        private const val STALE_MS = 5 * 60 * 1000L
        private const val BATCH = 48
        private const val READERS = 3
    }
}
