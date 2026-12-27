package app.crate.player.equaliser

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Reads the two kinds of text files that AutoEq makes: a line of points ("GraphicEQ: 20 -1.4; 21 -1.3", which
 * Wavelet uses too), and a list of filters ("Filter 1: ON PK Fc 105 Hz Gain 5.5 dB Q 0.70"). Null when it is neither.
 */
fun readPreset(name: String, text: String): Preset? {
    val points = readPoints(text) ?: readFilters(text) ?: return null
    return Preset(name, points)
}

/** What to call a preset from a file, without what AutoEq adds to every name. */
fun presetNameOf(file: String): String = file.substringBeforeLast('.').trim()
    .replace(Regex("""\s*(GraphicEQ|ParametricEQ)$""", RegexOption.IGNORE_CASE), "").ifEmpty { "Preset" }

private const val NUMBER = """[+-]?\d+(?:\.\d+)?"""
private val point = Regex("""\s*($NUMBER)\s+($NUMBER)\s*""")
private val filter = Regex("""Filter\s*\d*:\s*ON\s+(PK|PEQ|LSC?|LSQ|HSC?|HSQ)\s+Fc\s+($NUMBER)\s*Hz\s+Gain\s+($NUMBER)\s*dB(?:\s+Q\s+($NUMBER))?""", RegexOption.IGNORE_CASE)

private fun readPoints(text: String): List<Point>? {
    val line = text.lineSequence().firstOrNull { it.trimStart('\uFEFF', ' ').startsWith("GraphicEQ:", ignoreCase = true) } ?: return null
    val points = line.substringAfter(':').split(';').filter { it.isNotBlank() }.map {
        val (hz, db) = point.matchEntire(it)?.destructured ?: return null
        Point(hz.toDouble(), db.toDouble().coerceIn(-LIMIT, LIMIT))
    }
    return points.filter { it.hz > 0 }.sortedBy { it.hz }.distinctBy { it.hz }.ifEmpty { null }
}

/** What the filters do together. How much the file turns everything down is left out: Crate does that by itself. */
private fun readFilters(text: String): List<Point>? {
    val shapes = filter.findAll(text).map {
        val (kind, hz, gain, q) = it.destructured
        shape(kind.uppercase(), hz.toDouble(), gain.toDouble(), q.toDoubleOrNull() ?: (1 / sqrt(2.0)))
    }.toList()
    if (shapes.isEmpty()) return null
    return List(121) { 20 * 2.0.pow(it / 12.0) }.map { hz -> Point(hz, shapes.sumOf { shape -> shape(hz) }.coerceIn(-LIMIT, LIMIT)) }
}

/** Calculated for a high sample rate, so that the shape is right up to the highest pitch. */
private fun shape(kind: String, hz: Double, gain: Double, q: Double): (Double) -> Double {
    val rate = 192_000.0
    val a = 10.0.pow(gain / 40)
    val w = 2 * PI * hz / rate
    val alpha = sin(w) / (2 * q.coerceAtLeast(0.01))
    val c = cos(w)
    val s = 2 * sqrt(a) * alpha
    val filter = when (kind.first()) {
        'L' -> Biquad(
            a * (a + 1 - (a - 1) * c + s), 2 * a * (a - 1 - (a + 1) * c), a * (a + 1 - (a - 1) * c - s),
            a + 1 + (a - 1) * c + s, -2 * (a - 1 + (a + 1) * c), a + 1 + (a - 1) * c - s,
        )
        'H' -> Biquad(
            a * (a + 1 + (a - 1) * c + s), -2 * a * (a - 1 + (a + 1) * c), a * (a + 1 + (a - 1) * c - s),
            a + 1 - (a - 1) * c + s, 2 * (a - 1 - (a + 1) * c), a + 1 - (a - 1) * c - s,
        )
        else -> Biquad(1 + alpha * a, -2 * c, 1 - alpha * a, 1 + alpha / a, -2 * c, 1 - alpha / a)
    }
    return { filter.gainAt(sin(PI * it / rate).pow(2)) }
}

private const val LIMIT = 40.0
