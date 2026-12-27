package app.crate.player.equaliser

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.tan

/** The numbers of a simple filter, which makes some pitches louder or softer. */
class Biquad(val b0: Double, val b1: Double, val b2: Double, val a0: Double, val a1: Double, val a2: Double) {
    /** In dB, at a pitch given as sin²(half its angle), which stays exact for very low ones. */
    fun gainAt(phi: Double): Double {
        fun power(x: Double, y: Double, z: Double) = (x + y + z) * (x + y + z) - 4 * (x * y + 4 * x * z + y * z) * phi + 16 * x * z * phi * phi
        return 10 * log10(power(b0, b1, b2).coerceAtLeast(1e-30) / power(a0, a1, a2).coerceAtLeast(1e-30))
    }
}

/**
 * A filter as sound goes through it (a "state variable filter"). What it remembers doesn't depend on its gain,
 * so the gain can change while music plays. With the numbers of a [Biquad], changing a low one makes a loud click.
 */
class Running(pitch: Double, narrow: Double, val add: Double) {
    val a1 = 1 / (1 + pitch * (pitch + narrow))
    val a2 = pitch * a1
    val a3 = pitch * a2
}

/** How much louder every pitch has to be, in dB. */
class Curve(
    /** At each of [PITCHES]. */
    val db: DoubleArray,
    /** Turn everything down as much as the loudest pitch goes up. */
    val avoidDistortion: Boolean,
) {
    companion object {
        /** Six for every octave. */
        val PITCHES = DoubleArray(61) { 20 * 2.0.pow(it / 6.0) }

        fun of(tuning: Tuning, preset: Preset, avoidDistortion: Boolean) = Curve(DoubleArray(PITCHES.size) { tuning.at(PITCHES[it], preset) }, avoidDistortion)
    }
}

/**
 * A row of filters, three for every octave, that together follow a [Curve]. Neighbours reach into each other,
 * so how much each has to do is found by working back from what they do together.
 */
class FilterBank(val rate: Int) {
    private val middles = DoubleArray(31) { 20 * 2.0.pow(it / 3.0) }.filter { it < rate * 0.45 }.toDoubleArray()
    private val cosines = DoubleArray(middles.size) { cos(2 * PI * middles[it] / rate) }
    private val widths = DoubleArray(middles.size) { sin(2 * PI * middles[it] / rate) / (2 * Q) }
    private val phis = Curve.PITCHES.filter { it < rate * 0.47 }.map { sin(PI * it / rate).pow(2) }.toDoubleArray()
    val size get() = middles.size

    /** From what is wanted at each pitch to a first guess for each filter. */
    private val guess: Array<DoubleArray> = run {
        val reach = Array(size) { band -> filter(band, TYPICAL).let { DoubleArray(phis.size) { i -> it.gainAt(phis[i]) / TYPICAL } } }
        val square = Array(size) { i -> DoubleArray(size) { j -> phis.indices.sumOf { reach[i][it] * reach[j][it] } + if (i == j) 0.01 else 0.0 } }
        solve(square, reach)
    }

    fun filter(band: Int, db: Double): Biquad {
        val a = 10.0.pow(db / 40)
        val width = widths[band]
        return Biquad(1 + width * a, -2 * cosines[band], 1 - width * a, 1 + width / a, -2 * cosines[band], 1 - width / a)
    }

    /** The same filter as [filter], in the shape that sound goes through. */
    fun running(band: Int, db: Double): Running {
        val a = 10.0.pow(db / 40)
        return Running(tan(PI * middles[band] / rate), 1 / (Q * a), (a * a - 1) / (Q * a))
    }

    /** What the filters do together at each pitch, with these gains. */
    fun result(gains: DoubleArray): DoubleArray {
        val filters = List(size) { filter(it, gains[it]) }
        return DoubleArray(phis.size) { i -> filters.sumOf { it.gainAt(phis[i]) } }
    }

    /** The gain in dB for each filter. */
    fun follow(curve: Curve): DoubleArray {
        val gains = DoubleArray(size)
        repeat(3) {
            val now = result(gains)
            for (band in gains.indices) {
                gains[band] = (gains[band] + phis.indices.sumOf { guess[band][it] * (curve.db[it] - now[it]) }).coerceIn(-MOST, MOST)
            }
        }
        return gains
    }

    /** Solves square * x = right, for a [square] that is the same along its diagonal. */
    private fun solve(square: Array<DoubleArray>, right: Array<DoubleArray>): Array<DoubleArray> {
        val left = Array(square.size) { square[it].copyOf() }
        val x = Array(right.size) { right[it].copyOf() }
        for (pivot in left.indices) {
            val by = left[pivot][pivot]
            for (i in left[pivot].indices) left[pivot][i] /= by
            for (i in x[pivot].indices) x[pivot][i] /= by
            for (row in left.indices) {
                val times = left[row][pivot]
                if (row == pivot || times == 0.0) continue
                for (i in left[row].indices) left[row][i] -= times * left[pivot][i]
                for (i in x[row].indices) x[row][i] -= times * x[pivot][i]
            }
        }
        return x
    }

    private companion object {
        /** Wider than the distance to the next filter: narrow ones leave ripples between them. */
        const val Q = 1.8
        const val TYPICAL = 4.0
        const val MOST = 30.0
    }
}
