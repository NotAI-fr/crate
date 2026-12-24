package app.crate.player.history

import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** What was played and when. It only leaves this phone in a backup that the user makes. */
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

    /** Every play, again after each change. */
    val plays: Flow<List<Play>> = dao.follow()

    suspend fun all(): List<Play> = dao.all()

    fun clear() {
        era++
        scope.launch(inOrder) { changing.withLock { dao.clear() } }
    }

    /** Adds what isn't there yet. Returns how many that were. */
    suspend fun import(scrobbles: List<Scrobble>): Int =
        add(scrobbles.map { Play(startedAt = it.time, title = it.title, artist = it.artist, album = it.album) })

    /** Like [import], for plays from this or another phone. */
    suspend fun add(plays: List<Play>): Int = withContext(Dispatchers.Default) {
        if (plays.isEmpty()) return@withContext 0
        val names = Names()
        fun keyOf(play: Play) = names.title(play.title) to play.artist?.let(names::artists)?.last()
        changing.withLock {
            val there = dao.between(plays.minOf { it.startedAt } - SAME_MS, plays.maxOf { it.startedAt } + SAME_MS)
                .groupByTo(HashMap(), ::keyOf)
            val new = mutableListOf<Play>()
            val better = mutableListOf<Play>()
            for (play in plays) {
                val known = there[keyOf(play)]
                val same = known?.filter { it.isSameAs(play) }?.minByOrNull { abs(it.startedAt - play.startedAt) }
                if (same == null) {
                    new += play.copy(id = 0)
                    continue
                }
                // Each stands for one play, so a short song on repeat isn't lost.
                known.remove(same)
                // What Crate noted says more than what Last.fm knows.
                if (same.heardMs == null && play.heardMs != null) better += play.copy(id = same.id)
            }
            dao.add(new, better)
            new.size
        }
    }

    /** Crate and Last.fm may both have noted a play, not quite at the same time, and some files leave out the seconds. */
    private fun Play.isSameAs(other: Play): Boolean {
        val apart = abs(startedAt - other.startedAt)
        return if (heardMs != null && other.heardMs != null) apart == 0L else apart < SAME_MS
    }

    private companion object {
        const val SAME_MS = 90_000L
    }
}
