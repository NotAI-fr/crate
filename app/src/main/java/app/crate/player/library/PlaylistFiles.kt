package app.crate.player.library

import android.content.SharedPreferences
import androidx.core.content.edit
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What became of an imported file. */
sealed interface Import {
    /** [missing] are the names of the songs that aren't in the library. */
    class Done(val id: Long, val name: String, val total: Int, val missing: List<String>) : Import
    class NothingFound(val name: String, val total: Int) : Import
    class AlreadyThere(val name: String) : Import
    data object NotAPlaylist : Import
}

/**
 * Keeps the playlists the same as the .m3u and .m3u8 files in a folder the user chose. Those files
 * can be shared with other programs and computers. So a file is only written after a change made in
 * Crate, everything in it that Crate doesn't know is kept, and a file that was changed elsewhere in
 * the meantime is never overwritten. Main thread only.
 */
class PlaylistFiles(
    private val scope: CoroutineScope,
    private val playlists: Playlists,
    private val dao: PlaylistDao,
    songs: Flow<Map<String, Song>?>,
    /** Whether [songs] is complete. Before that, a playlist's songs can't be looked up. */
    complete: Flow<Boolean>,
    roots: Flow<List<String>>,
    ignored: Flow<List<String>>,
    private val settings: SharedPreferences,
    private val hasAccess: () -> Boolean,
) {
    private val _folder = MutableStateFlow(settings.getString(FOLDER, null))

    /** Null when the playlists are only kept in Crate. */
    val folder: StateFlow<String?> = _folder.asStateFlow()

    private val _notices = MutableSharedFlow<String>(extraBufferCapacity = 8, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** What the user has to know about their files. */
    val notices: SharedFlow<String> = _notices.asSharedFlow()

    private val _busy = MutableStateFlow(true)

    /** Whether something still has to be compared, read or written. */
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private val looks = MutableStateFlow(0)
    private val finder = combine(songs.filterNotNull(), complete, roots, ignored) { library, isComplete, rootsNow, ignoredNow ->
        SongFinder(library, rootsNow, ignoredNow).takeIf { isComplete }
    }

    private val links = HashMap<Long, SavedFile>()

    /** Files of playlists deleted in Crate, for when that is undone. */
    private val deleted = HashMap<Long, SavedFile>()
    private val saidSo = HashSet<String>()

    init {
        scope.launch {
            val lists = playlists.saved.filterNotNull().first()
            // Without its playlist, the file comes in as a new one. It must never be taken for a deleted one.
            withContext(Dispatchers.IO) { dao.files() }.forEach { if (it.playlist in lists) links[it.playlist] = it else dao.forgetFile(it.playlist) }
            combine(playlists.saved.filterNotNull(), finder, folder, looks) { _, finderNow, _, _ -> finderNow }.conflate().collect { finderNow ->
                _busy.value = true
                sync(finderNow)
                _busy.value = false
            }
        }
    }

    fun choose(folder: String?) {
        settings.edit { putString(FOLDER, folder) }
        _folder.value = folder
    }

    /** Looks for changes made to the files by others. */
    fun refresh() = looks.update { it + 1 }

    /**
     * Makes a playlist out of a file from anywhere. [folder] is where that file is, or null when it
     * isn't in a folder on this phone.
     */
    suspend fun import(fileName: String, bytes: ByteArray, folder: String?): Import {
        val content = FileText.decode(bytes)?.text
        val m3u = content?.takeIf { isPlaylistFile(fileName) || it.trimStart('\uFEFF').startsWith("#EXTM3U") }?.let(M3u::parse)
            ?: return Import.NotAPlaylist
        val name = m3u.nameIn(fileName)
        if (folder != null && folder == this.folder.value) return Import.AlreadyThere(name)
        val finderNow = finder.filterNotNull().first()
        val entries = withContext(Dispatchers.Default) { finderNow.entriesOf(m3u, folder, null) }
        val missing = entries.filter { finderNow[it.path] == null }
        if (missing.size == entries.size) return Import.NothingFound(name, entries.size)
        return Import.Done(playlists.insert(name, entries), name, entries.size, missing.map { it.title })
    }

    private class OnDisk(val file: FileText, val m3u: M3u)

    private suspend fun sync(finder: SongFinder?) {
        val here = folder.value
        links.values.filter { it.path.substringBeforeLast('/') != here }.forEach { unlink(it) }
        if (here == null || finder == null || !hasAccess()) return
        // Without the folder, such as on a memory card that was taken out, everything waits.
        val files = withContext(Dispatchers.IO) { read(here) } ?: return

        val missing = links.values.count { it.path !in files }
        // Several playlists that are all gone at once look more like trouble with the folder.
        val trouble = missing > 1 && missing == links.size
        for (link in links.values.toList()) {
            val list = playlists.saved.value.orEmpty()[link.playlist]
            val there = files[link.path]
            when {
                list == null -> {
                    if (there?.file?.text == link.text) {
                        if (!delete(link)) continue
                        deleted[link.playlist] = link
                        files -= link.path
                    }
                    unlink(link)
                }
                link.path !in files -> {
                    val moved = files.entries.find { (path, file) ->
                        file != null && file.file.text == link.text && file.m3u.entries.isNotEmpty() && links.values.none { it.path == path }
                    }
                    when {
                        moved != null -> {
                            val name = moved.value!!.m3u.nameIn(File(moved.key).name)
                            keep(link.copy(path = moved.key))
                            if (!list.edited) playlists.update(link.playlist, list, list.copy(name = name))
                        }
                        list.edited -> write(link.playlist, list, link.path, link.text, null, here, finder, files)
                        !trouble && playlists.update(link.playlist, list, null) -> unlink(link)
                    }
                }
                // Can't be read just now.
                there == null -> Unit
                there.file.text == link.text ->
                    if (list.edited) {
                        write(link.playlist, list, link.path, link.text, there.file, here, finder, files)
                    } else {
                        fillIn(link.playlist, list, there.m3u, here, finder)
                    }
                else -> takeIn(link, list, there, here, finder)
            }
        }

        fun unlinked() = playlists.saved.value.orEmpty().filterKeys { it != Playlists.LIKED && it !in links }
        for ((path, file) in files.toList()) {
            if (file == null || links.values.any { it.path == path }) continue
            val name = file.m3u.nameIn(File(path).name)
            val entries = withContext(Dispatchers.Default) { finder.entriesOf(file.m3u, here, null) }
            val same = unlinked().entries.find { (_, list) -> list.name == name && list.paths() == entries.map { it.path } }
            val id = if (same != null) {
                playlists.update(same.key, same.value, same.value.copy(edited = false))
                same.key
            } else {
                playlists.insert(name, entries, edited = false)
            }
            keep(SavedFile(id, path, file.file.text))
        }
        for ((id, list) in unlinked()) {
            val before = deleted.remove(id)?.takeIf { it.path.substringBeforeLast('/') == here && it.path !in files }
            write(id, list, before?.path, before?.text, null, here, finder, files)
        }
    }

    /** The playlist files in [folder] by path, null for those that can't be read. Null when the folder can't be. */
    private fun read(folder: String): MutableMap<String, OnDisk?>? {
        val names = File(folder).listFiles() ?: return null
        val found = LinkedHashMap<String, OnDisk?>()
        // Dots cover Syncthing's temporary files.
        for (file in names.sortedBy { it.name }) {
            if (file.name.startsWith(".") || !isPlaylistFile(file.name) || !file.isFile) continue
            found[file.path] = read(file)?.let { text -> M3u.parse(text.text)?.let { OnDisk(text, it) } }
        }
        return found
    }

    private fun read(file: File): FileText? = try {
        if (file.length() > MAX_BYTES) null else FileText.decode(file.readBytes())
    } catch (e: IOException) {
        null
    }

    /** The file was changed by something else. */
    private suspend fun takeIn(link: SavedFile, list: StoredPlaylist, there: OnDisk, here: String, finder: SongFinder) {
        val entries = withContext(Dispatchers.Default) { finder.entriesOf(there.m3u, here, list) }
        val name = there.m3u.nameIn(File(link.path).name)
        val new = StoredPlaylist(name, entries)
        if (!playlists.update(link.playlist, list, new)) return
        keep(link.copy(text = there.file.text))
        if (list.edited && (list.name != name || list.paths() != new.paths())) {
            playlists.insert("${list.name} (Crate)", list.entries)
            _notices.tryEmit("${list.name} was also changed outside Crate, so both versions are kept")
        }
    }

    /** Looks again for songs that weren't there before. */
    private suspend fun fillIn(id: Long, list: StoredPlaylist, m3u: M3u, here: String, finder: SongFinder) {
        val new = withContext(Dispatchers.Default) {
            val absent = list.entries.filter { finder[it.path] == null }.mapTo(HashSet()) { it.path }
            if (absent.isEmpty()) return@withContext list
            val now = m3u.entries.associateBy { finder.plain(it, here) }.filterKeys { it in absent }.mapValues { finder.locate(it.value, here) }
            list.copy(entries = list.entries.map { entry -> now[entry.path]?.let { finder[it] }?.toEntry(id) ?: entry }.distinctBy { it.path })
        }
        if (new.paths() != list.paths()) playlists.update(id, list, new)
    }

    /**
     * Brings the file up to date with [list]. [before] is what was in it when the two were the same.
     * Without a [path] it gets a new file.
     */
    private suspend fun write(
        id: Long,
        list: StoredPlaylist,
        path: String?,
        before: String?,
        there: FileText?,
        here: String,
        finder: SongFinder,
        files: MutableMap<String, OnDisk?>,
    ) {
        val rightName = path != null && (before?.let(M3u::parse) ?: M3u.Empty).nameIn(File(path).name) == list.name
        val written = withContext(Dispatchers.IO) {
            val target = if (rightName) path else freePath(here, list.name, path)
            val fits = File(target).nameWithoutExtension.let { it == fileNameFor(list.name) }
            // "Gym 2", when there is another Gym already.
            val name = if (rightName || fits) list.name else File(target).nameWithoutExtension
            val m3u = before?.let(M3u::parse) ?: M3u.Empty
            val wanted = list.paths()
            val keep = wanted.toHashSet()
            val paths = m3u.entries.map { entry -> finder.plain(entry, here).takeIf { it in keep } ?: finder.locate(entry, here) }
            val known = { song: String -> finder[song] != null }
            // Like the rest of this file, or else like the other files. They work for whatever else reads them.
            val style = m3u.style(paths, here, known) ?: files.values.filterNotNull().mapNotNull { file ->
                file.m3u.style(file.m3u.entries.map { finder.locate(it, here) }, here, known)
            }.commonest() ?: PathStyle.Relative
            val byPath = list.entries.associateBy { it.path }
            val new = m3u.with(wanted, paths) { m3u.entryFor(byPath.getValue(it), style.write(it, here)) }
            val text = (if (rightName) new else new.named(name, File(target).name)).toString()
            try {
                if (target != path || there == null || text != before) {
                    // It may have changed since it was read, a moment ago.
                    val now = path?.let(::File)?.takeIf(File::exists)?.let { read(it) ?: return@withContext null }
                    if (now?.text != there?.text) {
                        refresh()
                        return@withContext null
                    }
                    // On a memory card, "gym" and "Gym" are one file, which must not be deleted.
                    val sameFile = path != null && target != path && target.equals(path, ignoreCase = true)
                    if (sameFile) File(path).renameTo(File(target))
                    save(File(target), (there ?: FileText("", Charsets.UTF_8)).encode(text))
                    if (path != null && target != path && !sameFile) File(path).delete()
                }
                Triple(target, name, text)
            } catch (e: IOException) {
                if (saidSo.add(list.name)) _notices.tryEmit("${list.name} couldn't be saved in the playlist folder")
                null
            }
        } ?: return
        val (target, name, text) = written
        if (path != null) files -= path
        files[target] = M3u.parse(text)?.let { OnDisk(FileText(text, Charsets.UTF_8), it) }
        keep(SavedFile(id, target, text))
        // When it was changed in the meantime, it is written once more.
        playlists.update(id, list, list.copy(name = name, edited = false))
    }

    /** Where a playlist called [name] can go without replacing anything. [now] is where it is. */
    private fun freePath(folder: String, name: String, now: String?): String {
        val type = now?.substringAfterLast('.') ?: "m3u8"
        val start = fileNameFor(name)
        // Memory cards see no difference between capitals and small letters, nor do people.
        val taken = File(folder).list().orEmpty().filter { "$folder/$it" != now }
            .filter(::isPlaylistFile).mapTo(HashSet()) { it.substringBeforeLast('.').lowercase() }
        val free = generateSequence(1) { it + 1 }.map { if (it == 1) start else "$start $it" }
            .first { it.lowercase() !in taken && ("$folder/$it.$type".let { path -> path == now || path.equals(now, true) || !File(path).exists() }) }
        return "$folder/$free.$type"
    }

    /** All or nothing, so that a full or missing card can't leave half a file. */
    private fun save(file: File, bytes: ByteArray) {
        val half = File(file.parentFile, ".crate-${file.name.hashCode()}.tmp")
        try {
            half.writeBytes(bytes)
            Files.move(half.toPath(), file.toPath(), REPLACE_EXISTING, ATOMIC_MOVE)
        } finally {
            half.delete()
        }
    }

    /** Whether it is gone. */
    private suspend fun delete(link: SavedFile): Boolean = withContext(Dispatchers.IO) {
        val file = File(link.path)
        read(file)?.text == link.text && file.delete()
    }

    private suspend fun keep(link: SavedFile) {
        links[link.playlist] = link
        withContext(Dispatchers.IO) { dao.save(link) }
    }

    private suspend fun unlink(link: SavedFile) {
        links -= link.playlist
        withContext(Dispatchers.IO) { dao.forgetFile(link.playlist) }
    }

    /** The songs in [m3u], once each. Those that aren't there keep their places, with what [before] knew about them. */
    private fun SongFinder.entriesOf(m3u: M3u, folder: String?, before: StoredPlaylist?): List<SavedEntry> {
        val known = before?.entries.orEmpty().associateBy { it.path }
        return m3u.entries.map { entry ->
            val path = locate(entry, folder)
            this[path]?.toEntry(0) ?: known[path] ?: SavedEntry(
                0, 0, path,
                title = entry.label ?: path.substringAfterLast('/').substringBeforeLast('.'),
                artist = null,
                album = null,
                durationMs = (entry.seconds ?: 0) * 1000,
            )
        }.distinctBy { it.path }
    }

    private fun StoredPlaylist.paths() = entries.map { it.path }

    companion object {
        const val FOLDER = "playlistFolder"
        private const val MAX_BYTES = 5_000_000
    }
}
