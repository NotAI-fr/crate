package app.crate.player.library

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import java.io.File
import java.io.IOException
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

    private fun folderPicture(folder: File): File? {
        for (name in folderPictureNames) {
            for (spelling in listOf(name, name.replaceFirstChar(Char::uppercase))) {
                File(folder, spelling).takeIf(File::isFile)?.let { return it }
            }
        }
        return null
    }

    private fun save(picture: ByteArray): String? {
        val key = MessageDigest.getInstance("MD5").digest(picture).joinToString("") { "%02x".format(it) }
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
        val shortest = minOf(options.outWidth, options.outHeight)
        if (shortest <= 0) return null
        options.inJustDecodeBounds = false
        options.inSampleSize = Integer.highestOneBit((shortest / largeSize).coerceAtLeast(1))
        return BitmapFactory.decodeByteArray(picture, 0, picture.size, options)
    }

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

    fun deleteExcept(used: Set<String>) {
        directory.listFiles().orEmpty().filter { it.name.substringBeforeLast('-') !in used }.forEach(File::delete)
    }

    private companion object {
        const val SMALL = 160
    }
}
