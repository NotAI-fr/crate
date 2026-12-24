package app.crate.player.history

import android.util.JsonReader
import android.util.JsonToken
import java.io.IOException
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Locale

/** A play that Last.fm knows about. It keeps no more than this. */
data class Scrobble(val time: Long, val title: String, val artist: String, val album: String?)

/**
 * Reads what the free export sites make, because Last.fm has no export of its own:
 * - lastfm.ghan.nl as CSV, with the names of the columns on top and the time in seconds;
 * - lastfm.ghan.nl as JSON, which is what Last.fm answered, page by page;
 * - benjaminbenben.com/lastfm-to-csv, which is just artist, album, title and "24 Dec 2026, 10:35" in UTC.
 *
 * Null when [text] is none of those.
 */
fun readScrobbles(text: String, now: Long = System.currentTimeMillis()): List<Scrobble>? {
    val start = text.trimStart('\uFEFF', ' ', '\t', '\r', '\n')
    val found = if (start.startsWith("[") || start.startsWith("{")) readJson(start) else readCsv(start)
    // Scrobblers with a wrong clock left plays in 1970. Those would say nothing about when.
    return found?.filter { it.time in FIRST_SCROBBLE..now + DAY_MS }?.ifEmpty { null }
}

private const val DAY_MS = 86_400_000L

/** Last.fm began in 2002. */
private const val FIRST_SCROBBLE = 1_009_843_200_000L

private fun scrobble(time: Long?, title: String?, artist: String?, album: String?): Scrobble? =
    if (time == null || title.isNullOrBlank() || artist.isNullOrBlank()) null else Scrobble(time, title, artist, album?.ifBlank { null })

// CSV

private fun readCsv(text: String): List<Scrobble> {
    val rows = rowsOf(text).iterator()
    if (!rows.hasNext()) return emptyList()
    val first = rows.next()
    val columns = first.map { it.trim().lowercase() }
    val artist = columns.indexOf("artist")
    val title = listOf("track", "title", "name").map(columns::indexOf).firstOrNull { it >= 0 } ?: -1
    val time = listOf("uts", "utc_time", "date").map(columns::indexOf).firstOrNull { it >= 0 } ?: -1
    if (artist >= 0 && title >= 0 && time >= 0) {
        val album = columns.indexOf("album")
        return rows.asSequence().mapNotNull {
            scrobble(it.getOrNull(time)?.let(::timeOf), it.getOrNull(title), it.getOrNull(artist), it.getOrNull(album))
        }.toList()
    }
    // The song that was playing during the export has no time, and is left out.
    return (sequenceOf(first) + rows.asSequence()).filter { it.size == 4 }
        .mapNotNull { (by, album, name, date) -> scrobble(timeOf(date), name, by, album) }.toList()
}

/** Splits up lines and commas, except for those between quotes. */
private fun rowsOf(text: String): Sequence<List<String>> = sequence {
    val row = mutableListOf<String>()
    val field = StringBuilder()
    var quoted = false
    var at = 0
    while (at < text.length) {
        val letter = text[at++]
        when {
            quoted && letter == '"' -> if (text.getOrNull(at) == '"') field.append(text[at++]) else quoted = false
            quoted -> field.append(letter)
            letter == '"' && field.isEmpty() -> quoted = true
            letter == ',' || letter == '\n' -> {
                row += field.toString().removeSuffix("\r")
                field.clear()
                if (letter == '\n') {
                    yield(row.toList())
                    row.clear()
                }
            }
            else -> field.append(letter)
        }
    }
    if (field.isNotEmpty() || row.isNotEmpty()) yield(row + field.toString().removeSuffix("\r"))
}

private val dates = listOf("d MMM yyyy[','] H:mm", "yyyy-MM-dd[' ']['T']HH:mm[:ss][.SSS]['Z']")
    .map { DateTimeFormatter.ofPattern(it, Locale.ENGLISH) }

private fun timeOf(text: String): Long? {
    text.trim().toLongOrNull()?.let { return it * 1000 }
    return dates.firstNotNullOfOrNull { format ->
        try {
            LocalDateTime.parse(text.trim(), format).toInstant(ZoneOffset.UTC).toEpochMilli()
        } catch (e: DateTimeParseException) {
            null
        }
    }
}

// JSON

/** Bit by bit, because the whole of a long history at once can be more than a phone has room for. */
private fun readJson(text: String): List<Scrobble>? = try {
    buildList { JsonReader(text.reader()).use { it.findScrobbles(this) } }
} catch (e: IOException) {
    null
} catch (e: IllegalStateException) {
    null
}

private fun JsonReader.findScrobbles(found: MutableList<Scrobble>) {
    when (peek()) {
        JsonToken.BEGIN_ARRAY -> {
            beginArray()
            while (hasNext()) findScrobbles(found)
            endArray()
        }
        JsonToken.BEGIN_OBJECT -> {
            var title: String? = null
            var artist: String? = null
            var album: String? = null
            var time: Long? = null
            beginObject()
            while (hasNext()) {
                when (nextName()) {
                    "name" -> title = textIn()
                    "artist" -> artist = textIn("#text", "name")
                    "album" -> album = textIn("#text")
                    "date" -> time = textIn("uts")?.toLongOrNull()?.times(1000)
                    else -> findScrobbles(found)
                }
            }
            endObject()
            scrobble(time, title, artist, album)?.let(found::add)
        }
        else -> skipValue()
    }
}

/** The next value when it is text, or what is under one of [names] in it. */
private fun JsonReader.textIn(vararg names: String): String? {
    var text: String? = null
    when (peek()) {
        JsonToken.STRING, JsonToken.NUMBER -> text = nextString()
        JsonToken.BEGIN_OBJECT -> {
            beginObject()
            while (hasNext()) if (nextName() in names) text = textIn() ?: text else skipValue()
            endObject()
        }
        else -> skipValue()
    }
    return text
}
