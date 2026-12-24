package app.crate.player.library

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.util.Log
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.security.MessageDigest

/**
 * Saves every cover once in two small sizes, however many songs share it, so lists never have to
 * open the music files or shrink big pictures.
 */
class Covers(
    private val directory: File,
    /** How wide the bigger one is. */
    val largeSize: Int = 720,
) {
    private val folderPictureNames = listOf("cover", "folder", "front", "album")
        .flatMap { name -> listOf("jpg", "jpeg", "png", "webp").map { "$name.$it" } }

    /** Whether a file with this [name] can be the cover of the songs next to it. */
    fun isFolderPicture(name: String) = name.lowercase() in folderPictureNames

    fun small(key: String) = File(directory, "$key-s.jpg")

    fun large(key: String) = File(directory, "$key-l.jpg")

    /** Saves the picture from inside [song], or else one lying in its folder. Returns its key. */
    fun save(song: File, embedded: ByteArray?): String? =
        embedded?.let(::save) ?: folderPicture(song.parentFile!!)?.let { picture ->
            try {
                save(picture.readBytes())
            } catch (e: IOException) {
                Log.w("Crate", "Could not read a folder picture", e)
                null
            }
        }

    /** Saves a picture of an artist, which stays until [deleteArtistsExcept]. Null when it isn't a picture. */
    fun saveArtist(picture: ByteArray): String? = save(picture, ARTIST, ::decodeUpright)

    private fun folderPicture(folder: File): File? {
        for (name in folderPictureNames) {
            for (spelling in listOf(name, name.replaceFirstChar(Char::uppercase))) {
                File(folder, spelling).takeIf(File::isFile)?.let { return it }
            }
        }
        return null
    }

    private fun save(picture: ByteArray, prefix: String = "", decode: (ByteArray) -> Bitmap? = ::decode): String? {
        val key = prefix + MessageDigest.getInstance("MD5").digest(picture).joinToString("") { "%02x".format(it) }
        synchronized(this) {
            if (small(key).exists()) return key
            val large = decode(picture) ?: return null
            directory.mkdirs()
            write(scale(large, largeSize), large(key))
            // Last, because its presence means both are there.
            write(scale(large, SMALL), small(key))
        }
        return key
    }

    /** Decodes at reduced size, so a huge cover doesn't fill the phone's memory. */
    private fun decode(picture: ByteArray): Bitmap? {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(picture, 0, picture.size, options)
        if (minOf(options.outWidth, options.outHeight) <= 0) return null
        options.inJustDecodeBounds = false
        options.inSampleSize = reduction(options.outWidth, options.outHeight)
        return BitmapFactory.decodeByteArray(picture, 0, picture.size, options)
    }

    /** The same for photos, which can say that they have to be turned. */
    private fun decodeUpright(picture: ByteArray): Bitmap? = try {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(picture))) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.setTargetSampleSize(reduction(info.size.width, info.size.height))
        }
    } catch (e: IOException) {
        Log.w("Crate", "Not a picture that can be shown", e)
        null
    }

    private fun reduction(width: Int, height: Int) = Integer.highestOneBit((minOf(width, height) / largeSize).coerceAtLeast(1))

    /** Cuts out the middle square and shrinks it. Never enlarges. */
    private fun scale(picture: Bitmap, size: Int): Bitmap {
        val side = minOf(picture.width, picture.height)
        val square = Bitmap.createBitmap(picture, (picture.width - side) / 2, (picture.height - side) / 2, side, side)
        return if (side <= size) square else Bitmap.createScaledBitmap(square, size, size, true)
    }

    private fun write(picture: Bitmap, file: File) {
        val unfinished = File(directory, "${file.name}.tmp")
        unfinished.outputStream().use { picture.compress(Bitmap.CompressFormat.JPEG, 88, it) }
        unfinished.renameTo(file)
    }

    /** Pictures of artists stay. */
    fun deleteExcept(used: Set<String>) = delete { !it.startsWith(ARTIST) && it !in used }

    fun deleteArtistsExcept(used: Set<String>) = delete { it.startsWith(ARTIST) && it !in used }

    private fun delete(which: (key: String) -> Boolean) {
        directory.listFiles().orEmpty().filter { which(it.name.substringBeforeLast('-')) }.forEach(File::delete)
    }

    private companion object {
        const val SMALL = 160
        const val ARTIST = "artist-"
    }
}
