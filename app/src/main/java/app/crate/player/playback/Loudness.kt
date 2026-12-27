package app.crate.player.playback

import app.crate.player.settings.Loudness
import kotlin.math.pow

/**
 * From percent on a slider to how many times as loud. Halfway should sound about half as loud, which takes much
 * less than half. The most there is, 150, is 7 dB up.
 */
fun volumeFrom(percent: Int): Float = (percent / 100f).pow(2)

/**
 * How far to turn a song down, from 0 to 1, by what its ReplayGain tags say. Songs without them stay as they
 * are, and so do quiet ones: turning those up could distort them.
 */
fun volumeFrom(tags: Map<String, List<String>>, loudness: Loudness): Float {
    fun gain(what: String): Float? {
        val decibels = tags["REPLAYGAIN_${what}_GAIN"]?.firstOrNull()
            ?.let { Regex("[-+]?\\d+([.,]\\d+)?").find(it) }?.value?.replace(',', '.')?.toFloatOrNull()
        // Opus files have their own kind: in 256ths, and aimed 5 decibels lower.
        return decibels ?: tags["R128_${what}_GAIN"]?.firstOrNull()?.trim()?.toIntOrNull()?.let { it / 256f + 5 }
    }
    val wanted = when (loudness) {
        Loudness.Off -> null
        Loudness.PerSong -> gain("TRACK") ?: gain("ALBUM")
        Loudness.PerAlbum -> gain("ALBUM") ?: gain("TRACK")
    } ?: return 1f
    return 10f.pow(wanted / 20).coerceIn(0.03f, 1f)
}
