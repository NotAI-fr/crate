package app.crate.player.library

import android.util.Log
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset

/** A line of lyrics, or several that are sung at the same moment. Empty during a break. */
data class LyricLine(val startMs: Long, val text: String)

/** Without times in them, lyrics aren't [synced], and every line starts at 0. */
data class Lyrics(val lines: List<LyricLine>, val synced: Boolean) {
    /** Which line is being sung, or -1 before the first one. */
    fun lineAt(positionMs: Long): Int {
        val found = lines.binarySearchBy(positionMs) { it.startMs }
        return if (found >= 0) found else -found - 2
    }
}

private val time = Regex("""\[(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?]""")
private val wordTime = Regex("""<\d{1,3}:\d{1,2}(?:[.:]\d{1,3})?>""")
private val label = Regex("""\[([A-Za-z#]+):(.*)]""")

/** What .lrc files say about themselves. Anything else, such as "[Chorus: Someone]", is part of the words. */
private val labels = setOf(
    "ti", "ar", "al", "au", "lr", "by", "re", "tool", "ve", "la", "id", "length", "offset", "total", "encoding", "hash", "sign", "qq", "kana", "language", "#",
)

/** Reads the text of an .lrc file, or plain lyrics. Null when there is nothing to show. */
fun parseLyrics(text: String): Lyrics? {
    val timed = mutableListOf<LyricLine>()
    val plain = mutableListOf<String>()
    var offsetMs = 0L
    for (line in text.lineSequence().map(String::trim)) {
        // One line can have several times in front, for words that come back.
        val times = mutableListOf<Long>()
        var rest = line
        while (true) {
            val match = time.matchAt(rest, 0) ?: break
            val (minutes, seconds, fraction) = match.destructured
            times += minutes.toLong() * 60_000 + seconds.toLong() * 1000 + fraction.padEnd(3, '0').toLong()
            rest = rest.substring(match.range.last + 1).trimStart()
        }
        rest = rest.replace(wordTime, "").trim()
        times.mapTo(timed) { LyricLine(it, rest) }
        val (name, value) = label.matchEntire(rest)?.destructured?.takeIf { it.component1().lowercase() in labels } ?: run {
            plain += rest
            continue
        }
        if (name.equals("offset", ignoreCase = true)) offsetMs = value.trim().toLongOrNull() ?: 0
    }

    // Some programs put 0 in front of every line when they don't know the times.
    if (timed.any { it.text.isNotEmpty() } && timed.any { it.startMs > 0 }) {
        val lines = timed.groupBy { it.startMs }.toSortedMap().map { (start, together) ->
            // A positive offset means the words should come sooner.
            val words = together.map { it.text }.filter(String::isNotEmpty).distinct().joinToString("\n")
            LyricLine((start - offsetMs).coerceAtLeast(0), words)
        }
        return Lyrics(lines, synced = true)
    }
    val words = plain.dropWhile(String::isEmpty).dropLastWhile(String::isEmpty)
    return if (words.isEmpty()) null else Lyrics(words.map { LyricLine(0, it) }, synced = false)
}

/**
 * The .lrc file next to the song, or else the lyrics inside the song itself, or else a .txt file next to it.
 * Of several inside the song, those with times win.
 */
fun findLyrics(song: File, embedded: (File) -> List<String> = TagLibReader::lyrics): Lyrics? {
    fun beside(vararg types: String) = types.map { File(song.parentFile, "${song.nameWithoutExtension}.$it") }
        .firstOrNull(File::isFile)?.let(::readText)?.let(::parseLyrics)

    fun inside() = embedded(song).mapNotNull(::parseLyrics).let { all -> all.find(Lyrics::synced) ?: all.firstOrNull() }
    return beside("lrc", "LRC") ?: inside() ?: beside("txt", "TXT")
}

/** Whether a file with this [name] can have the words of a song next to it. */
fun isLyricsFile(name: String) = name.substringAfterLast('.', "").lowercase() in setOf("lrc", "txt")

private fun readText(file: File): String? = try {
    if (file.length() > 1024 * 1024) null else decode(file.readBytes())
} catch (e: IOException) {
    Log.w("Crate", "Could not read a lyrics file", e)
    null
}

/** Most files are UTF-8, but older Windows tools wrote other kinds. */
private fun decode(bytes: ByteArray): String {
    fun startsWith(vararg mark: Int) = bytes.size >= mark.size && mark.indices.all { bytes[it] == mark[it].toByte() }
    val text = when {
        startsWith(0xFF, 0xFE) || startsWith(0xFE, 0xFF) -> bytes.toString(Charsets.UTF_16)
        else -> try {
            Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString()
        } catch (e: CharacterCodingException) {
            bytes.toString(Charset.forName("windows-1252"))
        }
    }
    return text.removePrefix("\uFEFF")
}
