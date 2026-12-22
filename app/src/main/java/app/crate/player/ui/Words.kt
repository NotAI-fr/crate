package app.crate.player.ui

import app.crate.player.library.Folder
import app.crate.player.library.Song

fun songs(count: Int) = if (count == 1) "1 song" else "$count songs"

fun folders(count: Int) = if (count == 1) "1 folder" else "$count folders"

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
