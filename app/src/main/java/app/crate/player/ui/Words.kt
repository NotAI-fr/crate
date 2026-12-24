package app.crate.player.ui

import app.crate.player.library.Album
import app.crate.player.library.Artist
import app.crate.player.library.Folder
import app.crate.player.library.Playlist
import app.crate.player.library.Song
import app.crate.player.library.dayOf
import app.crate.player.playback.QueueState
import app.crate.player.playback.ShuffleKind
import java.time.LocalDate
import java.time.temporal.ChronoUnit

fun songs(count: Int) = if (count == 1) "1 song" else "$count songs"

fun folders(count: Int) = if (count == 1) "1 folder" else "$count folders"

fun albums(count: Int) = if (count == 1) "1 album" else "$count albums"

/** The length of one song, like 3:51. */
fun songLength(ms: Long): String {
    val seconds = ms / 1000
    val hours = seconds / 3600
    return if (hours > 0) {
        "%d:%02d:%02d".format(hours, seconds / 60 % 60, seconds % 60)
    } else {
        "%d:%02d".format(seconds / 60, seconds % 60)
    }
}

/** The length of many songs, like 3 h 41 min. */
fun totalLength(ms: Long): String {
    val minutes = (ms + 30_000) / 60_000
    return if (minutes >= 60) "${minutes / 60} h ${minutes % 60} min" else "${minutes.coerceAtLeast(1)} min"
}

fun describe(folder: Folder): String =
    if (folder.folders.isNotEmpty()) {
        "${folders(folder.folders.size)}, ${songs(folder.songCount)} in total"
    } else {
        listOfNotNull(songs(folder.songCount), folder.durationMs.takeIf { it > 0 }?.let(::totalLength)).joinToString(", ")
    }

/** "3 albums, 34 songs". */
fun describe(artist: Artist): String =
    listOfNotNull(artist.albums.size.takeIf { it > 0 }?.let(::albums), songs(artist.songs.size)).joinToString(", ")

/** "Mara Quill, 2024", leaving out what isn't known. */
fun describe(album: Album): String =
    listOfNotNull(album.artist, album.year?.toString()).joinToString(", ").ifEmpty { songs(album.songs.size) }

/** "63 songs, 3 h 41 min". */
fun describe(playlist: Playlist): String =
    listOfNotNull(songs(playlist.songs.size), playlist.durationMs.takeIf { it > 0 }?.let(::totalLength)).joinToString(", ")

/** "FLAC", or "FLAC and MP3" for an album in both. */
fun formats(songs: List<Song>): String =
    songs.map { it.fileName.substringAfterLast('.', "").uppercase() }.distinct().sorted().joinToString(" and ")

/** "Night Ferry, 3:51", for where the artist is known already. */
fun albumAndLength(song: Song): String =
    listOfNotNull(song.album, song.durationMs.takeIf { it > 0 }?.let(::songLength)).joinToString(", ")

/** "added yesterday" or, shorter to fit, "3 weeks ago". Goes by the calendar, not the number of hours. */
fun whenAdded(time: Long, today: LocalDate = LocalDate.now()): String {
    val days = ChronoUnit.DAYS.between(dayOf(time), today)
    return when {
        days <= 0 -> "added today"
        days == 1L -> "added yesterday"
        days < 14 -> "$days days ago"
        days < 60 -> "${days / 7} weeks ago"
        days < 365 -> "${days / 30} months ago"
        else -> "over a year ago"
    }
}

/** "Shuffle", or "Smart shuffle". */
val ShuffleKind.title: String get() = if (this == ShuffleKind.Normal) "Shuffle" else "$name shuffle"

/** "Released on shuffle, 31 left". [from] is the folder that the queue is about, if there is one. */
fun queueLine(state: QueueState, from: String?): String = listOfNotNull(
    if (state.shuffled) listOfNotNull(from, "on ${state.shuffleKind.title.lowercase()}").joinToString(" ") else from,
    if (state.next.isEmpty()) "last song" else "${state.next.size} left",
).joinToString(", ").replaceFirstChar(Char::uppercase)

/** "Mara Quill, 3:51", leaving out what isn't known. */
fun artistAndLength(song: Song): String =
    listOfNotNull(song.artist, song.durationMs.takeIf { it > 0 }?.let(::songLength)).joinToString(", ")

/** "Night Ferry, 2024, track 3 of 12", leaving out what isn't known. */
fun albumLine(song: Song): String = listOfNotNull(
    song.album,
    song.year?.toString(),
    song.track?.let { track -> "track $track" + song.trackTotal?.let { " of $it" }.orEmpty() },
).joinToString(", ")

/** "FLAC, 1012 kbps, 44.1 kHz, 16-bit", leaving out what isn't known. */
fun fileLine(song: Song, bits: Int?): String = listOfNotNull(
    song.fileName.substringAfterLast('.', "").uppercase().ifEmpty { null },
    song.bitrate?.let { "$it kbps" },
    song.sampleRate?.let { "${(it / 1000.0).toBigDecimal().stripTrailingZeros().toPlainString()} kHz" },
    bits?.let { "$it-bit" },
).joinToString(", ")

/** "Very gentle" for VeryGentle. */
val Enum<*>.words: String
    get() = name.replace(Regex("(?<=.)[A-Z]")) { " " + it.value.lowercase() }

/** "1 tab", "4 tabs". */
fun count(number: Int, what: String) = if (number == 1) "1 $what" else "$number ${what}s"

/** "Checked today". */
fun whenChecked(time: Long, today: LocalDate = LocalDate.now()): String {
    val days = ChronoUnit.DAYS.between(dayOf(time), today)
    return when {
        days <= 0 -> "Checked today"
        days == 1L -> "Checked yesterday"
        else -> "Checked $days days ago"
    }
}
