package app.crate.player.playback

import android.app.Application
import android.graphics.Bitmap
import androidx.media3.common.MediaMetadata
import app.crate.player.library.Covers
import java.io.ByteArrayOutputStream
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class CoverBitmapsTest {
    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun handsOverThePictureWithoutNamingAPrivateFile() {
        val covers = Covers(File(temp.root, "covers"))
        val picture = ByteArrayOutputStream().also {
            Bitmap.createBitmap(900, 900, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it)
        }.toByteArray()
        val metadata = MediaMetadata.Builder().setCover(covers.save(File(temp.root, "song.mp3"), picture)).build()
        val loader = CoverBitmaps(covers, limit = 640)

        val loaded = loader.loadBitmapFromMetadata(metadata)!!

        assertEquals(640, loaded.get().width)
        // Android can pass it on as it is, without copying it again.
        assertSame(loaded.get(), loaded.get().asShared())
        assertNull(metadata.artworkUri)
        assertSame(loaded, loader.loadBitmapFromMetadata(metadata))
        assertNull(loader.loadBitmapFromMetadata(MediaMetadata.Builder().setCover(null).build()))
        loader.release()
    }
}
