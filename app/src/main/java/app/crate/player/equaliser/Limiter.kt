package app.crate.player.equaliser

import kotlin.math.abs

/**
 * Turns loud moments down so that they fit, instead of cutting off their tops, which crackles. It looks ahead
 * within what it is given, to go down gently before a peak, and comes back slowly after it.
 */
class Limiter(private val rate: Int) {
    /** How far it is turned down now, 1 for not at all. */
    var level = 1.0
        private set

    /** At the start of each part, and at the end of the last. */
    private var levels = DoubleArray(0)

    /** Changes the first [frames] of [sound], in which the channels take turns. */
    fun limit(sound: DoubleArray, frames: Int, channels: Int) {
        val parts = (frames + PART - 1) / PART
        if (levels.size <= parts) levels = DoubleArray(parts + 1)
        levels.fill(1.0, 0, parts + 1)
        for (part in 0 until parts) {
            var peak = 0.0
            for (i in part * PART * channels until minOf((part + 1) * PART, frames) * channels) peak = maxOf(peak, abs(sound[i]))
            if (peak <= MOST) continue
            // Both ends have to be low enough for all that is in between.
            levels[part] = minOf(levels[part], MOST / peak)
            levels[part + 1] = MOST / peak
        }
        for (part in parts - 1 downTo 1) levels[part] = minOf(levels[part], levels[part + 1] + DOWN)
        levels[0] = level
        val up = PART / (BACK_SECONDS * rate)
        for (part in 1..parts) levels[part] = minOf(levels[part], levels[part - 1] + (1 - levels[part - 1]) * up)
        for (part in 0 until parts) {
            val from = part * PART
            val size = minOf(PART, frames - from)
            for (i in 0 until size) {
                val now = levels[part] + (levels[part + 1] - levels[part]) * i / size
                for (at in (from + i) * channels until (from + i + 1) * channels) {
                    // Only a peak right at the start, which couldn't be seen coming, still goes over.
                    sound[at] = (sound[at] * now).coerceIn(-MOST, MOST)
                }
            }
        }
        level = levels[parts].let { if (it > 0.9995) 1.0 else it }
    }

    private companion object {
        const val PART = 16

        /** Just below the loudest that fits. */
        const val MOST = 32_000.0

        /** For each part: from all the way up to half in about 2 ms. */
        const val DOWN = 0.1
        const val BACK_SECONDS = 0.2
    }
}
