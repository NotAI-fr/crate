package app.crate.player.playback

import android.content.Context
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.test.utils.TestExoPlayerBuilder
import androidx.media3.test.utils.robolectric.RobolectricUtil
import androidx.test.core.app.ApplicationProvider
import app.crate.player.library.Song
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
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

/** Plays real files, because what the player does with a changed one is what matters here. */
@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class)
class ChangedFilesTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val scope = CoroutineScope(Dispatchers.Main + Job())
    private lateinit var queue: PlayQueue
    private var library = emptyMap<String, Song>()
    private var version = 1L
    private val transitions = mutableListOf<Int>()
    private val skipped = mutableListOf<Song>()

    private val state get() = queue.state.value!!

    /** Silence, written under another name first, like most programs that save music. */
    private fun save(name: String, seconds: Int, title: String = name): Song {
        val size = seconds * 8000
        val wav = ByteBuffer.allocate(44 + size).order(ByteOrder.LITTLE_ENDIAN)
            .put("RIFF".toByteArray()).putInt(36 + size).put("WAVEfmt ".toByteArray()).putInt(16)
            .putShort(1).putShort(1).putInt(4000).putInt(8000).putShort(2).putShort(16)
            .put("data".toByteArray()).putInt(size)
        val half = File(temp.root, "half").apply { writeBytes(wav.array()) }
        val file = File(temp.root, "$name.wav")
        half.renameTo(file)
        return Song(file.path, file.length(), version++, title, durationMs = seconds * 1000L).also { library = library + (it.path to it) }
    }

    @Before
    fun setUp() {
        val player = TestExoPlayerBuilder(context).setMediaSourceFactory(DefaultMediaSourceFactory(context)).build()
        queue = PlayQueue(player, scope, File(temp.root, "queue.json"))
        scope.launch { queue.restore(emptyMap()) }
        scope.launch { queue.unplayable.collect { skipped += it } }
        RobolectricUtil.runMainLooperUntil { queue.state.value != null }
        player.addListener(object : Player.Listener {
            override fun onMediaItemTransition(item: androidx.media3.common.MediaItem?, reason: Int) {
                transitions += reason
            }
        })
    }

    @After
    fun tearDown() {
        scope.cancel()
        queue.player.release()
    }

    private fun settle() = shadowOf(Looper.getMainLooper()).idle()

    private fun play(vararg songs: Song) {
        queue.play(songs.toList())
        waitUntilPlaying()
        transitions.clear()
    }

    private fun waitUntilPlaying() = RobolectricUtil.runMainLooperUntil { queue.player.isPlaying && queue.player.duration > 0 }

    private fun follow() {
        queue.follow(library)
        settle()
    }

    @Test
    fun aSongThatIsCutWhilePlayingIsShortAtOnce() {
        play(save("a", 60), save("b", 60))
        queue.seekTo(5000)
        waitUntilPlaying()
        // Written over in place, the way adb and some file managers do.
        val old = File(temp.root, "a.wav")
        val new = save("cut", 20)
        old.writeBytes(File(new.path).readBytes())
        library = library + (old.path to new.copy(path = old.path))
        follow()

        assertEquals(20_000, state.current!!.song.durationMs)
        RobolectricUtil.runMainLooperUntil { queue.player.isPlaying && queue.player.duration == 20_000L }
        assertTrue("${queue.positionMs}", queue.positionMs in 5000..7000)
        assertTrue(queue.isIntact)
        assertEquals(0, state.index)
        assertTrue(transitions.isEmpty())
    }

    @Test
    fun aSongThatIsCutBeforeWhereItPlaysFinishesAndIsShortTheNextTime() {
        play(save("a", 60), save("b", 60))
        queue.seekTo(30_000)
        waitUntilPlaying()
        save("a", 20, "Cut")
        follow()

        assertEquals("Its name follows at once", "Cut", state.current!!.song.title)
        assertEquals(60_000, state.current!!.song.durationMs)
        assertEquals(60_000, queue.player.duration)
        assertTrue(transitions.isEmpty())
        assertFalse(queue.isIntact)

        queue.next()
        settle()
        assertTrue(queue.isIntact)
        assertEquals(20_000, state.entries[0].song.durationMs)
        queue.previousSong()
        waitUntilPlaying()
        assertEquals(20_000, queue.player.duration)
    }

    @Test
    fun jumpingInASongThatWasCutUsesTheNewFile() {
        play(save("a", 60), save("b", 60))
        queue.seekTo(30_000)
        waitUntilPlaying()
        save("a", 20)
        follow()

        queue.seekTo(10_000)
        RobolectricUtil.runMainLooperUntil { queue.player.isPlaying && queue.player.duration == 20_000L }
        assertTrue(queue.positionMs in 10_000..12_000)
        assertEquals(20_000, state.current!!.song.durationMs)
        assertTrue(transitions.isEmpty())
    }

    @Test
    fun aPausedSongThatIsCutUsesTheNewFileAtTheSamePlace() {
        play(save("a", 60), save("b", 60))
        queue.seekTo(5000)
        queue.togglePlaying()
        settle()
        save("a", 20)
        follow()

        RobolectricUtil.runMainLooperUntil { queue.player.duration == 20_000L }
        assertTrue(queue.positionMs in 5000..6000)
        assertFalse(state.playing)
        assertEquals(0, state.index)
        assertEquals(20_000, state.current!!.song.durationMs)
    }

    @Test
    fun theNextSongIsReadAgainEvenWhenItWasReady() {
        play(save("a", 20), save("b", 60))
        // Long enough for the player to get the next one ready.
        RobolectricUtil.runMainLooperUntil { queue.positionMs > 3000 }
        save("b", 30)
        follow()

        assertEquals(30_000, state.entries[1].song.durationMs)
        assertTrue(transitions.isEmpty())
        queue.next()
        waitUntilPlaying()
        assertEquals(30_000, queue.player.duration)
    }

    @Test
    fun aRepeatedSongIsShortTheSecondTime() {
        play(save("a", 60))
        repeat(2) { queue.cycleRepeat() }
        assertEquals(Repeat.One, state.repeat)
        queue.seekTo(30_000)
        waitUntilPlaying()
        save("a", 20)
        follow()
        RobolectricUtil.runMainLooperUntil { queue.isIntact }
        RobolectricUtil.runMainLooperUntil { queue.player.isPlaying && queue.player.duration == 20_000L }
        assertTrue(queue.positionMs < 2000)
        assertTrue(skipped.isEmpty())
    }

    @Test
    fun undoBringsBackTheSongsAsTheyAreNow() {
        play(save("a", 60), save("b", 60))
        val undo = queue.play(listOf(save("c", 60)))
        settle()
        save("a", 20)
        follow()
        undo()
        waitUntilPlaying()
        assertEquals(20_000, state.current!!.song.durationMs)
    }

    @Test
    fun songsThatWereDeletedAreSkipped() {
        val songs = listOf(save("a", 5), save("b", 5), save("c", 5), save("d", 5))
        File(songs[1].path).delete()
        File(songs[2].path).delete()
        play(*songs.toTypedArray())
        RobolectricUtil.runMainLooperUntil { state.current!!.song.title == "d" && queue.player.isPlaying }
        assertEquals(listOf("b", "c"), skipped.map { it.title })
    }

    @Test
    fun aDeletedLastSongIsTheEndOfTheQueue() {
        val songs = listOf(save("a", 5), save("b", 5), save("c", 5))
        File(songs[2].path).delete()
        play(*songs.toTypedArray())
        queue.jumpTo(state.entries[2].id)
        RobolectricUtil.runMainLooperUntil { skipped.isNotEmpty() }
        settle()
        assertFalse(state.playing)
        assertEquals("a", state.current!!.song.title)
        // It isn't stuck: another song can be chosen, and played.
        queue.next()
        RobolectricUtil.runMainLooperUntil { queue.player.playbackState == Player.STATE_READY }
        queue.togglePlaying()
        waitUntilPlaying()
        assertEquals("b", state.current!!.song.title)
    }

    @Test
    fun afterTooManyDeletedSongsAnotherOnePlaysAtOnce() {
        val songs = "abcdefgh".map { save("$it", 5) }
        songs.subList(1, 7).forEach { File(it.path).delete() }
        play(*songs.toTypedArray())
        queue.next()
        RobolectricUtil.runMainLooperUntil { skipped.size == 5 }
        settle()
        assertEquals("f", state.current!!.song.title)
        assertFalse(state.playing)
        queue.jumpToFirst()
        waitUntilPlaying()
        assertEquals("a", state.current!!.song.title)
    }

    /** The way the notification does it, past the queue. */
    private fun PlayQueue.jumpToFirst() = player.seekTo(0, 0)
}
