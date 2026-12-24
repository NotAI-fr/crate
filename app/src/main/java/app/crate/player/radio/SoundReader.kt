package app.crate.player.radio

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.nio.ByteBuffer
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.ensureActive

/** Turns the sound of a song into numbers. Songs that sound alike get numbers that are close together. */
fun interface SoundReader {
    /** Takes seconds. Throws an [IOException] when the file can't be read or has too little in it. */
    suspend fun read(file: File): FloatArray
}

/** Which version of bliss made the numbers. Raise it with the version, because they can't be compared with others. */
const val MEASURED_BY = 14

/** The part that is written in Rust, see the folder `native`. */
internal object SoundMeter {
    /** False on a processor that it wasn't built for. */
    val works: Boolean = try {
        System.loadLibrary("crate_sound")
        true
    } catch (e: UnsatisfiedLinkError) {
        false
    }

    /** Returns 0 when it can't work with such sound. */
    @JvmStatic
    external fun start(rate: Int, channels: Int): Long

    @JvmStatic
    external fun add(measuring: Long, buffer: ByteBuffer, offset: Int, size: Int, floats: Boolean): Boolean

    /** Null when there was too little to measure. [measuring] is over after this. */
    @JvmStatic
    external fun finish(measuring: Long): FloatArray?

    @JvmStatic
    external fun cancel(measuring: Long)
}

/** Lets Android decode the file, so whatever Crate can play can be measured too. */
object DecodedSound : SoundReader {
    override suspend fun read(file: File): FloatArray {
        val extractor = MediaExtractor()
        try {
            FileInputStream(file).use { extractor.setDataSource(it.fd) }
            val track = (0 until extractor.trackCount).firstOrNull { extractor.mimeOf(it).startsWith("audio/") }
                ?: throw IOException("No sound in it")
            extractor.selectTrack(track)
            val codec = MediaCodec.createDecoderByType(extractor.mimeOf(track))
            try {
                codec.configure(extractor.getTrackFormat(track), null, null, 0)
                codec.start()
                return measure(extractor, codec)
            } finally {
                codec.release()
            }
        } catch (e: IllegalStateException) {
            // What a decoder throws at damaged files. A cancelled coroutine is one of these too.
            coroutineContext.ensureActive()
            throw IOException(e)
        } catch (e: IllegalArgumentException) {
            throw IOException(e)
        } finally {
            extractor.release()
        }
    }

    private fun MediaExtractor.mimeOf(track: Int) = getTrackFormat(track).getString(MediaFormat.KEY_MIME).orEmpty()

    private suspend fun measure(extractor: MediaExtractor, codec: MediaCodec): FloatArray {
        val info = MediaCodec.BufferInfo()
        var sound: Sound? = null
        var measuring = 0L
        var allIn = false
        var idle = 0
        try {
            while (true) {
                coroutineContext.ensureActive()
                if (!allIn) {
                    val index = codec.dequeueInputBuffer(0)
                    if (index >= 0) {
                        val size = extractor.readSampleData(codec.getInputBuffer(index)!!, 0)
                        allIn = size < 0 || extractor.sampleTime > LONGEST_US
                        codec.queueInputBuffer(
                            index, 0, if (allIn) 0 else size, extractor.sampleTime.coerceAtLeast(0),
                            if (allIn) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0,
                        )
                        extractor.advance()
                    }
                }
                val index = codec.dequeueOutputBuffer(info, WAIT_US)
                if (index < 0) {
                    if (index == MediaCodec.INFO_TRY_AGAIN_LATER && ++idle > GIVE_UP) throw IOException("The decoder got stuck")
                    continue
                }
                idle = 0
                if (info.size > 0) {
                    val now = Sound(codec.getOutputFormat(index))
                    if (sound == null) {
                        sound = now
                        measuring = SoundMeter.start(now.rate, now.channels)
                        if (measuring == 0L) throw IOException("Can't measure $now")
                    }
                    if (now != sound) throw IOException("It changes from $sound to $now")
                    if (!SoundMeter.add(measuring, codec.getOutputBuffer(index)!!, info.offset, info.size, now.floats)) {
                        throw IOException("Measuring failed")
                    }
                }
                codec.releaseOutputBuffer(index, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
            }
            if (sound == null) throw IOException("Nothing came out")
            return SoundMeter.finish(measuring.also { measuring = 0 }) ?: throw IOException("Too short")
        } finally {
            if (measuring != 0L) SoundMeter.cancel(measuring)
        }
    }

    private data class Sound(val rate: Int, val channels: Int, val floats: Boolean) {
        constructor(format: MediaFormat) : this(
            format.getInteger(MediaFormat.KEY_SAMPLE_RATE),
            format.getInteger(MediaFormat.KEY_CHANNEL_COUNT),
            // The only two that a decoder gives without being asked for another.
            format.getInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT) == AudioFormat.ENCODING_PCM_FLOAT,
        )
    }

    /** The first ten minutes say enough about an hour-long mix. */
    private const val LONGEST_US = 10 * 60 * 1_000_000L
    private const val WAIT_US = 10_000L

    /** Ten seconds without anything. */
    private const val GIVE_UP = 1000
}
