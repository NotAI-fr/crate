package app.crate.player.history

import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** What was played and when. It is only ever kept on this phone. */
class History(private val scope: CoroutineScope, private val dao: PlayDao) {
    /** A play that can be saved more than once while it goes on. */
    inner class Note {
        private var id = 0L
        private val writtenIn = era

        fun save(play: Play) {
            scope.launch(inOrder) {
                changing.withLock {
                    // Nothing from before the history was cleared may come back.
                    if (writtenIn != era) return@withLock
                    val new = dao.save(play.copy(id = id))
                    if (id == 0L) id = new
                }
            }
        }
    }

    private val inOrder = Dispatchers.IO.limitedParallelism(1)
    private val changing = Mutex()

    @Volatile
    private var era = 0

    /** How many plays there are. */
    val count: Flow<Int> = dao.count()

    suspend fun all(): List<Play> = dao.all()

    fun clear() {
        era++
        scope.launch(inOrder) { changing.withLock { dao.clear() } }
    }

    /** Adds what isn't there yet. Returns how many that were. */
    suspend fun import(scrobbles: List<Scrobble>): Int = withContext(Dispatchers.Default) {
        if (scrobbles.isEmpty()) return@withContext 0
        val names = Names()
        fun keyOf(title: String, artist: String?) = names.title(title) to artist?.let(names::artists)?.last()
        changing.withLock {
            // Crate may have noted the same plays itself, and some files leave out the seconds.
            val there = dao.between(scrobbles.minOf { it.time } - SAME_MS, scrobbles.maxOf { it.time } + SAME_MS)
                .groupByTo(HashMap(), { keyOf(it.title, it.artist) }, { it.startedAt })
            val new = scrobbles.filter { scrobble ->
                val times = there[keyOf(scrobble.title, scrobble.artist)] ?: return@filter true
                val same = times.minByOrNull { abs(it - scrobble.time) }?.takeIf { abs(it - scrobble.time) < SAME_MS }
                // Each stands for one play, so a short song on repeat isn't lost.
                if (same != null) times.remove(same)
                same == null
            }
            dao.add(new.map { Play(startedAt = it.time, title = it.title, artist = it.artist, album = it.album) })
            new.size
        }
    }

    private companion object {
        const val SAME_MS = 90_000L
    }
}
