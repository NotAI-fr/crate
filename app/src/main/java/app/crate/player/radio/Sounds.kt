package app.crate.player.radio

import android.os.Process
import android.util.Log
import app.crate.player.library.Song
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.util.concurrent.Executors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** How far analysing the library is. */
data class Progress(
    val songs: Int = 0,
    val analysed: Int = 0,
    /** Songs that it doesn't work with. They still play. */
    val unreadable: Int = 0,
    val working: Boolean = false,
) {
    val left: Int get() = songs - analysed - unreadable

    /** A few new songs don't matter. */
    val isNearlyDone: Boolean get() = analysed > 0 && left <= songs / 20

    /** With only a few to choose from, a radio would play what doesn't fit. */
    val isEnough: Boolean get() = analysed > 0 && (left <= 0 || analysed >= maxOf(50, songs / 5))
}

/** Knows how every song in the library sounds, once it has listened to them. That goes on in steps, whenever [work] is called. */
class Sounds(
    private val scope: CoroutineScope,
    private val dao: SoundDao,
    private val songs: StateFlow<Map<String, Song>?>,
    private val reader: SoundReader = DecodedSound,
    /** False when this kind of phone can't do it. */
    val works: Boolean = SoundMeter.works,
    /** Which way of reading made the numbers, because they can't be compared with those of another. */
    private val madeBy: Int = MEASURED_BY,
    /** What it goes on with once it is through: the same songs, but read in another way. */
    val styles: Sounds? = null,
) {
    /** Everything that was ever measured, by path. Null until it's back from the last time. */
    private val measured = MutableStateFlow<Map<String, Measured>?>(null)
    private val working = MutableStateFlow(false)
    private val oneAtATime = Mutex()

    @Volatile
    private var now: Job? = null

    val progress: StateFlow<Progress?> = combine(songs.filterNotNull(), measured.filterNotNull(), working) { songs, measured, working ->
        val known = songs.values.map { it.isIn(measured) }
        Progress(songs.size, known.count { it?.sound != null }, known.count { it != null && it.gaveUp }, working)
    }.flowOn(Dispatchers.Default).stateIn(scope, SharingStarted.Eagerly, null)

    /** The numbers of each song that has them, by path. */
    val all: StateFlow<Map<String, FloatArray>> = combine(songs.filterNotNull(), measured.filterNotNull()) { songs, measured ->
        songs.values.mapNotNull { song -> song.isIn(measured)?.sound?.let { song.path to it } }.toMap()
    }.map { sounds -> sounds.mapValues { numbers(it.value) } }.flowOn(Dispatchers.Default).stateIn(scope, SharingStarted.Eagerly, emptyMap())

    init {
        scope.launch { measured.value = dao.all().associateBy { it.path } }
    }

    /** Goes on until everything is analysed or it is cancelled. Leaves it to [workNow] when the user asked for that. */
    suspend fun work(gently: Boolean = true) {
        goThrough(gently) { gently && now?.isActive == true }
        styles?.goThrough(gently) { gently && now?.isActive == true }
    }

    private suspend fun goThrough(gently: Boolean, isTakenOver: () -> Boolean) {
        if (!works) return
        songs.filterNotNull().first()
        val missing = HashSet<String>()
        oneAtATime.lock()
        try {
            withContext(if (gently) background else Dispatchers.IO) {
                while (!isTakenOver()) {
                    recognise()
                    val before = measured.value.orEmpty()
                    // In no particular order, so that after a while there is something of everyone.
                    val next = songs.value.orEmpty().values
                        .filter { it.path !in missing && it.isIn(before).let { known -> known == null || known.sound == null && !known.gaveUp } }
                        .minWithOrNull(compareBy({ it.isIn(before)?.tries ?: 0 }, { it.path.hashCode() }))
                        ?: break
                    working.value = true
                    if (!measure(next)) missing += next.path
                }
            }
        } finally {
            working.value = false
            oneAtATime.unlock()
        }
    }

    /** Because the user asked for it. Goes on for as long as Crate stays alive. */
    fun workNow() {
        if (now?.isActive != true) now = scope.launch { work(gently = false) }
    }

    fun stopNow() {
        now?.cancel()
    }

    /** Analyses one song ahead of the others. Returns whether its sound is known now. */
    suspend fun hurry(song: Song): Boolean {
        if (!works) return false
        val before = song.isIn(measured.filterNotNull().first())
        if (before?.sound != null) return true
        if (before?.gaveUp == true) return false
        withContext(Dispatchers.IO) { measure(song) }
        return has(song)
    }

    /** Whether there is anything left for [work]. */
    fun isUnfinished(): Boolean = works && (progress.value?.let { it.left > 0 } == true || styles?.isUnfinished() == true)

    fun has(song: Song): Boolean = song.isIn(measured.value.orEmpty())?.sound != null

    /** Returns false when the file isn't there, which says nothing about it. */
    private suspend fun measure(song: Song): Boolean {
        val file = File(song.path)
        if (!file.exists()) return false
        val before = song.isIn(measured.value.orEmpty())
        // Noted beforehand: a file that makes the whole app crash must not do so again and again.
        val failed = Measured(song.path, song.size, song.modified, madeBy, null, (before?.tries ?: 0) + 1)
        save(listOf(failed))
        try {
            val sound = reader.read(file)
            save(listOf(Measured(song.path, song.size, song.modified, madeBy, bytes(sound))))
        } catch (e: CancellationException) {
            // Not the fault of the file.
            withContext(NonCancellable) {
                if (before != null) {
                    save(listOf(before))
                } else {
                    dao.delete(song.path)
                    measured.update { it.orEmpty() - song.path }
                }
            }
            throw e
        } catch (e: IOException) {
            Log.w("Crate", "Could not analyse a song", e)
        }
        return true
    }

    /** Files that were only moved or renamed keep what is known about them. */
    private suspend fun recognise() {
        val before = measured.value ?: measured.filterNotNull().first()
        val new = songs.value.orEmpty().values.filter { it.path !in before }
        if (new.isEmpty()) return
        val gone = before.values.filter { it.path !in songs.value.orEmpty() && it.sound != null && it.madeBy == madeBy }
            .associateBy { it.size to it.modified }
        val moved = new.mapNotNull { song ->
            gone[song.size to song.modified]?.let { Measured(song.path, song.size, song.modified, madeBy, it.sound) }
        }
        if (moved.isNotEmpty()) save(moved)
    }

    private val saving = Mutex()

    private suspend fun save(new: List<Measured>) = saving.withLock {
        dao.save(new)
        measured.update { it.orEmpty() + new.associateBy(Measured::path) }
    }

    /** What is known about the file as it is now. */
    private fun Song.isIn(measured: Map<String, Measured>): Measured? =
        measured[path]?.takeIf { it.size == size && it.modified == modified && it.madeBy == madeBy }

    private val Measured.gaveUp get() = sound == null && tries >= TRIES

    private companion object {
        /** Decoders are shared with other apps, so once may have been bad luck. */
        const val TRIES = 3

        /** Leaves the fast parts of the processor to whatever the phone is being used for. */
        val background = Executors.newSingleThreadExecutor { work ->
            Thread({
                Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
                work.run()
            }, "analysis").apply { isDaemon = true }
        }.asCoroutineDispatcher()

        fun bytes(numbers: FloatArray): ByteArray =
            ByteBuffer.allocate(numbers.size * Float.SIZE_BYTES).also { it.asFloatBuffer().put(numbers) }.array()

        fun numbers(bytes: ByteArray): FloatArray =
            FloatArray(bytes.size / Float.SIZE_BYTES).also { ByteBuffer.wrap(bytes).asFloatBuffer().get(it) }
    }
}
