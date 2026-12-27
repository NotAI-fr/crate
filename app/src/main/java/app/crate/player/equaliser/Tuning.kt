package app.crate.player.equaliser

import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** How much louder or softer, in dB, one pitch should be. */
data class Point(val hz: Double, val db: Double)

/** A named line of points from low to high, at least one. */
data class Preset(val name: String, val points: List<Point>) {
    fun at(hz: Double): Double = lineThrough(points, hz)
}

/** The value at [hz] of a line through [points], which goes on level before the first and after the last. */
private fun lineThrough(points: List<Point>, hz: Double): Double {
    val after = points.indexOfFirst { it.hz >= hz }
    if (after == 0) return points.first().db
    if (after < 0) return points.last().db
    val (from, to) = points[after - 1] to points[after]
    return from.db + (to.db - from.db) * ln(hz / from.hz) / ln(to.hz / from.hz)
}

private fun preset(name: String, vararg points: Pair<Int, Double>) = Preset(name, points.map { (hz, db) -> Point(hz.toDouble(), db) })

/** The ones that come with Crate. The first changes nothing. */
val builtInPresets = listOf(
    preset("Flat", 1000 to 0.0),
    preset("More bass", 60 to 6.0, 120 to 4.0, 250 to 1.0, 400 to 0.0),
    preset("Warm", 30 to 2.0, 150 to 3.0, 300 to 2.0, 800 to 0.0, 3000 to -1.5, 8000 to -2.5),
    preset("Clear voices", 60 to -4.0, 150 to -2.5, 400 to 0.0, 1200 to 1.5, 2500 to 3.5, 4500 to 2.5, 8000 to 0.0),
    preset("Softer treble", 2000 to 0.0, 4000 to -2.0, 8000 to -4.5, 16000 to -5.5),
)

/** What the user set for one pair of earphones or speaker. Everything is in dB, on top of the preset. */
data class Tuning(
    val on: Boolean = false,
    val preset: String = builtInPresets.first().name,
    val bass: Double = 0.0,
    val mids: Double = 0.0,
    val treble: Double = 0.0,
    /** For each of [BANDS]. */
    val bands: List<Double> = List(BANDS.size) { 0.0 },
) {
    val isChanged get() = bass != 0.0 || mids != 0.0 || treble != 0.0 || bands.any { it != 0.0 }

    fun reset() = Tuning(on, preset)

    /** Everything together at [hz]. */
    fun at(hz: Double, preset: Preset): Double = preset.at(hz) + tone(hz) + lineThrough(bands.mapIndexed { i, db -> Point(BANDS[i], db) }, hz)

    private fun tone(hz: Double) =
        bass / (1 + (hz / 220).pow(2)) + mids * exp(-(ln(hz / 1000) / ln(2.0) / 1.4).pow(2)) + treble / (1 + (3500 / hz).pow(2))

    /** The same, with the total of one band at [db]. */
    fun withBand(index: Int, db: Double, preset: Preset): Tuning {
        val without = at(BANDS[index], preset) - bands[index]
        return copy(bands = bands.toMutableList().also { it[index] = db - without })
    }

    companion object {
        /** The middle of each slider on the page for advanced use, an octave apart. */
        val BANDS = List(10) { 31.25 * 2.0.pow(it) }
        val TONE = -6.0..6.0
        val BAND = -12.0..12.0
    }
}

enum class OutputKind { Speaker, Wired, Usb, Bluetooth, Other }

/** Something that music can be heard from. */
data class Output(val kind: OutputKind, val name: String) {
    val key get() = "$kind $name"

    companion object {
        val speaker = Output(OutputKind.Speaker, "Built-in speaker")
        /** The phone can't tell what is in the headphone jack. */
        val wired = Output(OutputKind.Wired, "Wired earphones")
    }
}

data class KnownOutput(val output: Output, val tuning: Tuning = Tuning())

/** Everything about the equaliser that is kept. */
data class EqualiserSettings(
    /** The user's own, in the order they came. */
    val presets: List<Preset> = emptyList(),
    /** Everything Crate has played through, by key. */
    val outputs: Map<String, KnownOutput> = emptyMap(),
    val avoidDistortion: Boolean = true,
) {
    fun find(preset: String): Preset = (presets + builtInPresets).find { it.name == preset } ?: builtInPresets.first()

    fun tuning(output: String): Tuning = outputs[output]?.tuning ?: Tuning()

    /** [name], or with a number behind it when there is one called that. */
    fun freeName(name: String): String {
        val taken = (presets + builtInPresets).map { it.name }.toSet()
        return (sequenceOf(name) + generateSequence(2) { it + 1 }.map { "$name ($it)" }).first { it !in taken }
    }
}

fun write(presets: List<Preset>): String = JSONArray(
    presets.map { JSONObject().put("name", it.name).put("points", JSONArray(it.points.flatMap { point -> listOf(point.hz, point.db) })) },
).toString()

/** Empty when it can't be read. */
fun readPresets(text: String): List<Preset> = try {
    JSONArray(text).objects().mapNotNull { saved ->
        val numbers = saved.getJSONArray("points").numbers()
        Preset(saved.getString("name"), numbers.chunked(2) { (hz, db) -> Point(hz, db) }).takeIf { it.points.isNotEmpty() }
    }
} catch (e: JSONException) {
    emptyList()
} catch (e: IndexOutOfBoundsException) {
    emptyList()
}

fun write(outputs: Map<String, KnownOutput>): String = JSONArray(
    outputs.values.map { (output, tuning) ->
        JSONObject().put("kind", output.kind.name).put("name", output.name).put("on", tuning.on).put("preset", tuning.preset)
            .put("bass", tuning.bass).put("mids", tuning.mids).put("treble", tuning.treble).put("bands", JSONArray(tuning.bands))
    },
).toString()

/** Empty when it can't be read. */
fun readOutputs(text: String): Map<String, KnownOutput> = try {
    JSONArray(text).objects().mapNotNull { saved ->
        val kind = OutputKind.entries.find { it.name == saved.getString("kind") } ?: return@mapNotNull null
        val bands = saved.getJSONArray("bands").numbers()
        if (bands.size != Tuning.BANDS.size) return@mapNotNull null
        KnownOutput(
            Output(kind, saved.getString("name")),
            Tuning(saved.getBoolean("on"), saved.getString("preset"), saved.getDouble("bass"), saved.getDouble("mids"), saved.getDouble("treble"), bands),
        )
    }.associateBy { it.output.key }
} catch (e: JSONException) {
    emptyMap()
}

private fun JSONArray.objects() = List(length(), ::getJSONObject)

private fun JSONArray.numbers() = List(length(), ::getDouble)
