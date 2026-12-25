package app.crate.player.radio

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import kotlin.coroutines.coroutineContext
import kotlin.math.max
import kotlin.math.min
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

/** The part of [StyleReader] that is written in Rust. Only for when [SoundMeter] works. */
internal object StyleMeter {
    /** Returns 0 when it can't work with such sound. */
    @JvmStatic
    external fun start(model: ByteBuffer, size: Int, rate: Int, channels: Int): Long

    /** Returns 1 when the part needs more, 0 when it is complete and -1 when it failed. */
    @JvmStatic
    external fun add(styling: Long, buffer: ByteBuffer, offset: Int, size: Int, floats: Boolean): Int

    /** Takes a moment. A part that wasn't complete doesn't count. */
    @JvmStatic
    external fun endPart(styling: Long): Boolean

    /** Null when no part was complete. [styling] is over after this. */
    @JvmStatic
    external fun finish(styling: Long): FloatArray?

    @JvmStatic
    external fun cancel(styling: Long)
}

/** Listens to the whole song. */
object DecodedSound : SoundReader {
    override suspend fun read(file: File): FloatArray = decoding(file) {
        var measuring = 0L
        try {
            play(until = LONGEST_US) { sound, buffer, info ->
                if (measuring == 0L) measuring = SoundMeter.start(sound.rate, sound.channels)
                if (measuring == 0L) throw IOException("Can't measure $sound")
                if (!SoundMeter.add(measuring, buffer, info.offset, info.size, sound.floats)) throw IOException("Measuring failed")
                true
            }
            if (measuring == 0L) throw IOException("Nothing came out")
            SoundMeter.finish(measuring.also { measuring = 0 }) ?: throw IOException("Too short")
        } finally {
            if (measuring != 0L) SoundMeter.cancel(measuring)
        }
    }
}

/** Which models made the numbers of [StyleReader], like [MEASURED_BY]. */
const val STYLED_BY = 1002

/**
 * Listens to a few parts all over the song, and tells what kind of music it is.
 *
 * @param open gives the models, `style.bin`.
 */
class StyleReader(open: () -> InputStream) : SoundReader {
    private val model by lazy {
        val bytes = open().use { it.readBytes() }
        ByteBuffer.allocateDirect(bytes.size).apply { put(bytes) }
    }

    override suspend fun read(file: File): FloatArray = decoding(file) {
        val length = min(durationUs ?: throw IOException("It doesn't say how long it is"), LONGEST_US)
        var styling = 0L
        try {
            for (part in 0 until PARTS) {
                val first = length * 0.05
                val last = length * 0.95 - PART_US
                jumpTo((first + (last - first) * part / (PARTS - 1)).toLong().coerceIn(0, max(0, length - PART_US)))
                play { sound, buffer, info ->
                    if (styling == 0L) styling = StyleMeter.start(model, model.capacity(), sound.rate, sound.channels)
                    if (styling == 0L) throw IOException("Can't work with $sound")
                    val more = StyleMeter.add(styling, buffer, info.offset, info.size, sound.floats)
                    if (more < 0) throw IOException("Listening failed")
                    more == 1
                }
                if (styling != 0L && !StyleMeter.endPart(styling)) throw IOException("The model failed")
            }
            if (styling == 0L) throw IOException("Nothing came out")
            StyleMeter.finish(styling.also { styling = 0 }) ?: throw IOException("Too short")
        } finally {
            if (styling != 0L) StyleMeter.cancel(styling)
        }
    }

    private companion object {
        const val PARTS = 8
        const val PART_US = 10_000_000L
    }
}

/** The first ten minutes say enough about an hour-long mix. */
private const val LONGEST_US = 10 * 60 * 1_000_000L

private fun MediaExtractor.mimeOf(track: Int) = getTrackFormat(track).getString(MediaFormat.KEY_MIME).orEmpty()

/** Lets Android decode the file, so whatever Crate can play can be read too. */
private suspend fun <T> decoding(file: File, read: suspend Decoding.() -> T): T {
    val extractor = MediaExtractor()
    try {
        FileInputStream(file).use { extractor.setDataSource(it.fd) }
        val track = (0 until extractor.trackCount).firstOrNull { extractor.mimeOf(it).startsWith("audio/") }
            ?: throw IOException("No sound in it")
        extractor.selectTrack(track)
        val codec = MediaCodec.createDecoderByType(extractor.mimeOf(track))
        try {
            val format = extractor.getTrackFormat(track)
            codec.configure(format, null, null, 0)
            codec.start()
            val length = if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) else 0
            return Decoding(extractor, codec, length.takeIf { it > 0 }).read()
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

private data class Sound(val rate: Int, val channels: Int, val floats: Boolean) {
    constructor(format: MediaFormat) : this(
        format.getInteger(MediaFormat.KEY_SAMPLE_RATE),
        format.getInteger(MediaFormat.KEY_CHANNEL_COUNT),
        // The only two that a decoder gives without being asked for another.
        format.getInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT) == AudioFormat.ENCODING_PCM_FLOAT,
    )
}

private class Decoding(private val extractor: MediaExtractor, private val codec: MediaCodec, val durationUs: Long?) {
    private val info = MediaCodec.BufferInfo()
    private var sound: Sound? = null

    fun jumpTo(timeUs: Long) {
        extractor.seekTo(timeUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
        codec.flush()
    }

    /** Hands over what comes next, up to the end of the song or [until], or for as long as [take] returns true. */
    suspend fun play(until: Long = Long.MAX_VALUE, take: (Sound, ByteBuffer, MediaCodec.BufferInfo) -> Boolean) {
        var allIn = false
        var idle = 0
        while (true) {
            coroutineContext.ensureActive()
            if (!allIn) {
                val index = codec.dequeueInputBuffer(0)
                if (index >= 0) {
                    val size = extractor.readSampleData(codec.getInputBuffer(index)!!, 0)
                    allIn = size < 0 || extractor.sampleTime > until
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
            var more = true
            if (info.size > 0) {
                val now = Sound(codec.getOutputFormat(index))
                if (now != (sound ?: now)) throw IOException("It changes from $sound to $now")
                sound = now
                more = take(now, codec.getOutputBuffer(index)!!, info)
            }
            codec.releaseOutputBuffer(index, false)
            if (!more || info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
        }
    }

    private companion object {
        const val WAIT_US = 10_000L

        /** Ten seconds without anything. */
        const val GIVE_UP = 1000
    }
}
