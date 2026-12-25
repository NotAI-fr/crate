package app.crate.player.radio

import android.content.Context
import android.os.Looper
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.crate.player.library.Song
import app.crate.player.settings.RadioChoice
import java.io.File
import java.io.IOException
import java.util.Collections
import kotlin.random.Random
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class)
class SoundsTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val scope = CoroutineScope(Dispatchers.Default + Job())
    private val database = Room.inMemoryDatabaseBuilder(context, SoundDatabase::class.java).build()
    private val songs = MutableStateFlow<Map<String, Song>?>(null)
    private val read = Collections.synchronizedList(mutableListOf<String>())
    private var bad = setOf<String>()

    /** Reading waits for this when it is there. */
    private var gate: CompletableDeferred<Unit>? = null

    private fun newSounds() = Sounds(scope, database.sounds(), songs, works = true, reader = { file ->
        read += file.name
        gate?.await()
        if (file.name in bad) throw IOException("bad")
        FloatArray(23) { column -> file.name.hashCode() % (column + 7) / 10f }
    })

    private fun library(vararg names: String) {
        songs.value = names.associate { name ->
            val file = File(temp.root, name).apply { if (!exists()) writeText(name.repeat(name.last().code)) }
            file.path to Song(file.path, file.length(), 1, name)
        }
    }

    private fun song(name: String) = songs.value!!.getValue(File(temp.root, name).path)

    private fun waitFor(what: String, check: () -> Boolean) {
        val end = System.currentTimeMillis() + 10_000
        while (!check()) {
            assertTrue("Waited for $what", System.currentTimeMillis() < end)
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(5)
        }
    }

    private fun Sounds.workAll() = runBlocking { withTimeout(10_000) { work() } }

    private fun Sounds.waitFor(songs: Int, analysed: Int, unreadable: Int = 0) =
        waitFor("$analysed of $songs") { progress.value == Progress(songs, analysed, unreadable) }

    @Before
    fun setUp() = library("a", "b", "c")

    @After
    fun tearDown() {
        // Closing the database under something that still reads from it fails.
        runBlocking { scope.coroutineContext[Job]!!.cancelAndJoin() }
        database.close()
    }

    @Test
    fun analysesEachSongOnceAndRemembersIt() {
        newSounds().run {
            waitFor(3, 0)
            workAll()
            waitFor(3, 3)
            waitFor("the numbers") { all.value.size == 3 }
        }
        assertEquals(listOf("a", "b", "c"), read.sorted())

        val later = newSounds()
        later.waitFor(3, 3)
        later.workAll()
        assertEquals(3, read.size)
        waitFor("the numbers") { later.all.value.size == 3 }
        assertArrayEquals(FloatArray(23) { "a".hashCode() % (it + 7) / 10f }, later.all.value[song("a").path], 0f)
    }

    @Test
    fun picksUpNewAndChangedSongsButNotMovedOnes() {
        val sounds = newSounds()
        sounds.workAll()
        read.clear()
        library("a", "b", "c", "d")
        val changed = song("a").copy(modified = 2)
        // Moving keeps the size and the date.
        val moved = song("b").copy(path = File(temp.root, "elsewhere").apply { writeText("b") }.path)
        songs.value = songs.value!! - song("b").path + listOf(changed, moved).associateBy { it.path }
        sounds.workAll()
        sounds.waitFor(4, 4)
        assertEquals(listOf("a", "d"), read.sorted())
    }

    @Test
    fun givesUpOnABadFileUntilItChanges() {
        bad = setOf("b")
        val sounds = newSounds()
        sounds.workAll()
        sounds.waitFor(3, 2, unreadable = 1)
        assertEquals(3, read.count { it == "b" })
        newSounds().workAll()
        assertEquals(3, read.count { it == "b" })

        bad = emptySet()
        songs.value = songs.value!! + song("b").copy(modified = 5).let { it.path to it }
        sounds.workAll()
        sounds.waitFor(3, 3)
    }

    @Test
    fun aSongThatWasInterruptedIsNotABadOne() {
        val waiting = CompletableDeferred<Unit>()
        gate = waiting
        val sounds = newSounds()
        repeat(4) {
            val before = read.size
            val work = scope.launch { sounds.work() }
            waitFor("reading") { read.size > before }
            runBlocking {
                work.cancel()
                work.join()
            }
        }
        sounds.waitFor(3, 0)
        gate = null
        sounds.workAll()
        sounds.waitFor(3, 3)
    }

    @Test
    fun askingForItTakesOverFromTheBackground() {
        val waiting = CompletableDeferred<Unit>()
        gate = waiting
        val sounds = newSounds()
        val inBackground = scope.launch { sounds.work() }
        waitFor("reading") { read.size == 1 }
        sounds.workNow()
        sounds.workNow()
        gate = null
        waiting.complete(Unit)
        runBlocking { withTimeout(10_000) { inBackground.join() } }
        sounds.waitFor(3, 3)
        assertEquals(3, read.size)
    }

    @Test
    fun aMissingFileIsLeftForLater() {
        val sounds = newSounds()
        File(temp.root, "b").delete()
        sounds.workAll()
        sounds.waitFor(3, 2)
        File(temp.root, "b").writeText("b")
        sounds.workAll()
        sounds.waitFor(3, 3)
    }

    @Test
    fun radioWaitsUntilEnoughIsAnalysed() {
        library(*Array(100) { "song $it" })
        val sounds = newSounds()
        val radio = Radio(sounds, songs, { emptyMap() })
        fun from(name: String) = runBlocking { withTimeout(10_000) { radio.from(song(name)) } }
        assertEquals(Tuned.NotYet, from("song 1"))
        assertTrue(runBlocking { radio.after(listOf(song("song 1")), emptyList()) }.isEmpty())

        bad = setOf("song 7")
        sounds.workAll()
        waitFor("enough") { sounds.progress.value!!.isEnough }
        val found = (from("song 1") as Tuned.In).songs
        assertEquals(20, found.distinct().size)
        assertFalse(song("song 1") in found)
        assertEquals(Tuned.Nothing, from("song 7"))

        val next = runBlocking { radio.after(found.takeLast(5), found.map { it.path }) }
        assertEquals(10, next.size)
        assertTrue(next.none { it in found })
        // Almost everything was heard, so the oldest of those come again but the latest don't.
        val heard = songs.value!!.values.toList()
        val again = runBlocking { radio.after(heard.takeLast(5), heard.map { it.path }) }
        assertEquals(10, again.size)
        assertTrue(again.none { it in heard.takeLast(25) })
    }

    @Test
    fun aNewSongIsAnalysedFirstWhenARadioStartsWithIt() {
        library(*Array(60) { "song $it" })
        val sounds = newSounds()
        sounds.workAll()
        library(*Array(61) { "song $it" })
        sounds.waitFor(61, 60)
        val radio = Radio(sounds, songs, { emptyMap() })
        assertTrue(runBlocking { withTimeout(10_000) { radio.from(song("song 60")) } } is Tuned.In)
        sounds.waitFor(61, 61)
    }

    @Test
    fun theStylesComeAfterTheSoundsAndCountOnlyWhenChosen() {
        library(*Array(80) { "song $it" })
        val database = Room.inMemoryDatabaseBuilder(context, SoundDatabase::class.java).build()
        bad = setOf("song 79")
        val styled = Collections.synchronizedList(mutableListOf<Int>())
        val styles = Sounds(scope, database.sounds(), songs, works = true, madeBy = STYLED_BY, reader = { file ->
            styled += read.size
            if (file.name == "song 78") throw IOException("no style")
            // One half against the other, which the sounds know nothing about.
            val half = if (file.name.substringAfter(' ').toInt() < 40) 1f else -1f
            Random(file.name.hashCode()).let { random -> FloatArray(384) { half + random.nextFloat() } }
        })
        val sounds = Sounds(scope, this.database.sounds(), songs, works = true, styles = styles, reader = { file ->
            read += file.name
            if (file.name in bad) throw IOException("bad")
            Random(file.name.hashCode()).let { random -> FloatArray(23) { random.nextFloat() } }
        })
        var choice = RadioChoice.A
        val radio = Radio(sounds, songs, { emptyMap() }) { choice }
        // Of a hundred songs, because which ones come up is partly chance.
        fun half() = (1..10).sumOf {
            runBlocking { withTimeout(20_000) { (radio.from(song("song 3")) as Tuned.In).songs.take(10) } }
                .count { it.title.substringAfter(' ').toInt() < 40 }
        }

        waitFor("the songs") { sounds.progress.value?.songs == 80 }
        assertTrue(sounds.isUnfinished())
        sounds.workAll()
        waitFor("the styles") { styles.progress.value == Progress(80, 79, 1) && !sounds.isUnfinished() }
        assertTrue(styled.all { it >= 80 })

        assertTrue(half() in 20..80)
        choice = RadioChoice.B
        assertTrue(half() >= 95)
        // A song without a style still gets a radio.
        assertTrue(runBlocking { radio.from(song("song 78")) } is Tuned.In)
        choice = RadioChoice.A
        assertTrue(half() in 20..80)
    }
}
