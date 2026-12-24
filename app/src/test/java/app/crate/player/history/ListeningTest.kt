package app.crate.player.history

import android.content.Context
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.util.Clock
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.test.utils.FakeMediaSourceFactory
import androidx.media3.test.utils.TestExoPlayerBuilder
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.crate.player.library.Song
import app.crate.player.playback.PlayQueue
import app.crate.player.playback.Sound
import app.crate.player.playback.Tail
import java.io.File
import java.time.Duration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class)
class ListeningTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val scope = CoroutineScope(Dispatchers.Main + Job())
    private val songs = "abcd".map { Song("/m/$it.mp3", 1, 1, title = "$it", artist = "Mara Quill", durationMs = 10_000) }
    private val database = Room.inMemoryDatabaseBuilder(context, PlayDatabase::class.java).build()
    private val history = History(scope, database.plays())
    private lateinit var player: ExoPlayer
    private lateinit var queue: PlayQueue
    private lateinit var listening: Listening
    private var tail: ExoPlayer? = null

    private val current get() = queue.state.value!!.current?.song?.title

    private fun newPlayer() = TestExoPlayerBuilder(context).setMediaSourceFactory(FakeMediaSourceFactory()).setClock(Clock.DEFAULT).build()

    @Before
    fun setUp() {
        player = newPlayer()
        queue = PlayQueue(player, scope, File(temp.root, "queue.json"))
        scope.launch { queue.restore(songs.associateBy { it.path }) }
        runUntil { queue.state.value != null }
        listening = Listening(player, history).apply { on = true }
    }

    @After
    fun tearDown() {
        scope.cancel()
        player.release()
        tail?.release()
        database.close()
    }

    private fun step() {
        for (each in listOfNotNull(player, tail)) shadowOf(each.playbackLooper).idle()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(5))
    }

    private fun runUntil(condition: () -> Boolean) {
        repeat(6000) {
            if (condition()) return
            step()
        }
        throw AssertionError("Nothing happened for 30 seconds")
    }

    /** Plays the current song for [ms]. */
    private fun listen(ms: Int) {
        runUntil { player.isPlaying }
        repeat(ms / 5) { step() }
    }

    /** Waits for the saving to be done. */
    private fun plays(count: Int): List<Play> {
        var all = emptyList<Play>()
        repeat(100) {
            step()
            all = runBlocking { history.all() }
            if (all.size == count && it > 5) return all
            Thread.sleep(10)
        }
        throw AssertionError("Expected $count, but there are $all")
    }

    private fun ends(plays: List<Play>) = plays.sortedBy { it.id }.joinToString(" ") { "${it.title} ${it.ended}" }

    @Test
    fun finishedAndSkippedSongsAreToldApart() {
        queue.play(songs)
        listen(2000)
        queue.next()
        runUntil { current == "b" }
        // To its end, after which it goes on by itself.
        runUntil { current == "c" }
        listen(1500)
        // Going back says nothing about this one.
        queue.previousSong()
        listen(1500)
        // And neither does choosing other music.
        queue.play(songs.takeLast(1))
        // The last song ends the queue.
        runUntil { queue.state.value!!.playing }
        runUntil { !queue.state.value!!.playing }
        val all = plays(5)
        assertEquals("a Skipped b Finished c Other b Other d Finished", ends(all))
        val (a, b) = all.sortedBy { it.id }
        assertEquals("/m/a.mp3", a.path)
        assertTrue("${a.heardMs}", a.heardMs!! in 1900..2500)
        // The made-up songs of 10 seconds start at 2 seconds.
        assertTrue("${b.heardMs}", b.heardMs!! in 7900..8500)
    }

    @Test
    fun aPauseIsNotHeardAndDoesNotSplitAPlay() {
        queue.play(songs)
        listen(2000)
        queue.togglePlaying()
        val paused = plays(1).single()
        assertEquals(Ended.Other, paused.ended)
        repeat(1000) { step() }
        queue.togglePlaying()
        listen(2000)
        queue.next()
        runUntil { current == "b" }
        val after = plays(1).single()
        assertEquals(paused.id to Ended.Skipped, after.id to after.ended)
        assertTrue("${after.heardMs}", after.heardMs!! in 3800..5000)
    }

    @Test
    fun repeatingASongCountsEachTime() {
        queue.play(songs)
        repeat(2) { queue.cycleRepeat() }
        listen(12_000)
        queue.togglePlaying()
        assertEquals("a Finished a Other", ends(plays(2)))
    }

    @Test
    fun aCrossfadeIsTheEndOfASongAndNotASkip() {
        val sound = Sound(player, scope, { _, _ -> 1f }) { Tail(newPlayer().also { tail = it }) { 0 } }
        sound.crossfadeMs = 2000
        queue.play(songs)
        runUntil { current == "b" }
        assertEquals("a Finished", ends(plays(1)))
        sound.release()
    }

    @Test
    fun passingBySongsIsNotListening() {
        queue.play(songs)
        runUntil { player.isPlaying }
        repeat(2) { queue.next() }
        listen(1500)
        queue.togglePlaying()
        assertEquals("c Other", ends(plays(1)))
    }

    @Test
    fun nothingIsNotedWhenOffOrAfterClearing() {
        queue.play(songs)
        listen(1500)
        queue.togglePlaying()
        plays(1)
        history.clear()
        plays(0)
        // The song from before the clearing doesn't come back.
        queue.togglePlaying()
        listen(1500)
        queue.next()
        runUntil { current == "b" }
        plays(0)
        listening.on = false
        listen(1500)
        queue.next()
        runUntil { current == "c" }
        plays(0)
        listening.on = true
        listen(1500)
        queue.togglePlaying()
        assertEquals("c Other", ends(plays(1)))
    }

    @Test
    fun importingAddsOnlyWhatIsNew() = runBlocking {
        fun scrobble(title: String, second: Int) = Scrobble(1_766_572_500_000 + second * 1000L, title, "Mara Quill", null)
        database.plays().add(listOf(Play(startedAt = 1_766_572_523_000, title = "a", artist = "Mara Quill", album = "x", path = "/m/a.mp3")))
        // Without the seconds, the first is the one Crate noted. The second is the song played once more.
        val file = listOf(scrobble("a", 0), scrobble("a", 60), scrobble("b", 0), scrobble("b", 0))
        assertEquals(3, history.import(file))
        assertEquals(0, history.import(file))
        val all = history.all()
        assertEquals(listOf("a", "a", "b", "b"), all.map { it.title }.sorted())
        assertNull(all.first { it.title == "b" }.heardMs)
        assertEquals(Ended.Unknown, all.first { it.title == "b" }.ended)
    }
}
