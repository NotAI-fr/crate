package app.crate.player.library

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

enum class FolderSort { Name, Newest }

/** A folder with music somewhere inside it. */
class Folder(
    /** Null for the list of chosen music folders, when there are several. */
    val path: String?,
    val name: String,
    val folders: List<Folder>,
    /** Songs directly in this folder. */
    val songs: List<Song>,
) {
    /** Every song in here, including subfolders, in the order the screen shows them. */
    val allSongs: List<Song> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        folders.flatMap { it.allSongs } + songs
    }
    val songCount: Int = folders.sumOf { it.songCount } + songs.size
    val durationMs: Long = folders.sumOf { it.durationMs } + songs.sumOf { it.durationMs }
    val newest: Long = maxOf(folders.maxOfOrNull { it.newest } ?: 0, songs.maxOfOrNull { it.modified } ?: 0)

    /** When the first of its songs arrived, so one more song in an old folder doesn't make it new. 0 when not known. */
    val added: Long = (folders.map { it.added } + songs.map { it.added }).filter { it > 0 }.minOrNull() ?: 0

    /** The folders from this one down to [target], or null if it isn't in here. */
    fun pathTo(target: String?): List<Folder>? {
        if (path == target) return listOf(this)
        if (path != null && (target == null || !isInside(target, path))) return null
        return folders.firstNotNullOfOrNull { it.pathTo(target) }?.let { listOf(this) + it }
    }
}

/**
 * Builds the folder tree out of the known songs. With one music folder that folder is the top.
 * With several, the top is a list of them.
 */
fun buildFolders(roots: List<String>, songs: List<Song>, sort: FolderSort = FolderSort.Name): Folder {
    val songsIn = songs.groupBy { it.folder }
    val childrenOf = mutableMapOf<String, MutableSet<String>>()
    for (folder in songsIn.keys) {
        val root = roots.firstOrNull { isInside(folder, it) } ?: continue
        var child = folder
        while (child != root) {
            val parent = child.substringBeforeLast('/')
            // Already linked, so everything above it is too.
            if (!childrenOf.getOrPut(parent, ::mutableSetOf).add(child)) break
            child = parent
        }
    }

    val byName = Comparator<Folder> { a, b -> naturalOrder.compare(a.name, b.name) }
    val folderOrder = when (sort) {
        FolderSort.Name -> byName
        FolderSort.Newest -> compareByDescending<Folder> { it.newest }.then(byName)
    }
    val songOrder = when (sort) {
        FolderSort.Name -> albumOrder
        FolderSort.Newest -> compareByDescending<Song> { it.modified }.then(albumOrder)
    }

    fun build(path: String): Folder = Folder(
        path = path,
        name = path.substringAfterLast('/'),
        folders = childrenOf[path].orEmpty().map(::build).sortedWith(folderOrder),
        songs = songsIn[path].orEmpty().sortedWith(songOrder),
    )

    return roots.singleOrNull()?.let(::build)
        ?: Folder(null, "Music", roots.map(::build).sortedWith(folderOrder), emptyList())
}

fun dayOf(time: Long): LocalDate = Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault()).toLocalDate()

private val disc = Regex("^(cd|dis[ck])[ _-]*\\d+\\b", RegexOption.IGNORE_CASE)

/**
 * Folders that hold an album, the latest to arrive first. Those that came on the same day are in the
 * order of their files' own dates, because copying a whole library over says nothing about each album.
 */
fun newestFolders(top: Folder): List<Folder> {
    val found = mutableListOf<Folder>()
    fun look(folder: Folder) {
        // "CD 1" means nothing by itself, so the folder around it is shown.
        val (discs, others) = folder.folders.partition { disc.containsMatchIn(it.name) }
        if (folder.added > 0 && (folder.songs.isNotEmpty() || discs.isNotEmpty())) found += folder
        others.forEach(::look)
    }
    // The chosen music folders themselves are never news.
    val roots = if (top.path == null) top.folders else listOf(top)
    roots.flatMap { it.folders }.forEach(::look)
    return found.sortedWith(compareByDescending<Folder> { dayOf(it.added) }.thenByDescending { it.newest })
}

/** The nearest folder that all of [songs] are in. */
fun sharedFolder(songs: List<Song>): String? {
    var shared = songs.firstOrNull()?.folder ?: return null
    for (song in songs) {
        while (!isInside(song.path, shared)) shared = shared.substringBeforeLast('/', "").ifEmpty { return null }
    }
    return shared
}
