package app.crate.player.equaliser

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.AudioProcessor.StreamMetadata
import androidx.media3.common.util.UnstableApi
import androidx.test.core.app.ApplicationProvider
import app.crate.player.settings.Settings
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(UnstableApi::class)
@kotlin.OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class)
class EqualiserTest {
    private val flat = builtInPresets.first()
    private val sony = Output(OutputKind.Bluetooth, "Sony WF-C510")
    private val scope = TestScope(UnconfinedTestDispatcher())
    private val saved = ApplicationProvider.getApplicationContext<Context>().getSharedPreferences("equaliser", Context.MODE_PRIVATE)
    private val settings = Settings(saved)
    private val current = MutableStateFlow(Output.speaker)
    private val equaliser = Equaliser(scope.backgroundScope, settings, current) {}

    private fun curveOf(preset: Preset, avoid: Boolean = false) = Curve.of(Tuning(on = true), preset, avoid)

    /** Two channels of one pitch, the second half as loud, as long as [seconds]. */
    private fun tone(hz: Double, rate: Int, loudness: Double = 0.2, seconds: Double = 1.0): ShortArray = ShortArray((rate * seconds).toInt() * 2) {
        (sin(2 * PI * hz * (it / 2) / rate) * loudness * 32767 / (1 + it % 2)).roundToInt().toShort()
    }

    private fun processor(rate: Int, wanted: () -> Curve?) = EqualiserProcessor(wanted).apply {
        configure(AudioFormat(rate, 2, C.ENCODING_PCM_16BIT))
        flush(StreamMetadata.DEFAULT)
    }

    private fun EqualiserProcessor.play(sound: ShortArray): ShortArray {
        val out = ArrayList<Short>()
        for (part in sound.toList().chunked(2 * 1000)) {
            val input = ByteBuffer.allocateDirect(part.size * 2).order(ByteOrder.nativeOrder())
            part.forEach(input::putShort)
            input.flip()
            queueInput(input)
            assertEquals(0, input.remaining())
            val shorts = output.asShortBuffer()
            while (shorts.hasRemaining()) out += shorts.get()
        }
        return out.toShortArray()
    }

    /** In dB, how much louder [after] is than [before] in the second half, for one channel. */
    private fun louder(before: ShortArray, after: ShortArray, channel: Int = 0): Double {
        fun power(sound: ShortArray) = sqrt(sound.indices.filter { it % 2 == channel && it >= sound.size / 2 }.sumOf { sound[it].toDouble() * sound[it] })
        return 20 * log10(power(after) / power(before))
    }

    @Test
    fun soundFollowsTheCurveAtEveryRate() {
        val preset = Preset("Bends", listOf(Point(60.0, -3.0), Point(300.0, 2.0), Point(1500.0, -5.0), Point(6000.0, 3.0), Point(10000.0, -2.0)))
        val curve = curveOf(preset)
        for (rate in listOf(22_050, 44_100, 48_000, 96_000, 192_000)) {
            for (hz in listOf(40.0, 120.0, 300.0, 1000.0, 3000.0, 6000.0)) {
                val sound = tone(hz, rate)
                val heard = processor(rate) { curve }.play(sound)
                assertEquals("$hz Hz at $rate", preset.at(hz), louder(sound, heard), 0.6) // Sharp corners get a little rounder.
                assertEquals(louder(sound, heard, 0), louder(sound, heard, 1), 0.1)
            }
        }
    }

    @Test
    fun everythingPassesUntouchedWithoutACurveAndWithAFlatOne() {
        val sound = tone(1000.0, 44_100)
        assertArrayEquals(sound, processor(44_100) { null }.play(sound))
        assertArrayEquals(sound, processor(44_100) { curveOf(flat) }.play(sound))
    }

    @Test
    fun switchingWhilePlayingGlidesInWithoutAJumpAndGoesAllTheWay() {
        var curve: Curve? = null
        val processor = processor(44_100) { curve }
        val sound = tone(100.0, 44_100)
        processor.play(sound)
        curve = curveOf(builtInPresets.first { it.name == "More bass" })
        val on = processor.play(sound)
        assertEquals(4.6, louder(sound, on), 0.7)
        curve = null
        val off = processor.play(sound)
        assertEquals(0.0, louder(sound, off), 0.01)
        // One sample to the next can't differ more than the loudest it gets, plus a little.
        for (heard in listOf(on, off)) {
            val steepest = (2 until heard.size).maxOf { abs(heard[it] - heard[it - 2]) }
            assertTrue("$steepest", steepest < 0.2 * 32767 * 2 * PI * 100 / 44_100 * 1.9)
        }
    }

    @Test
    fun aBoostDoesntDistortUnlessThatIsAllowed() {
        val loud = tone(60.0, 44_100, loudness = 0.95)
        val preset = builtInPresets.first { it.name == "More bass" }
        val careful = processor(44_100) { curveOf(preset, avoid = true) }.play(loud)
        assertTrue(careful.all { abs(it.toInt()) < 32767 })
        assertEquals(0.0, louder(loud, careful), 0.6)
        val careless = processor(44_100) { curveOf(preset) }.play(loud)
        assertTrue(careless.count { abs(it.toInt()) >= 32767 } > 1000)
    }

    @Test
    fun louderThanNormalStaysClean() {
        fun boosted(curve: Curve?) = EqualiserProcessor({ curve }) { 2f }.apply {
            configure(AudioFormat(44_100, 2, C.ENCODING_PCM_16BIT))
            flush(StreamMetadata.DEFAULT)
        }
        // What fits is simply louder.
        val quiet = tone(1000.0, 44_100, loudness = 0.3)
        assertEquals(6.02, louder(quiet, boosted(null).play(quiet)), 0.01)
        // So is a preset that only turns down.
        val softer = boosted(curveOf(Preset("x", listOf(Point(1000.0, -6.02))))).play(quiet)
        assertEquals(0.0, louder(quiet, softer), 0.05)
        for (hz in listOf(60.0, 1000.0)) {
            val loud = tone(hz, 44_100, loudness = 0.9)
            val heard = boosted(null).play(loud)
            assertTrue(heard.all { abs(it.toInt()) <= 32_000 })
            // Cutting off the tops would leave far more than this of other pitches.
            val rest = besides(hz, 44_100, heard)
            assertTrue("$hz Hz: $rest", rest < 0.03)
        }
    }

    /** How much of the first channel isn't the pitch itself, as a part of the whole, in the second half. */
    private fun besides(hz: Double, rate: Int, heard: ShortArray): Double {
        val left = heard.filterIndexed { i, _ -> i % 2 == 0 }.map { it.toDouble() }
        val part = left.drop(left.size / 2)
        val turn = 2 * PI * hz / rate
        val a = part.indices.sumOf { part[it] * sin(turn * it) } * 2 / part.size
        val b = part.indices.sumOf { part[it] * cos(turn * it) } * 2 / part.size
        val other = part.indices.sumOf { (part[it] - a * sin(turn * it) - b * cos(turn * it)).let { d -> d * d } }
        return sqrt(other / part.sumOf { it * it })
    }

    @Test
    fun turningTheBoostUpAndDownGlidesAndEndsUntouched() {
        var times = 1f
        val processor = EqualiserProcessor({ null }) { times }.apply {
            configure(AudioFormat(44_100, 2, C.ENCODING_PCM_16BIT))
            flush(StreamMetadata.DEFAULT)
        }
        val sound = tone(100.0, 44_100, loudness = 0.8)
        assertArrayEquals(sound, processor.play(sound))
        times = 2.25f
        val up = processor.play(sound)
        times = 1f
        val down = processor.play(sound)
        for (heard in listOf(up, down)) {
            val steepest = (2 until heard.size).maxOf { abs(heard[it] - heard[it - 2]) }
            assertTrue("$steepest", steepest < 0.8 * 32767 * 2 * PI * 100 / 44_100 * 2.4)
        }
        repeat(2) { processor.play(sound) }
        assertArrayEquals(sound, processor.play(sound))
    }

    @Test
    fun readsBothKindsOfFiles() {
        val points = readPreset("Gate", "GraphicEQ: 20 -1.4; 100 0.0; 1000 -2.5; 20000 -3.0\n")!!
        assertEquals(-2.5, points.at(1000.0), 0.0)
        assertEquals(-1.4, points.at(10.0), 0.0)
        assertEquals(-1.25, points.at(sqrt(100.0 * 1000)), 0.001)

        val filters = readPreset(
            "Gate",
            "Preamp: -6.2 dB\r\nFilter 1: ON LSC Fc 105 Hz Gain 6.0 dB Q 0.70\r\nFilter 2: ON PK Fc 2000 Hz Gain -4.0 dB Q 2.00\r\n" +
                "Filter 3: OFF PK Fc 500 Hz Gain 9.0 dB Q 1.00\r\nFilter 4: ON HSC Fc 10000 Hz Gain 3.0 dB Q 0.70",
        )!!
        assertEquals(6.0, filters.at(20.0), 0.3)
        assertEquals(3.0, filters.at(105.0), 0.2)
        assertEquals(0.0, filters.at(600.0), 0.4)
        assertEquals(-4.0, filters.at(2000.0), 0.3)
        assertEquals(1.5, filters.at(10000.0), 0.3)

        for (other in listOf("", "Hello", "GraphicEQ: ", "GraphicEQ: 20 loud; 30 soft", "[00:12.00] A lyric")) assertNull(other, readPreset("x", other))
        assertEquals("Sony C510", presetNameOf("Sony C510 GraphicEQ.txt"))
        assertEquals("Sony C510 - full", presetNameOf("Sony C510 - full.txt"))
    }

    @Test
    fun slidersComeOnTopOfThePreset() {
        val preset = Preset("x", listOf(Point(100.0, -2.0), Point(5000.0, 1.0)))
        val tuning = Tuning(bass = 4.0).withBand(5, 3.0, preset).withBand(4, -6.0, preset)
        assertEquals(3.0, tuning.at(Tuning.BANDS[5], preset), 1e-9)
        assertEquals(-6.0, tuning.at(Tuning.BANDS[4], preset), 1e-9)
        assertEquals(2.0, tuning.at(20.0, preset), 0.1)
        assertEquals(preset.at(3000.0), Tuning().at(3000.0, preset), 1e-9)
    }

    @Test
    fun everyDeviceKeepsItsOwn() {
        assertNull(equaliser.curve)
        current.value = sony
        assertNull(equaliser.curve)
        equaliser.choose(sony.key, "Warm")
        val warm = equaliser.curve
        assertNotNull(warm)
        current.value = Output.speaker
        assertNull(equaliser.curve)
        assertEquals(Output.speaker.key, equaliser.shown.value)
        current.value = sony
        assertArrayEquals(warm!!.db, equaliser.curve!!.db, 0.0)
        assertEquals(settings.equaliser.value, Settings(saved).equaliser.value)
    }

    @Test
    fun presetsAreSavedRenamedDeletedAndBroughtBack() {
        current.value = sony
        val from = Preset("Mine", listOf(Point(100.0, 1.0), Point(1234.0, -3.0)))
        assertEquals(listOf("Mine"), equaliser.add(listOf(from)))
        // The same file again is no second preset, another one with that name is.
        assertEquals(listOf("Mine"), equaliser.add(listOf(from)))
        assertEquals(listOf("Mine (2)"), equaliser.add(listOf(Preset("Mine", listOf(Point(100.0, 5.0))))))
        equaliser.choose(sony.key, "Mine")
        equaliser.tune(sony.key) { copy(treble = 2.0) }
        val sound = equaliser.curve!!.db
        equaliser.save(sony.key, "Better")
        assertArrayEquals(sound, equaliser.curve!!.db, 0.01)
        assertEquals("Better", settings.equaliser.value.tuning(sony.key).preset)
        equaliser.rename("Better", "Warm")
        assertEquals("Warm (2)", settings.equaliser.value.tuning(sony.key).preset)
        val undo = equaliser.delete("Warm (2)")
        assertEquals("Flat", settings.equaliser.value.tuning(sony.key).preset)
        undo()
        assertArrayEquals(sound, equaliser.curve!!.db, 0.01)
    }

    @Test
    fun damagedSettingsDontStopCrate() {
        saved.edit().putString("equaliser presets", "[{\"name\":\"x\",\"points\":[1]}]").putString("equaliser outputs", "nonsense").commit()
        assertEquals(EqualiserSettings(), Settings(saved).equaliser.value)
    }
}
