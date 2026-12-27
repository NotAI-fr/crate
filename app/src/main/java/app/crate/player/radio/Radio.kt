package app.crate.player.radio

import app.crate.player.history.Known
import app.crate.player.library.Song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

sealed interface Tuned {
    /** The song that the radio starts with, and what comes after it. */
    class In(val start: Song, val songs: List<Song>) : Tuned

    /** Too few songs are analysed so far. */
    data object NotYet : Tuned

    /** This song can't be analysed, or nothing else is there. */
    data object Nothing : Tuned
}

/** Finds songs that go with others, by how they sound. */
class Radio(
    private val sounds: Sounds,
    private val songs: StateFlow<Map<String, Song>?>,
    private val known: StateFlow<Map<String, Known>>,
) {
    private class Made(val from: Map<String, FloatArray>, val styles: Map<String, FloatArray>?, val songs: Map<String, Song>, val map: SoundMap)

    private var made: Made? = null
    private val making = Mutex()

    /** Where [fromFavourite] started, the latest at the end. */
    private var favourites = emptyList<Song>()

    /** Whether there are songs that the user is known to love. */
    val knowsFavourites: Flow<Boolean> = known.map { all -> all.values.any { it.isLoved } }.distinctUntilChanged().flowOn(Dispatchers.Default)

    suspend fun from(song: Song): Tuned {
        if (!sounds.works) return Tuned.Nothing
        if (!sounds.progress.filterNotNull().first().isEnough) return Tuned.NotYet
        if (!prepare(song)) return Tuned.Nothing
        return withContext(Dispatchers.Default) {
            val map = mapWith(song)
            val found = map.drift(listOf(song), after = song, without = setOf(song.path), count = SONGS, taste = known.value)
            if (found.isEmpty()) Tuned.Nothing else Tuned.In(song, found)
        }
    }

    /** Whether there is enough to go by for [suggestions]. */
    val canSuggest: Flow<Boolean> = combine(knowsFavourites, sounds.progress.filterNotNull()) { knows, progress ->
        knows && progress.isEnough && sounds.works
    }.distinctUntilChanged()

    /** Starts with a song the user loves, and with another one each time. */
    suspend fun fromFavourite(playing: Song?): Tuned {
        if (!sounds.works) return Tuned.Nothing
        if (!sounds.progress.filterNotNull().first().isEnough) return Tuned.NotYet
        val start = withContext(Dispatchers.Default) {
            val map = mapWith(null)
            val there = songs.filterNotNull().first().values.filter { it in map }
            pickFavourite(there, known.value, favourites, playing, map::apart)
        } ?: return Tuned.Nothing
        return from(start).also { if (it is Tuned.In) favourites = (favourites + start).takeLast(MOST_FAVOURITES) }
    }

    /**
     * Songs to start with other than any favourite. None until enough is known, see [canSuggest].
     *
     * @param without paths of songs to leave out, because they are on already.
     */
    suspend fun suggestions(without: Set<String>): List<Suggestion> {
        if (sounds.progress.value?.isEnough != true) return emptyList()
        return withContext(Dispatchers.Default) {
            val analysed = sounds.all.first { it.isNotEmpty() }
            suggest(songs.filterNotNull().first().values.filter { it.path in analysed }, known.value, without)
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
            val taste = known.value
            // What was skipped isn't what the user is in the mood for.
            val like = last.asReversed().distinctBy { it.path }.filter { it in map && (it.path == latest.path || taste[it.path]?.justSkipped != true) }
            // A small library runs out of new songs. Then those that were heard longest ago may come again.
            generateSequence(without) { it.drop((it.size + 1) / 2).takeIf(List<String>::isNotEmpty) }
                .map { map.drift(like, after = latest, without = it.toHashSet() + latest.path, count = MORE, taste = taste) }
                .firstOrNull { it.size >= ENOUGH }
                ?: map.drift(like, after = latest, without = setOf(latest.path), count = MORE, taste = taste)
        }
    }

    /** The styles only count once most songs have them, because until then every radio would stay among those. */
    private suspend fun prepare(song: Song): Boolean {
        if (!sounds.hurry(song)) return false
        sounds.styles?.takeIf { it.progress.value?.isNearlyDone == true }?.hurry(song)
        return true
    }

    /**
     * Takes a moment to make, so it is kept until something changes.
     *
     * @param song has to be on it, if it can be.
     */
    private suspend fun mapWith(song: Song?): SoundMap = making.withLock {
        // One that was only just analysed may not have come through yet.
        val from = sounds.all.first { if (song == null) it.isNotEmpty() else song.path in it || !sounds.has(song) }
        val styles = sounds.styles?.takeIf { it.progress.value?.isNearlyDone == true }
            ?.let { styles -> styles.all.first { if (song == null) it.isNotEmpty() else song.path in it || !styles.has(song) } }
        val library = songs.filterNotNull().first()
        made?.takeIf { it.from === from && it.styles === styles && it.songs === library }?.map ?: run {
            val there = from.keys.mapNotNull(library::get)
            SoundMap(there, there.map { from.getValue(it.path) }, known.value, styles?.let { all -> there.map { all[it.path] } })
                .also { made = Made(from, styles, library, it) }
        }
    }

    private companion object {
        /** More than an hour. */
        const val SONGS = 20

        /** Few, so that autoplay soon looks at what is being heard by then. */
        const val MORE = 10
        const val ENOUGH = 5
        const val MOST_FAVOURITES = 20
    }
}
