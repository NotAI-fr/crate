package app.crate.player.playback

import android.content.Context
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.Duration
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class)
class EarTest {
    @get:Rule
    val temp = TemporaryFolder()

    /** Notes over a steady beat with some hiss, so that it nearly repeats, as music does. */
    private fun music(seconds: Int, rate: Int = RATE): FloatArray {
        val random = Random(7)
        val notes = List(seconds * 4 + 1) { 110 * Math.pow(2.0, random.nextInt(36) / 12.0) }
        return FloatArray(seconds * rate) {
            val t = it / rate.toDouble()
            val beat = sin(2 * PI * 60 * t) * Math.exp(-(t % 0.5) * 12)
            (0.3 * beat + 0.2 * sin(2 * PI * notes[(t * 4).toInt()] * t) + 0.02 * random.nextDouble(-1.0, 1.0)).toFloat()
        }
    }

    private fun FloatArray.recording(fromMs: Int, toMs: Int, startUs: Long) =
        Recording(copyOfRange(fromMs * RATE / 1000, toMs * RATE / 1000), RATE.toDouble(), startUs)

    @Test
    fun theSameSoundIsFoundInAnotherPlace() {
        val song = music(20)
        // Its clock says 700 ms more than it should, like after a jump in an MP3.
        val main = song.recording(2000, 12_000, startUs = 5_000_000)
        val tail = song.recording(9000, 11_000, startUs = 9_700_000)
        val offset = offsetBetween(main, tail, expectedUs = 3_000_000)!!
        assertEquals(2300.0, offset / 1000.0, 1.0)
    }

    @Test
    fun silenceAndOtherSoundAreNotRecognised() {
        val song = music(20)
        val main = song.recording(0, 10_000, startUs = 0)
        assertNull(offsetBetween(main, FloatArray(20_000).let { Recording(it, RATE.toDouble(), 5_000_000) }, 0))
        assertNull(offsetBetween(main, song.recording(14_000, 16_000, startUs = 5_000_000), 0))
        // Sound after silence is.
        val quiet = song.copyOf().also { it.fill(0f, 5 * RATE, 7 * RATE) }
        assertNotNull(offsetBetween(quiet.recording(0, 10_000, 0), quiet.recording(5000, 9000, 5_000_000), 0))
    }

    @Test
    fun whatAPlayerPlaysIsHeard() {
        val song = music(8, rate = 44_100)
        // The second file lacks the first 400 ms, so that it is that much off.
        val offsets = listOf(0, 400).map { cut ->
            val ear = Ear()
            val file = wav(song.copyOfRange(cut * 441 / 10, song.size))
            val player = ExoPlayer.Builder(ApplicationProvider.getApplicationContext<Context>(), ear.renderers(ApplicationProvider.getApplicationContext())).build()
            player.setMediaItem(MediaItem.fromUri(file.toURI().toString()), if (cut == 0) 0L else 1000L)
            player.prepare()
            player.play()
            // The player's clock stands still unless the test moves it.
            val end = System.nanoTime() + 20_000_000_000
            while (player.playerError == null && !(ear.recording().samples.size > 3 * RATE && ear.hearing() != null)) {
                assertTrue("Nothing heard", System.nanoTime() < end)
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(10))
                Thread.sleep(1)
            }
            assertNull(player.playerError)
            ear.recording().also { player.release() }
        }
        val offset = offsetBetween(offsets[0], offsets[1], expectedUs = 0)!!
        assertTrue("$offset", abs(offset - 400_000) < 1000)
    }

    private fun wav(samples: FloatArray): File {
        val data = ByteBuffer.allocate(44 + samples.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        data.put("RIFF".toByteArray()).putInt(36 + samples.size * 4).put("WAVEfmt ".toByteArray())
        data.putInt(16).putShort(1).putShort(2).putInt(44_100).putInt(44_100 * 4).putShort(4).putShort(16)
        data.put("data".toByteArray()).putInt(samples.size * 4)
        for (sample in samples) repeat(2) { data.putShort((sample * 32_000).toInt().toShort()) }
        return temp.newFile().apply { writeBytes(data.array()) }
    }

    private companion object {
        const val RATE = 11_025
    }
}
