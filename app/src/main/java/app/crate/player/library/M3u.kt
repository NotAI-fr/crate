package app.crate.player.library

import java.io.File
import java.net.URI
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import kotlin.math.abs

val playlistTypes = setOf("m3u", "m3u8")

fun isPlaylistFile(name: String): Boolean = name.substringAfterLast('.', "").lowercase() in playlistTypes

/** One song in a playlist file: the line that says where it is, and the lines above it that belong to it. */
class M3uEntry(val about: List<String>, val location: String) {
    private val info = about.map(String::trim).lastOrNull { it.startsWith(INFO, ignoreCase = true) }?.drop(INFO.length)

    /** Mostly "Artist - Title". */
    val label: String? = info?.substringAfter(',', "")?.trim()?.ifEmpty { null }

    /** Null when the file doesn't say. */
    val seconds: Long? = info?.takeWhile { it.isDigit() }?.toLongOrNull()?.takeIf { it > 0 }

    private val backslashes = '\\' in location && '/' !in location

    /** [location] with ordinary slashes, or a web address as it is. */
    val path: String = location.trim().let { text ->
        when {
            text.startsWith("file:", ignoreCase = true) -> runCatching { URI(text).path }.getOrNull() ?: text
            backslashes -> text.replace('\\', '/')
            else -> text
        }
    }

    /** How this file writes paths, when that led to the song at [found]. Null when this one doesn't tell. */
    fun styleFor(found: String, folder: String): PathStyle? {
        if (isAddress(location.trim())) return null
        if (!isAbsolute(path) && normal("$folder/$path") == found) return PathStyle(null, "", backslashes)
        val same = sameEnd(path, found)
        if (same == 0) return null
        val rest = found.split('/').takeLast(same).joinToString("/")
        return PathStyle(found.removeSuffix(rest), path.removeSuffix(rest), backslashes)
    }

    companion object {
        const val INFO = "#EXTINF:"
    }
}

/** Songs below [base] are written as [prefix] and the rest of their path. Without a base, all are relative to the playlist. */
data class PathStyle(val base: String?, val prefix: String, val backslashes: Boolean) {
    fun write(path: String, folder: String): String {
        // An address, or a path from another computer that nothing here belongs to.
        if (!path.startsWith("/")) return path
        val text = if (base != null && path.startsWith(base)) prefix + path.removePrefix(base) else relative(path, folder)
        if (backslashes && '\\' !in text) return text.replace('/', '\\')
        // Would be taken for a comment, or for something from Windows.
        return if (text.first() == '#' || text.first().isWhitespace() || ('\\' in text && '/' !in text)) "./$text" else text
    }

    companion object {
        val Relative = PathStyle(null, "", backslashes = false)
    }
}

/**
 * The text of a playlist file, in parts. Everything in there that Crate has no use for is kept,
 * because the file may well be used by other programs too.
 */
class M3u private constructor(
    private val head: List<String>,
    val entries: List<M3uEntry>,
    private val tail: List<String>,
    private val separator: Char,
    /** Comes before the [separator] in files from Windows. The lines from such a file still have it. */
    private val ending: String,
    private val marked: Boolean,
) {
    private val extended = head.any { it.trim().equals(START, ignoreCase = true) }
    private val ownName = head.map(String::trim).lastOrNull { it.startsWith(NAME, ignoreCase = true) }
        ?.drop(NAME.length)?.trim()?.ifEmpty { null }

    /** The name inside the file counts when it is the reason for the file's name. Otherwise the file was renamed since. */
    fun nameIn(file: String): String {
        val name = file.substringBeforeLast('.')
        return ownName?.takeIf { fileNameFor(it) == name } ?: name
    }

    /** With this name inside when [file] can't be called that. */
    fun named(name: String, file: String): M3u {
        if (ownName == name) return this
        val others = head.filterNot { it.trim().startsWith(NAME, ignoreCase = true) }
        val line = if (file.substringBeforeLast('.') == name) emptyList() else listOf(NAME + name.oneLine() + ending)
        return M3u(others.take(1) + line + others.drop(1), entries, tail, separator, ending, marked)
    }

    /**
     * With the songs at [wanted], in that order. [paths] says where each of the [entries] is now. What
     * stays keeps its own lines. A song that is in the file more than once stays so too: the later ones
     * keep following the song they came after.
     */
    fun with(wanted: List<String>, paths: List<String>, new: (path: String) -> M3uEntry?): M3u {
        val keep = wanted.toHashSet()
        val groups = HashMap<String, MutableList<M3uEntry>>()
        var last = mutableListOf<M3uEntry>()
        entries.forEachIndexed { index, entry ->
            val path = paths[index]
            if (path !in keep) return@forEachIndexed
            if (path !in groups) {
                last = mutableListOf()
                groups[path] = last
            }
            last += entry
        }
        return M3u(head, wanted.flatMap { groups[it] ?: listOfNotNull(new(it)) }, tail, separator, ending, marked)
    }

    fun entryFor(song: SavedEntry, location: String): M3uEntry? {
        // There is no way to write these down.
        if ('\n' in location || '\r' in location) return null
        val label = listOfNotNull(song.artist, song.title).joinToString(" - ").oneLine()
        val seconds = if (song.durationMs > 0) (song.durationMs + 500) / 1000 else -1
        return M3uEntry(if (extended) listOf("${M3uEntry.INFO}$seconds,$label$ending") else emptyList(), location + ending)
    }

    /** The commonest way of writing paths in here, or null when there is nothing to go by. */
    fun style(paths: List<String>, folder: String, known: (String) -> Boolean): PathStyle? =
        entries.indices.filter { known(paths[it]) }.mapNotNull { entries[it].styleFor(paths[it], folder) }.commonest()

    override fun toString(): String {
        val lines = head + entries.flatMap { it.about + it.location } + tail
        val text = lines.joinToString("") { it + separator }
        return if (marked) MARK + text else text
    }

    companion object {
        private const val START = "#EXTM3U"
        private const val NAME = "#PLAYLIST:"

        /** Some Windows programs put this at the start of a file. */
        private const val MARK = "\uFEFF"

        val Empty = parse("$START\n")!!

        /** Null when [text] is a list of parts of a web stream, which is written in the same way. */
        fun parse(text: String): M3u? {
            // Very old Macs only used \r.
            val separator = if ('\n' in text || '\r' !in text) '\n' else '\r'
            val ending = if ("\r\n" in text) "\r" else ""
            val lines = text.removePrefix(MARK).split(separator).toMutableList()
            if (lines.last().isEmpty()) lines.removeAt(lines.lastIndex)
            if (lines.any { it.startsWith("#EXT-X-") }) return null

            val head = mutableListOf<String>()
            val entries = mutableListOf<M3uEntry>()
            var above = mutableListOf<String>()
            for (line in lines) {
                if (line.isBlank() || line.trimStart().startsWith("#")) {
                    above += line
                    continue
                }
                if (entries.isEmpty()) {
                    // What comes before the first song's own lines is about the whole file.
                    val own = above.indexOfFirst { it.trimStart().startsWith(M3uEntry.INFO, ignoreCase = true) }
                    head += if (own < 0) above else above.take(own)
                    above = if (own < 0) mutableListOf() else above.drop(own).toMutableList()
                }
                entries += M3uEntry(above, line)
                above = mutableListOf()
            }
            if (entries.isEmpty()) head += above
            return M3u(head, entries, if (entries.isEmpty()) emptyList() else above, separator, ending, text.startsWith(MARK))
        }
    }
}

/** Finds the songs that playlist files are about, also when a file was made on another computer. */
class SongFinder(private val library: Map<String, Song>, private val roots: List<String>, private val ignored: List<String>) {
    private val byFileName by lazy { library.values.groupBy { it.fileName } }
    private val byLabel by lazy {
        library.values.groupBy { listOfNotNull(it.artist, it.title).joinToString(" - ").oneLine().lowercase() }
    }

    operator fun get(path: String): Song? = library[path]

    /** Where [entry] says the song is, without looking whether it is there. [folder] is where the playlist is, if known. */
    fun plain(entry: M3uEntry, folder: String?): String {
        val path = entry.path
        return when {
            isAddress(path) || isWindows(path) -> path
            path.startsWith("/") -> normal(path)
            folder != null -> normal("$folder/$path")
            else -> path
        }
    }

    fun locate(entry: M3uEntry, folder: String?): String {
        val plain = plain(entry, folder)
        // Songs in an ignored folder haven't moved.
        fun isThere(path: String) = path in library || isInsideAny(path, ignored)
        if (isAddress(plain) || isThere(plain)) return plain
        // MPD writes paths from the music folder on.
        if (!isAbsolute(entry.path)) roots.map { normal("$it/${entry.path}") }.find(::isThere)?.let { return it }
        return (sameFile(entry) ?: sameSong(entry))?.path ?: plain
    }

    /** The one song whose path ends the same, such as /home/me/Music/Artist/Album/Song.flac. */
    private fun sameFile(entry: M3uEntry): Song? {
        val parts = entry.path.split('/').filter { it.isNotEmpty() && it != "." && it != ".." }
        val candidates = byFileName[parts.lastOrNull()].orEmpty().groupBy { sameEnd(entry.path, it.path) }
        val (same, songs) = candidates.maxByOrNull { it.key } ?: return null
        val song = songs.singleOrNull() ?: return null
        val label = entry.label
        val fits = label == null || label.contains(song.title.oneLine(), ignoreCase = true)
        // "Disc 1/01.flac" could be anything.
        val enough = same >= 3 || same == parts.size || (same == 2 && label != null)
        return song.takeIf { fits && enough }
    }

    private fun sameSong(entry: M3uEntry): Song? {
        val seconds = entry.seconds ?: return null
        return byLabel[entry.label?.lowercase()].orEmpty().filter { abs(it.durationMs - seconds * 1000) <= 2000 }.minByOrNull { it.path }
    }
}

/** What is in a file, and how its letters are written. */
class FileText(val text: String, private val charset: Charset) {
    /** [new] in the same kind of letters, unless those can't write it. */
    fun encode(new: String): ByteArray = try {
        val bytes = charset.newEncoder().encode(CharBuffer.wrap(new))
        ByteArray(bytes.remaining()).also(bytes::get)
    } catch (e: CharacterCodingException) {
        new.toByteArray()
    }

    companion object {
        /** Null when this isn't text. */
        fun decode(bytes: ByteArray): FileText? {
            if (0.toByte() in bytes) return null
            // Old Windows programs don't use UTF-8. The last one can hold anything, so nothing gets lost.
            return listOf(Charsets.UTF_8, Charset.forName("windows-1252"), Charsets.ISO_8859_1).firstNotNullOfOrNull { charset ->
                try {
                    val text = charset.newDecoder().decode(ByteBuffer.wrap(bytes)).toString()
                    FileText(text, charset).takeIf { it.encode(text).contentEquals(bytes) }
                } catch (e: CharacterCodingException) {
                    null
                }
            }
        }
    }
}

/** What a playlist called [name] can be called as a file, also on an SD card and on Windows. */
fun fileNameFor(name: String): String {
    val clean = name.map { if (it in "/\\:*?\"<>|" || it.isISOControl()) '_' else it }.joinToString("").trim().trimEnd('.')
    // One that starts with a dot would be hidden.
    var short = if (clean.startsWith(".")) "_" + clean.drop(1) else clean.ifEmpty { "Playlist" }
    while (short.toByteArray().size > 200) short = short.dropLast(if (short.last().isLowSurrogate()) 2 else 1)
    return short.trimEnd()
}

fun <T : Any> List<T>.commonest(): T? = groupingBy { it }.eachCount().maxByOrNull { it.value }?.key

private val address = Regex("^[A-Za-z][A-Za-z0-9+.-]+://.*")
private val windows = Regex("^[A-Za-z]:/.*")

private fun isAddress(text: String) = address.matches(text)

private fun isWindows(path: String) = windows.matches(path)

private fun isAbsolute(path: String) = path.startsWith("/") || isWindows(path)

/** Without any . and .. in it. */
private fun normal(path: String): String = File(path).normalize().path

/** How many names at the end of two paths are the same. */
private fun sameEnd(a: String, b: String): Int =
    a.split('/').asReversed().zip(b.split('/').asReversed()).takeWhile { (one, other) -> one == other && one.isNotEmpty() }.size

private fun relative(path: String, folder: String): String {
    val to = path.split('/')
    val from = folder.split('/')
    val same = to.zip(from).takeWhile { (one, other) -> one == other }.size
    // From a memory card to the phone's own storage there is no sensible way.
    if (same < 3) return path
    return (List(from.size - same) { ".." } + to.drop(same)).joinToString("/")
}

private fun String.oneLine() = replace('\n', ' ').replace('\r', ' ')
