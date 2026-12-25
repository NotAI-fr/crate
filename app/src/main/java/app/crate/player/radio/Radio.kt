package app.crate.player.radio

import app.crate.player.history.Known
import app.crate.player.library.Song
import app.crate.player.settings.RadioChoice
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

sealed interface Tuned {
    /** What comes after the song that the radio started with. */
    class In(val songs: List<Song>) : Tuned

    /** Too few songs are analysed so far. */
    data object NotYet : Tuned

    /** This song can't be analysed, or nothing else is there. */
    data object Nothing : Tuned
}

/** Finds songs that go with others, by how they sound. */
class Radio(
    private val sounds: Sounds,
    private val songs: StateFlow<Map<String, Song>?>,
    private val known: () -> Map<String, Known>,
    private val choice: () -> RadioChoice = { RadioChoice.A },
) {
    private class Made(val from: Map<String, FloatArray>, val styles: Map<String, FloatArray>?, val songs: Map<String, Song>, val map: SoundMap)

    private var made: Made? = null
    private val making = Mutex()

    /** Two waves, so that it lasts for more than an hour. */
    suspend fun from(song: Song): Tuned {
        if (!sounds.works) return Tuned.Nothing
        if (!sounds.progress.filterNotNull().first().isEnough) return Tuned.NotYet
        if (!prepare(song)) return Tuned.Nothing
        return withContext(Dispatchers.Default) {
            val map = mapWith(song)
            val first = map.wave(listOf(song), after = song, without = setOf(song.path), taste = known())
            val heard = (first + song).mapTo(HashSet()) { it.path }
            val second = if (first.isEmpty()) emptyList() else map.wave(listOf(song), after = first.last(), without = heard, taste = known())
            if (first.isEmpty()) Tuned.Nothing else Tuned.In(first + second)
        }
    }

    /**
     * Songs to carry on with after the [last] ones, of which the latest is at the end. None when it isn't ready.
     *
     * @param without paths of all that was heard lately, the latest at the end.
     */
    suspend fun after(last: List<Song>, without: List<String>): List<Song> {
        val latest = last.lastOrNull() ?: return emptyList()
        if (sounds.progress.value?.isEnough != true) return emptyList()
        prepare(latest)
        return withContext(Dispatchers.Default) {
            val map = mapWith(latest)
            val taste = known()
            // What was skipped isn't what the user is in the mood for.
            val like = last.asReversed().distinctBy { it.path }.filter { it in map && (it.path == latest.path || taste[it.path]?.justSkipped != true) }
            // A small library runs out of new songs. Then those that were heard longest ago may come again.
            generateSequence(without) { it.drop((it.size + 1) / 2).takeIf(List<String>::isNotEmpty) }
                .map { map.wave(like, after = latest, without = it.toHashSet() + latest.path, taste = taste) }
                .firstOrNull { it.size >= ENOUGH }
                ?: map.wave(like, after = latest, without = setOf(latest.path), taste = taste)
        }
    }

    /** Whichever of the two is chosen, so that they take equally long. */
    private suspend fun prepare(song: Song): Boolean {
        if (!sounds.hurry(song)) return false
        sounds.styles?.takeIf { it.progress.value?.isNearlyDone == true }?.hurry(song)
        return true
    }

    /** Takes a moment to make, so it is kept until something changes. */
    private suspend fun mapWith(song: Song): SoundMap = making.withLock {
        // One that was only just analysed may not have come through yet.
        val from = sounds.all.first { song.path in it || !sounds.has(song) }
        val styles = sounds.styles?.takeIf { choice() == RadioChoice.B && it.progress.value?.isNearlyDone == true }
            ?.let { styles -> styles.all.first { song.path in it || !styles.has(song) } }
        val library = songs.filterNotNull().first()
        made?.takeIf { it.from === from && it.styles === styles && it.songs === library }?.map ?: run {
            val there = from.keys.mapNotNull(library::get)
            SoundMap(there, there.map { from.getValue(it.path) }, known(), styles?.let { all -> there.map { all[it.path] } })
                .also { made = Made(from, styles, library, it) }
        }
    }

    private companion object {
        const val ENOUGH = 5
    }
}
