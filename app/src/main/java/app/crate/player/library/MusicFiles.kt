package app.crate.player.library

import android.system.ErrnoException
import android.system.Os
import java.io.File

private val songTypes = setOf("mp3", "flac", "opus", "ogg", "oga", "m4a", "aac", "wav")

/** What a look through the music folders found. */
class FoundFiles(
    val songs: List<File>,
    /** Folders that couldn't be read just now. Songs known to be in them must not be forgotten. */
    val unreadable: List<File>,
    /** See [isArtistPicture]. */
    val artistPictures: List<File>,
)

private val artistPictureNames = listOf("jpg", "jpeg", "png").flatMap { listOf(".artist.$it", "artist.$it") }.toSet()

/** Whether a file with this [name] is a picture of the artist whose folder it is in. With a dot in front, other apps leave it alone. */
fun isArtistPicture(name: String) = name.lowercase() in artistPictureNames

fun isSongFile(name: String) = !name.startsWith(".") && name.substringAfterLast('.', "").lowercase() in songTypes

/**
 * Lists the songs inside [roots], and nowhere else. Never opens the [ignored] folders. Only looks at names.
 * Calls [beforeOpening] with every folder, before looking at what is in it.
 */
fun findSongs(roots: List<File>, ignored: Set<String> = emptySet(), beforeOpening: (File) -> Unit = {}): FoundFiles {
    val songs = mutableListOf<File>()
    val unreadable = mutableListOf<File>()
    val artistPictures = mutableListOf<File>()
    val waiting = ArrayDeque(roots)
    while (waiting.isNotEmpty()) {
        val folder = waiting.removeFirst()
        beforeOpening(folder)
        val children = folder.listFiles()
        if (children == null) {
            unreadable += folder
            continue
        }
        for (child in children) {
            if (isArtistPicture(child.name)) {
                if (child.isFile) artistPictures += child
                continue
            }
            // Dots cover hidden files and Syncthing's temporary files, .stfolder and .stversions.
            if (child.name.startsWith(".")) continue
            // Checking the type by name first avoids asking the slow storage about most files.
            if (isSongFile(child.name) && child.isFile) {
                songs += child
            } else if (child.path !in ignored && child.isDirectory) {
                waiting += child
            }
        }
    }
    return FoundFiles(songs, unreadable, artistPictures)
}

/**
 * When a file was put on this phone. Copying programs often keep the date of the original as the
 * modified time, but nothing can set back the time of the last change to the file's entry.
 */
fun arrivalOf(file: File): Long {
    val now = System.currentTimeMillis()
    return try {
        (Os.stat(file.path).st_ctime * 1000).takeIf { it in 1..now } ?: now
    } catch (e: ErrnoException) {
        now
    }
}

fun isInside(path: String, folder: String): Boolean = path == folder || path.startsWith("$folder/")

fun isInsideAny(path: String, folders: Collection<String>): Boolean = folders.any { isInside(path, it) }

/** Adds [folder] to the chosen folders. A folder inside another one is already covered by it. */
fun addFolder(folders: List<String>, folder: String): List<String> =
    if (isInsideAny(folder, folders)) folders else folders.filterNot { isInside(it, folder) } + folder

/** Compares names the way people do: "Track 2" before "Track 10", capitals ignored. */
val naturalOrder: Comparator<String> = Comparator { a, b ->
    var i = 0
    var j = 0
    while (i < a.length && j < b.length) {
        if (a[i].isAsciiDigit() && b[j].isAsciiDigit()) {
            val startA = i
            val startB = j
            while (i < a.length && a[i].isAsciiDigit()) i++
            while (j < b.length && b[j].isAsciiDigit()) j++
            val numberA = a.substring(startA, i).trimStart('0')
            val numberB = b.substring(startB, j).trimStart('0')
            val order = compareValuesBy(numberA, numberB, { it.length }, { it })
            if (order != 0) return@Comparator order
        } else {
            val order = a[i].lowercaseChar().compareTo(b[j].lowercaseChar())
            if (order != 0) return@Comparator order
            i++
            j++
        }
    }
    val rest = (a.length - i).compareTo(b.length - j)
    if (rest != 0) rest else a.compareTo(b)
}

private fun Char.isAsciiDigit() = this in '0'..'9'

/** Disc, then track, then file name. Songs without a track number come after those with one. */
val albumOrder: Comparator<Song> =
    compareBy<Song> { it.disc ?: 1 }
        .thenBy { it.track ?: Int.MAX_VALUE }
        .thenBy(naturalOrder) { it.fileName }
