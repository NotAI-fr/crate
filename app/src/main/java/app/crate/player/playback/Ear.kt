package app.crate.player.playback

import android.content.Context
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.AudioProcessor.StreamMetadata
import androidx.media3.common.audio.AudioProcessor.UnhandledAudioFormatException
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.RenderersFactory
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** A stretch of sound in mono, coarse but good enough to recognise. [startUs] is on the clock of its player. */
class Recording(val samples: FloatArray, val rate: Double, val startUs: Long)

/**
 * Listens along with one player: remembers its latest sound, and knows which part of it is being heard.
 *
 * Both are on the player's inner clock. That is exact about the sound, while the position in the song that
 * the player gives can be up to a second off after a jump in an MP3.
 */
@OptIn(UnstableApi::class)
class Ear {
    private val latest = FloatArray(KEPT_SECONDS * RATE * 2)
    private var count = 0L
    private var rate = RATE.toDouble()
    private var startUs = 0L

    /** The time of the sound that is on its way to [Tap]. Only used by the player's own thread. */
    private var comingUs = 0L

    /** When the player last said what is heard, and what that was. */
    private var heardUs = C.TIME_UNSET
    private var heardAtNs = 0L

    /** Changes with every new stretch of sound. */
    var stretch = 0
        @Synchronized get
        private set

    /** What is heard right now. Null when it isn't known, or nothing is playing. */
    @Synchronized
    fun hearing(): Long? {
        val agoUs = (SystemClock.elapsedRealtimeNanos() - heardAtNs) / 1000
        return if (heardUs == C.TIME_UNSET || agoUs > STALE_US) null else heardUs + agoUs
    }

    /** The latest sound sent to the speaker, part of which may still have to be heard. */
    @Synchronized
    fun recording(): Recording {
        val size = minOf(count, latest.size.toLong()).toInt()
        val first = count - size
        val samples = FloatArray(size) { latest[((first + it) % latest.size).toInt()] }
        return Recording(samples, rate, startUs + (first * 1_000_000 / rate).toLong())
    }

    @Synchronized
    fun forget() {
        count = 0
        heardUs = C.TIME_UNSET
        stretch++
    }

    @Synchronized
    private fun begin(newRate: Double) {
        count = 0
        rate = newRate
        startUs = comingUs
        stretch++
    }

    @Synchronized
    private fun add(sample: Float) {
        latest[(count++ % latest.size).toInt()] = sample
    }

    @Synchronized
    private fun heard(us: Long) {
        heardUs = us
        heardAtNs = SystemClock.elapsedRealtimeNanos()
    }

    /** What the player needs to be listened to. The sound then goes through [last]. */
    fun renderers(context: Context, vararg last: AudioProcessor): RenderersFactory = object : DefaultRenderersFactory(context) {
        override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioOutputPlaybackParams: Boolean): AudioSink =
            Clock(
                DefaultAudioSink.Builder(context)
                    .setEnableFloatOutput(enableFloatOutput)
                    .setEnableAudioOutputPlaybackParameters(enableAudioOutputPlaybackParams)
                    .setAudioProcessors(arrayOf(Tap(), *last))
                    .build(),
            )
    }

    private inner class Clock(sink: AudioSink) : ForwardingAudioSink(sink) {
        override fun handleBuffer(buffer: ByteBuffer, presentationTimeUs: Long, encodedAccessUnitCount: Int): Boolean {
            comingUs = presentationTimeUs
            return super.handleBuffer(buffer, presentationTimeUs, encodedAccessUnitCount)
        }

        override fun getCurrentPositionUs(sourceEnded: Boolean): Long =
            super.getCurrentPositionUs(sourceEnded).also { if (it != AudioSink.CURRENT_POSITION_NOT_SET) heard(it) }
    }

    /** Passes the sound on as it is. */
    private inner class Tap : BaseAudioProcessor() {
        private var beginning = true
        private var together = 1
        private var sum = 0f
        private var summed = 0

        override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
            if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) throw UnhandledAudioFormatException(inputAudioFormat)
            return inputAudioFormat
        }

        override fun onFlush(streamMetadata: StreamMetadata) {
            beginning = true
        }

        override fun queueInput(inputBuffer: ByteBuffer) {
            if (!inputBuffer.hasRemaining()) return
            val channels = inputAudioFormat.channelCount
            if (beginning) {
                beginning = false
                together = (inputAudioFormat.sampleRate / RATE.toFloat()).roundToInt().coerceAtLeast(1)
                sum = 0f
                summed = 0
                begin(inputAudioFormat.sampleRate / together.toDouble())
            }
            val frames = inputBuffer.remaining() / inputAudioFormat.bytesPerFrame
            var at = inputBuffer.position()
            repeat(frames) {
                repeat(channels) {
                    sum += inputBuffer.getShort(at)
                    at += 2
                }
                if (++summed == together) {
                    add(sum / (Short.MAX_VALUE * channels * together))
                    sum = 0f
                    summed = 0
                }
            }
            replaceOutputBuffer(inputBuffer.remaining()).put(inputBuffer).flip()
        }
    }

    private companion object {
        /** About how many samples a second are kept. Enough for a millisecond. */
        const val RATE = 11_025
        const val KEPT_SECONDS = 10
        const val STALE_US = 300_000L
    }
}

/**
 * Finds the sound of [other] in [one], and returns how much later the clock of [one] is there, in µs.
 * Null when it can't be found, such as in silence. [expectedUs] is about what it should be.
 */
fun offsetBetween(one: Recording, other: Recording, expectedUs: Long): Long? {
    if (abs(one.rate - other.rate) > 0.5) return null
    val rate = one.rate
    val length = (WINDOW_SECONDS * rate).toInt()
    // The very first sound after a jump may not be decoded right yet.
    var from = (SKIPPED_SECONDS * rate).toInt()
    val coarseOne = one.samples.coarser()
    while (from + length <= other.samples.size) {
        val window = other.samples.copyOfRange(from, from + length)
        val windowUs = other.startUs + (from * 1_000_000L / rate).toLong()
        val expected = ((windowUs + expectedUs - one.startUs) * rate / 1_000_000).toInt()
        val reach = (REACH_SECONDS * rate).toInt()
        val rough = find(window.coarser(), coarseOne, (expected - reach) / COARSER, (expected + reach) / COARSER, expected / COARSER)
        if (rough != null) {
            val near = rough.first * COARSER
            val exact = find(window, one.samples, near - 2 * COARSER, near + 2 * COARSER, near)
            if (exact != null && exact.second >= ALIKE) {
                return one.startUs + (exact.first * 1_000_000L / rate).toLong() - windowUs
            }
        }
        from += length
    }
    return null
}

/** Where in [sound] the [window] fits best, and how well, up to 1. When it repeats, the one near [expected]. */
private fun find(window: FloatArray, sound: FloatArray, from: Int, to: Int, expected: Int): Pair<Int, Float>? {
    val first = from.coerceAtLeast(0)
    val last = to.coerceAtMost(sound.size - window.size)
    if (first > last) return null
    val windowEnergy = window.sumOf { (it * it).toDouble() }
    if (windowEnergy / window.size < SILENCE * SILENCE) return null
    var energy = 0.0
    for (i in window.indices) energy += sound[first + i] * sound[first + i]
    var best: Pair<Int, Float>? = null
    var bestScore = 0.0
    for (at in first..last) {
        if (at > first) {
            energy += sound[at + window.size - 1] * sound[at + window.size - 1] - sound[at - 1] * sound[at - 1]
        }
        if (energy / window.size < SILENCE * SILENCE) continue
        var product = 0f
        for (i in window.indices) product += window[i] * sound[at + i]
        val alike = product / sqrt(energy * windowEnergy)
        val score = alike - 0.02 * abs(at - expected) / (last - first + 1)
        if (score > bestScore) {
            bestScore = score
            best = at to alike.toFloat()
        }
    }
    return best
}

private fun FloatArray.coarser() = FloatArray(size / COARSER) { i ->
    var sum = 0f
    for (j in 0 until COARSER) sum += this[i * COARSER + j]
    sum / COARSER
}

private const val COARSER = 4
private const val WINDOW_SECONDS = 0.7
private const val SKIPPED_SECONDS = 0.1
private const val REACH_SECONDS = 3.0
private const val SILENCE = 0.001
private const val ALIKE = 0.9f
