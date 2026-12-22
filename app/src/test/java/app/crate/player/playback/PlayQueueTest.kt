package app.crate.player.playback

import android.content.Context
import android.net.Uri
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.test.utils.FakeMediaSourceFactory
import androidx.media3.test.utils.TestExoPlayerBuilder
import androidx.media3.test.utils.robolectric.RobolectricUtil
import androidx.test.core.app.ApplicationProvider
import app.crate.player.library.Song
import java.io.File
import java.time.Duration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.junit.After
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

@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class)
class PlayQueueTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val scope = CoroutineScope(Dispatchers.Main + Job())
    private val songs = ('a'..'h').map { Song("/m/$it.mp3", 1, 1, title = "$it", durationMs = 10_000) }
    private val library = songs.associateBy { it.path }
    private lateinit var queue: PlayQueue

    private val state get() = queue.state.value!!
    private val current get() = state.current?.song?.title
    private val next get() = state.next.joinToString("") { it.song.title }

    @Before
    fun setUp() {
        queue = newQueue()
    }

    @After
    fun tearDown() {
        scope.cancel()
        queue.player.release()
    }

    private fun newQueue(): PlayQueue {
        val player = TestExoPlayerBuilder(context).setMediaSourceFactory(FakeMediaSourceFactory()).build()
        val queue = PlayQueue(player, scope, File(temp.root, "queue.json"), artwork = { null as Uri? })
        scope.launch { queue.restore(library) }
        RobolectricUtil.runMainLooperUntil { queue.state.value != null }
        return queue
    }

    private fun songs(names: String) = names.map { name -> songs.first { it.title == "$name" } }

    private fun settle() = shadowOf(Looper.getMainLooper()).idle()

    /** Plays to the end of the current song. */
    private fun finishSong() {
        val id = state.current!!.id
        waitUntilPlaying()
        queue.player.seekTo(queue.player.duration - 100)
        RobolectricUtil.runMainLooperUntil { state.current?.id != id || !state.playing }
        settle()
    }

    private fun waitUntilPlaying() = RobolectricUtil.runMainLooperUntil { queue.player.isPlaying }

    @Test
    fun playReplacesTheQueueAndUndoBringsItBack() {
        queue.play(songs("abc"), startAt = 1)
        settle()
        assertEquals("b", current)
        assertEquals("c", next)
        assertTrue(state.playing)

        val undo = queue.play(songs("de"))
        settle()
        assertEquals("d", current)

        undo()
        settle()
        assertEquals("b", current)
        assertEquals("c", next)
        assertTrue(state.playing)
    }

    @Test
    fun addGoesToTheEndAndPlayNextRightAfterTheSong() {
        queue.play(songs("ab"))
        val undoAdd = queue.add(songs("cd"))
        val undoNext = queue.playNext(songs("ef"))
        settle()
        assertEquals("a", current)
        assertEquals("efbcd", next)

        undoAdd()
        settle()
        assertEquals("efb", next)
        undoNext()
        settle()
        assertEquals("b", next)
    }

    @Test
    fun addingToAnEmptyQueueDoesNotStartPlaying() {
        queue.add(songs("ab"))
        settle()
        assertEquals("a", current)
        assertFalse(state.playing)

        queue.togglePlaying()
        waitUntilPlaying()
    }

    @Test
    fun shuffleKeepsTheSongThatIsPlayingAndEveryOtherSong() {
        queue.play(songs("abcdefgh"), startAt = 2)
        settle()
        val before = state.next.map { it.id }

        queue.shuffleUpcoming()
        settle()

        assertEquals("c", current)
        assertTrue(state.shuffled)
        assertEquals(before.toSet(), state.next.map { it.id }.toSet())
        assertEquals(5, state.next.size)
    }

    @Test
    fun consumeRemovesFinishedAndSkippedSongs() {
        queue.toggleConsume()
        queue.play(songs("abcd"))
        settle()

        finishSong()
        assertEquals("b", current)
        assertEquals(3, state.entries.size)

        queue.next()
        settle()
        assertEquals("c", current)
        assertEquals(2, state.entries.size)

        // There is nothing to go back to, so previous starts the song again.
        queue.player.seekTo(2000)
        queue.player.seekToPrevious()
        settle()
        assertEquals("c", current)
        assertEquals(0, queue.positionMs)
    }

    @Test
    fun consumeLeavesAnEmptyQueueAfterTheLastSong() {
        queue.toggleConsume()
        queue.play(songs("a"))
        settle()
        waitUntilPlaying()
        queue.player.seekTo(queue.player.duration - 100)
        RobolectricUtil.runMainLooperUntil { state.entries.isEmpty() }
        settle()
        assertFalse(state.playing)

        queue.play(songs("b"))
        waitUntilPlaying()
        assertEquals("b", current)
    }

    @Test
    fun aFinishedQueueWaitsAtItsStartAndContinuesWithAddedSongs() {
        queue.play(songs("ab"), startAt = 1)
        settle()
        waitUntilPlaying()
        queue.player.seekTo(queue.player.duration - 100)
        RobolectricUtil.runMainLooperUntil { !state.playing }
        settle()
        assertEquals("a", current)
        assertEquals("b", next)

        queue.add(songs("c"))
        settle()
        assertEquals("c", current)
        queue.togglePlaying()
        waitUntilPlaying()
        assertEquals("c", current)
    }

    @Test
    fun repeatCyclesAndConsumeWinsOverRepeatAll() {
        fun repeat() = settle().let { state.repeat }
        queue.cycleRepeat()
        assertEquals(Repeat.All, repeat())
        queue.toggleConsume()
        assertEquals(Repeat.Off, repeat())
        queue.cycleRepeat()
        assertEquals(Repeat.One, repeat())
        queue.cycleRepeat()
        assertEquals(Repeat.Off, repeat())
    }

    @Test
    fun repeatAllStartsAgainFromTheTop() {
        queue.cycleRepeat()
        queue.play(songs("ab"), startAt = 1)
        settle()
        finishSong()
        assertEquals("a", current)
        assertTrue(state.playing)
    }

    @Test
    fun removeMoveAndClearCanBeUndone() {
        queue.play(songs("abcd"))
        settle()
        val undoRemove = queue.remove(state.next[1].id)
        settle()
        assertEquals("bd", next)
        undoRemove()
        settle()
        assertEquals("bcd", next)

        queue.moveAfter(state.next[0].id, state.next[1].id)
        settle()
        assertEquals("cbd", next)
        queue.moveAfter(state.next[2].id, null)
        settle()
        assertEquals("dcb", next)

        val undoClear = queue.clear()
        settle()
        assertTrue(state.entries.isEmpty())
        assertFalse(state.playing)
        undoClear()
        settle()
        assertEquals("a", current)
        assertEquals("dcb", next)
        waitUntilPlaying()
    }

    @Test
    fun theSameSongCanBeQueuedTwice() {
        queue.play(songs("aa"))
        settle()
        assertEquals(2, state.entries.map { it.id }.toSet().size)
        queue.jumpTo(state.next[0].id)
        settle()
        assertEquals(1, state.index)
    }

    @Test
    fun theQueuePositionAndModesSurviveARestart() {
        queue.play(songs("abcd"), startAt = 2)
        queue.cycleRepeat()
        queue.shuffleUpcoming()
        waitUntilPlaying()
        queue.togglePlaying()
        queue.player.seekTo(4000)
        settle()
        queue.save()
        val file = File(temp.root, "queue.json")
        RobolectricUtil.runMainLooperUntil { file.exists() && file.readText().contains("\"position\":4000") }
        queue.player.release()

        queue = newQueue()
        settle()

        assertEquals("c", current)
        assertEquals("d", next)
        assertEquals(4000, queue.positionMs)
        assertEquals(Repeat.All, state.repeat)
        assertTrue(state.shuffled)
        assertFalse(state.playing)
        assertTrue(queue.player.playbackState != Player.STATE_IDLE)
    }

    @Test
    fun songsThatHaveGoneAreLeftOutOfTheSavedQueue() {
        File(temp.root, "queue.json").writeText(
            """{"songs":["/m/a.mp3","/m/gone.mp3","/m/b.mp3","/m/c.mp3"],"index":2,"position":3000,
               "shuffled":false,"consume":true,"finished":false,"repeat":"Off"}""",
        )
        queue.player.release()
        queue = newQueue()
        settle()
        // Consume is on, so the song before the current one leaves the queue as well.
        assertEquals("b", current)
        assertEquals("c", next)
        assertEquals(3000, queue.positionMs)
    }

    @Test
    fun aDamagedSavedQueueStartsEmpty() {
        File(temp.root, "queue.json").writeText("{\"songs\":[")
        queue.player.release()
        queue = newQueue()
        assertTrue(state.entries.isEmpty())
        assertEquals(C.INDEX_UNSET.coerceAtLeast(0), state.index)
    }
}
