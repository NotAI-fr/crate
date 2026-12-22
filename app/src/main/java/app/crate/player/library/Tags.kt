package app.crate.player.library

import android.os.ParcelFileDescriptor
import android.util.Log
import com.kyant.taglib.AudioPropertiesReadStyle
import com.kyant.taglib.TagLib
import java.io.DataInputStream
import java.io.File
import java.io.IOException

/** What can be read from inside a music file. */
class FileTags(
    val tags: Map<String, List<String>> = emptyMap(),
    val durationMs: Long = 0,
    val bitrate: Int? = null,
    val sampleRate: Int? = null,
    val picture: ByteArray? = null,
)

fun interface TagReader {
    fun read(file: File): FileTags
}

object TagLibReader : TagReader {
    override fun read(file: File): FileTags =
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { open ->
            // TagLib closes the number it is given, so each call gets its own copy.
            val audio = TagLib.getAudioProperties(open.dup().detachFd(), AudioPropertiesReadStyle.Average)
            val metadata = TagLib.getMetadata(open.dup().detachFd(), readPictures = true)
            val pictures = metadata?.pictures.orEmpty()
            FileTags(
                tags = metadata?.propertyMap.orEmpty().entries.associate { it.key.uppercase() to it.value.toList() },
                durationMs = audio?.length?.toLong() ?: 0,
                bitrate = audio?.bitrate?.takeIf { it > 0 },
                sampleRate = audio?.sampleRate?.takeIf { it > 0 },
                picture = (pictures.find { it.pictureType == "Front Cover" } ?: pictures.firstOrNull())?.data,
            )
        }

    /** Every tag as it is written in the file, without the picture. */
    fun tags(file: File): Map<String, List<String>> = try {
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { open ->
            TagLib.getMetadata(open.dup().detachFd(), readPictures = false)?.propertyMap.orEmpty()
                .entries.associate { it.key.uppercase() to it.value.toList() }
        }
    } catch (e: IOException) {
        Log.w("Crate", "Could not read the tags of a file", e)
        emptyMap()
    }

    /** The lyrics saved inside a file. Only needed one song at a time, so the library doesn't keep them. */
    fun lyrics(file: File): String? = tags(file).entries
        .filter { isLyrics(it.key) }
        .firstNotNullOfOrNull { (_, values) -> values.firstOrNull(String::isNotBlank) }
}

fun isLyrics(tag: String) = tag.startsWith("LYRICS") || tag.startsWith("UNSYNCED")

/** How many bits each FLAC sample has, which TagLib doesn't tell. Null for anything else. */
fun flacBits(file: File): Int? {
    if (!file.extension.equals("flac", ignoreCase = true)) return null
    return try {
        DataInputStream(file.inputStream().buffered()).use { input ->
            // "fLaC", then the stream info block: a 4 byte header, 12 bytes in, then the numbers.
            if (input.readInt() != 0x664C6143) return null
            input.skipBytes(4 + 10)
            val numbers = input.readInt()
            // 20 bits of sample rate, 3 of channels, 5 of sample size minus one, 4 of something else.
            (numbers shr 4 and 0x1F) + 1
        }
    } catch (e: IOException) {
        null
    }
}

/** Reads one file. A file whose tags can't be read still shows up, under its file name. */
fun readSong(file: File, size: Long, modified: Long, reader: TagReader, saveCover: (File, ByteArray?) -> String?): Song {
    val read = try {
        reader.read(file)
    } catch (e: Exception) {
        Log.w("Crate", "Could not read the tags of a file", e)
        FileTags()
    }

    fun text(vararg names: String): String? = names.firstNotNullOfOrNull { name ->
        read.tags[name]?.map(String::trim)?.filter(String::isNotEmpty)?.distinct()
            ?.takeIf { it.isNotEmpty() }?.joinToString(", ")
    }
    // Numbers are often written as "3/12".
    fun number(name: String, part: Int = 0): Int? =
        text(name)?.split('/')?.getOrNull(part)?.trim()?.toIntOrNull()?.takeIf { it > 0 }

    return Song(
        path = file.path,
        size = size,
        modified = modified,
        title = text("TITLE") ?: file.nameWithoutExtension,
        artist = text("ARTIST"),
        album = text("ALBUM"),
        albumArtist = text("ALBUMARTIST", "ALBUM ARTIST"),
        disc = number("DISCNUMBER"),
        track = number("TRACKNUMBER"),
        trackTotal = number("TRACKTOTAL") ?: number("TOTALTRACKS") ?: number("TRACKNUMBER", 1),
        year = text("DATE", "YEAR")?.let { Regex("\\d{4}").find(it) }?.value?.toInt(),
        durationMs = read.durationMs,
        bitrate = read.bitrate,
        sampleRate = read.sampleRate,
        cover = saveCover(file, read.picture),
    )
}
