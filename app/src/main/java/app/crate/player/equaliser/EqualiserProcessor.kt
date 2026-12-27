package app.crate.player.equaliser

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.AudioProcessor.StreamMetadata
import androidx.media3.common.audio.AudioProcessor.UnhandledAudioFormatException
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Makes the sound of one player follow a curve. Changes glide in, because jumps would click. Without a curve the
 * sound passes through exactly as it was. Except for making it, only used by the player's own thread.
 */
@OptIn(UnstableApi::class)
class EqualiserProcessor(
    /** The curve to follow now. Another object when it has changed, null for none. */
    private val wanted: () -> Curve?,
) : BaseAudioProcessor() {
    private var bank: FilterBank? = null
    private var curve: Curve? = null
    private var starting = true

    private var gains = DoubleArray(0)
    private var goals = DoubleArray(0)
    private var volume = 0.0
    private var volumeGoal = 0.0

    /** How many more blocks it takes to reach the goals. */
    private var stepsLeft = 0
    private var filters = emptyArray<Running?>()

    /** What each filter remembers of each channel: two numbers. */
    private var memory = DoubleArray(0)
    private val block = DoubleArray(BLOCK)

    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) throw UnhandledAudioFormatException(inputAudioFormat)
        return inputAudioFormat
    }

    override fun onFlush(streamMetadata: StreamMetadata) {
        starting = true
    }

    private fun start() {
        starting = false
        val now = bank?.takeIf { it.rate == inputAudioFormat.sampleRate } ?: FilterBank(inputAudioFormat.sampleRate).also { bank = it }
        memory = DoubleArray(now.size * inputAudioFormat.channelCount * 2)
        gains = DoubleArray(now.size)
        filters = arrayOfNulls(now.size)
        volume = 0.0
        curve = null
        aimFor(wanted())
        // Nothing was heard yet that this could jump away from.
        if (stepsLeft > 0) {
            stepsLeft = 1
            step()
        }
    }

    private fun aimFor(new: Curve?) {
        if (new === curve) return
        curve = new
        val bank = bank!!
        goals = if (new == null) DoubleArray(bank.size) else bank.follow(new)
        volumeGoal = if (new?.avoidDistortion == true) -bank.result(goals).max().coerceAtLeast(0.0) else 0.0
        stepsLeft = STEPS
    }

    private fun step() {
        val channels = inputAudioFormat.channelCount
        volume += (volumeGoal - volume) / stepsLeft
        for (band in gains.indices) {
            gains[band] += (goals[band] - gains[band]) / stepsLeft
            // One that does nothing is left out, and forgets what it heard: that is old by the time it's back.
            filters[band] = if (abs(gains[band]) < 0.005) null else bank!!.running(band, gains[band])
            if (filters[band] == null) memory.fill(0.0, band * channels * 2, (band + 1) * channels * 2)
        }
        stepsLeft--
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        if (!inputBuffer.hasRemaining()) return
        if (starting) start()
        aimFor(wanted())
        val output = replaceOutputBuffer(inputBuffer.remaining())
        if (stepsLeft == 0 && volume == 0.0 && filters.all { it == null }) {
            output.put(inputBuffer).flip()
            return
        }
        val channels = inputAudioFormat.channelCount
        val frameBytes = inputAudioFormat.bytesPerFrame
        val end = inputBuffer.limit()
        var from = inputBuffer.position()
        var to = output.position()
        while (from < end) {
            if (stepsLeft > 0) step()
            val frames = minOf((end - from) / frameBytes, if (stepsLeft > 0) STEP_FRAMES else BLOCK)
            val loudness = 10.0.pow(volume / 20)
            for (channel in 0 until channels) {
                for (i in 0 until frames) block[i] = inputBuffer.getShort(from + i * frameBytes + channel * 2) * loudness
                for (band in filters.indices) filters[band]?.let { run(it, (band * channels + channel) * 2, frames) }
                for (i in 0 until frames) {
                    output.putShort(to + i * frameBytes + channel * 2, block[i].roundToInt().coerceIn(-32768, 32767).toShort())
                }
            }
            from += frames * frameBytes
            to += frames * frameBytes
        }
        inputBuffer.position(end)
        output.position(to)
        output.flip()
    }

    private fun run(filter: Running, at: Int, frames: Int) {
        val a1 = filter.a1
        val a2 = filter.a2
        val a3 = filter.a3
        val add = filter.add
        var first = memory[at]
        var second = memory[at + 1]
        for (i in 0 until frames) {
            val x = block[i]
            val rest = x - second
            val band = a1 * first + a2 * rest
            val low = second + a2 * first + a3 * rest
            first = 2 * band - first
            second = 2 * low - second
            block[i] = x + add * band
        }
        // Silence would otherwise leave ever smaller numbers, which are slow to work with.
        memory[at] = if (abs(first) < 1e-12) 0.0 else first
        memory[at + 1] = if (abs(second) < 1e-12) 0.0 else second
    }

    override fun onReset() {
        bank = null
        starting = true
    }

    private companion object {
        const val BLOCK = 512
        const val STEP_FRAMES = 16

        /** With [STEP_FRAMES], about 50 ms. */
        const val STEPS = 140
    }
}
