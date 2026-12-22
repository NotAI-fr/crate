package app.crate.player.playback

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.BitmapLoader
import androidx.media3.common.util.UnstableApi
import app.crate.player.library.Covers
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.ListeningExecutorService
import com.google.common.util.concurrent.MoreExecutors
import java.io.IOException
import java.util.concurrent.Executors

private const val COVER = "app.crate.player.COVER"

/**
 * Notes which cover belongs to a song. It isn't given as an artwork address, because Android passes
 * that on to the lock screen, which then tries in vain to open a file only Crate can read.
 */
fun MediaMetadata.Builder.setCover(key: String?): MediaMetadata.Builder =
    setExtras(key?.let { Bundle().apply { putString(COVER, it) } })

/**
 * Gives the notification and lock screen the cover picture itself. It is made ready for them here in the
 * background: at most [limit] wide and shareable. Otherwise that happens during every change of song, on
 * the thread that also has to keep the screen moving.
 */
@OptIn(UnstableApi::class)
class CoverBitmaps(
    private val covers: Covers,
    private val limit: Int,
    private val executor: ListeningExecutorService =
        MoreExecutors.listeningDecorator(Executors.newSingleThreadExecutor()),
) : BitmapLoader {
    // The notification and the lock screen ask for the same cover, often several times.
    private var lastKey: String? = null
    private var last: ListenableFuture<Bitmap>? = null

    override fun loadBitmapFromMetadata(metadata: MediaMetadata): ListenableFuture<Bitmap>? {
        val key = metadata.extras?.getString(COVER) ?: return null
        last?.takeIf { key == lastKey }?.let { return it }
        return executor.submit<Bitmap> {
            val cover = BitmapFactory.decodeFile(covers.large(key).path) ?: throw IOException("Can't read cover $key")
            val fitting = if (cover.width <= limit) cover else Bitmap.createScaledBitmap(cover, limit, limit, true)
            fitting.asShared()
        }.also {
            lastKey = key
            last = it
        }
    }

    fun release() = executor.shutdown()

    // Songs only ever name their cover as above.
    override fun supportsMimeType(mimeType: String) = false

    override fun decodeBitmap(data: ByteArray): ListenableFuture<Bitmap> =
        Futures.immediateFailedFuture(UnsupportedOperationException())

    override fun loadBitmap(uri: Uri): ListenableFuture<Bitmap> =
        Futures.immediateFailedFuture(UnsupportedOperationException())
}
