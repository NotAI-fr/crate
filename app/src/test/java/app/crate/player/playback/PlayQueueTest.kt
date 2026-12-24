package app.crate.player.playback

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Looper
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.test.utils.FakeMediaSourceFactory
import androidx.media3.test.utils.TestExoPlayerBuilder
import androidx.media3.test.utils.robolectric.RobolectricUtil
import androidx.test.core.app.ApplicationProvider
import app.crate.player.history.Known
import app.crate.player.library.Song
import app.crate.player.radio.autoplay
import java.io.File
import java.time.Duration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
class PlayQueueTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val scope = CoroutineScope(Dispatchers.Main + Job())
    private val songs = ('a'..'h').map { Song("/m/$it.mp3", 1, 1, title = "$it", durationMs = 10_000) }
    private val library = songs.associateBy { it.path }
    private lateinit var queue: PlayQueue
    private var stops = 0
    private var known = emptyMap<String, Known>()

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
        val queue = PlayQueue(player, scope, File(temp.root, "queue.json"), onStopped = { stops++ }, known = { known })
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
    fun aSongPlayedStraightAwayLeavesTheRestOfTheQueue() {
        queue.play(songs("abc"))
        val undo = queue.playNow(songs("f").single())
        settle()
        assertEquals("f", current)
        assertEquals("bc", next)

        undo()
        settle()
        assertEquals("a", current)
        assertEquals("bc", next)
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

        queue.toggleShuffle()
        settle()

        assertEquals("c", current)
        assertTrue(state.shuffled)
        assertEquals(before.toSet(), state.next.map { it.id }.toSet())
        assertEquals(5, state.next.size)

        queue.toggleShuffle()
        settle()
        assertFalse(state.shuffled)
        assertEquals("c", current)
        assertEquals(before, state.next.map { it.id })
    }

    @Test
    fun aKindOfShuffleTurnsItOnAndIsRemembered() {
        // Only c and f haven't been heard yet.
        known = "abdegh".associate { "/m/$it.mp3" to Known(lastAt = 1L) }
        queue.play(songs("abcdefgh"))
        queue.shuffleAs(ShuffleKind.Fresh)
        settle()
        assertTrue(state.shuffled)
        assertEquals("a", current)
        assertEquals(setOf('c', 'f'), next.take(2).toSet())

        assertEquals(ShuffleKind.Fresh, state.shuffleKind)
        // Another kind mixes again, and the normal order is still known.
        queue.shuffleAs(ShuffleKind.Smart)
        queue.toggleShuffle()
        settle()
        assertEquals("bcdefgh", next)
        assertFalse(state.shuffled)
        assertEquals(ShuffleKind.Smart, state.shuffleKind)
        // The next one is shuffled that way too.
        queue.shuffleAs(ShuffleKind.Fresh)
        queue.shuffle(songs("abcdefgh"))
        settle()
        assertEquals(setOf('c', 'f'), (current + next).take(2).toSet())
    }

    @Test
    fun aKindCanBeChosenWithoutAQueue() {
        queue.shuffleAs(ShuffleKind.Smart)
        assertEquals(ShuffleKind.Smart, state.shuffleKind)
        assertFalse(state.shuffled)
    }

    @Test
    fun turningShuffleOffSortsAShuffledFolderAndSongsAddedSince() {
        queue.shuffle(songs("abcdef"))
        queue.add(songs("g"))
        queue.playNext(songs("h"))
        waitUntilPlaying()
        val playing = current!!

        queue.toggleShuffle()
        settle()

        assertEquals(playing, current)
        assertEquals("h" + "abcdefg".replace(playing, ""), next)
        assertFalse(state.shuffled)
        assertTrue(state.playing)
    }

    @Test
    fun consumedSongsCanStillBeSeenAndPlayedAgain() {
        fun played() = state.played.joinToString("") { it.song.title }
        queue.toggleConsume()
        queue.play(songs("abcd"))
        settle()
        finishSong()
        finishSong()
        assertEquals("ab", played())
        assertEquals("c", current)
        assertEquals(0, state.index)

        queue.playAgain(state.played[0].id)
        settle()
        assertEquals("a", current)
        assertEquals("d", next)
        assertEquals("bc", played())

        // The very last song is still there to play again, also after a restart.
        finishSong()
        finishSong()
        assertTrue(state.entries.isEmpty())
        assertEquals("bcad", played())
        queue.save()
        val file = File(temp.root, "queue.json")
        RobolectricUtil.runMainLooperUntil { file.exists() && file.readText().contains("d.mp3") && file.readText().contains("\"songs\":[]") }
        queue.player.release()
        queue = newQueue()
        settle()
        assertEquals("bcad", played())
        queue.playAgain(state.played[3].id)
        settle()
        assertEquals("d", current)
        assertEquals("bca", played())

        val undo = queue.clear()
        settle()
        assertEquals("", played())
        undo()
        settle()
        assertEquals("d", current)
        assertEquals("bca", played())

        queue.play(songs("ef"))
        settle()
        assertEquals("", played())
    }

    @Test
    fun playedSongsThatStayInTheQueueArePlayedAgainInPlace() {
        queue.play(songs("abcd"), startAt = 2)
        settle()
        assertEquals("ab", state.played.joinToString("") { it.song.title })
        queue.playAgain(state.played[1].id)
        settle()
        assertEquals("b", current)
        assertEquals("cd", next)
    }

    @Test
    fun shuffleCanStillBeTurnedOffAfterARestart() {
        queue.play(songs("abcdefgh"), startAt = 1)
        queue.shuffleAs(ShuffleKind.Fresh)
        settle()
        val order = next
        queue.save()
        val file = File(temp.root, "queue.json")
        RobolectricUtil.runMainLooperUntil { file.exists() && file.readText().contains("normalPlaces") }
        queue.player.release()

        queue = newQueue()
        settle()
        assertEquals(order, next)
        assertEquals(ShuffleKind.Fresh, state.shuffleKind)
        queue.toggleShuffle()
        settle()
        assertEquals("b", current)
        assertEquals("cdefgh", next)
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
        queue.toggleShuffle()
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

    @Test
    fun stoppingKeepsTheQueueAndPlaceAndComesBackAfterARestart() {
        queue.play(songs("abc"), startAt = 1)
        waitUntilPlaying()
        queue.seekTo(4_000)
        settle()
        assertEquals(state.current!!.song.path, state.playingPath)
        val undo = queue.stop()
        settle()
        assertNull(state.playingPath)
        assertTrue(state.stopped)
        assertFalse(state.playing)
        assertEquals("b", current)
        assertEquals(Player.STATE_IDLE, queue.player.playbackState)
        assertEquals(1, stops)

        undo()
        waitUntilPlaying()
        assertFalse(state.stopped)
        assertTrue(queue.positionMs >= 4_000)

        queue.togglePlaying()
        queue.stop()
        queue.togglePlaying()
        waitUntilPlaying()
        assertEquals("b", current)
        assertFalse(state.stopped)
    }

    @Test
    fun stopsAfterThisSongOnlyOnce() {
        queue.play(songs("abc"))
        queue.toggleStopAfterThis()
        finishSong()
        settle()
        assertFalse(state.playing)
        assertFalse(state.stopAfterThis)
        assertEquals("b", current)

        queue.togglePlaying()
        finishSong()
        assertEquals("c", current)
        assertTrue(state.playing)

        queue.toggleStopAfterThis()
        finishSong()
        settle()
        assertEquals("a", current)
        assertFalse(state.playing)
    }

    @Test
    fun skippingForgetsToStopAfterTheSongAndConsumeStillRemovesIt() {
        queue.toggleConsume()
        queue.play(songs("abc"))
        queue.toggleStopAfterThis()
        queue.next()
        settle()
        assertFalse(state.stopAfterThis)

        queue.toggleStopAfterThis()
        finishSong()
        settle()
        assertEquals("c", current)
        assertEquals(1, state.entries.size)
    }

    @Test
    fun theSleepTimerPausesAndOneThatRanOutWhilePausedDoesNothing() {
        queue.play(songs("abc"))
        waitUntilPlaying()
        queue.setSleepTimer(15)
        assertTrue(state.sleepAt != null)
        queue.togglePlaying()
        // The clock moves on without the timer noticing, as in a phone that sleeps.
        SystemClock.setCurrentTimeMillis(SystemClock.uptimeMillis() + 16 * 60_000L)
        queue.togglePlaying()
        settle()
        assertTrue(state.playing)
        assertEquals(null, state.sleepAt)
    }

    @Test
    fun turningTheVolumeAllTheWayDownPausesOnlyWhenAsked() {
        queue.player.release()
        val audio = context.getSystemService(AudioManager::class.java)
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, 5, 0)
        val player = ExoPlayer.Builder(context, FakeMediaSourceFactory()).setDeviceVolumeControlEnabled(true).build()
        queue = PlayQueue(player, scope, File(temp.root, "volume.json"))
        scope.launch { queue.restore(library) }
        RobolectricUtil.runMainLooperUntil { queue.state.value != null }
        queue.play(songs)

        fun turnTo(volume: Int) {
            audio.setStreamVolume(AudioManager.STREAM_MUSIC, volume, 0)
            context.sendBroadcast(
                Intent("android.media.VOLUME_CHANGED_ACTION")
                    .putExtra("android.media.EXTRA_VOLUME_STREAM_TYPE", AudioManager.STREAM_MUSIC),
            )
            RobolectricUtil.runMainLooperUntil { player.deviceVolume == volume }
            settle()
        }
        turnTo(0)
        assertTrue(state.playing)
        turnTo(5)
        queue.pauseAtZeroVolume = true
        turnTo(1)
        assertTrue(state.playing)
        turnTo(0)
        assertFalse(state.playing)
        queue.togglePlaying()
        settle()
        assertTrue(state.playing)
    }

    // Radio and autoplay

    @Test
    fun aRadioFromTheSongThatIsPlayingDoesNotDisturbIt() {
        queue.play(songs("abcd"), startAt = 1)
        queue.toggleShuffle()
        settle()
        val playing = state.current
        val undo = queue.startRadio(songs("b").single(), songs("gh"))
        settle()
        assertEquals(playing, state.current)
        assertEquals("gh", next)
        assertFalse(state.shuffled)
        undo()
        settle()
        assertEquals("b", current)
        assertEquals("cd", next.toList().sorted().joinToString(""))

        queue.startRadio(songs("e").single(), songs("fg"))
        settle()
        assertEquals("e", current)
        assertEquals("fg", next)
    }

    /** Autoplay that always comes up with the same songs. */
    private fun autoplay(names: String, on: MutableStateFlow<Boolean> = MutableStateFlow(true)): List<Pair<String, List<String>>> {
        val asked = mutableListOf<Pair<String, List<String>>>()
        autoplay(scope, queue, on, flowOf(true)) { last, without ->
            asked += last.joinToString("") { it.title } to without.map { it.substringAfterLast('/').take(1) }
            songs(names)
        }
        return asked
    }

    @Test
    fun autoplayAddsSongsWhileTheLastOnePlays() {
        val asked = autoplay("gh")
        queue.play(songs("abc"))
        settle()
        assertEquals("bc", next)
        assertEquals(0, asked.size)
        queue.jumpTo(state.next.last().id)
        settle()
        assertEquals("c", current)
        assertEquals("gh", next)
        assertEquals(0, state.chosenNext)
        assertEquals(listOf("abc" to listOf("a", "b", "c")), asked)

        // What the user adds comes first, and moving a song makes it one of theirs.
        queue.add(songs("d"))
        settle()
        assertEquals("dgh", next)
        assertEquals(1, state.chosenNext)
        queue.moveAfter(state.next.last().id, state.next.first().id)
        settle()
        assertEquals("dhg", next)
        assertEquals(2, state.chosenNext)
        finishSong()
        assertEquals("d", current)
        assertTrue(state.playing)
    }

    @Test
    fun songsThatWereTakenOutDoNotComeBack() {
        val asked = autoplay("gh")
        queue.play(songs("a"))
        settle()
        assertEquals("gh", next)
        repeat(2) {
            queue.remove(state.next.first().id)
            settle()
        }
        queue.togglePlaying()
        settle()
        queue.togglePlaying()
        settle()
        assertEquals("", next)
        assertEquals(1, asked.size)
    }

    @Test
    fun autoplayLeavesTheEndAloneWhenTheUserPlannedIt() {
        val on = MutableStateFlow(true)
        val asked = autoplay("gh", on)
        queue.play(songs("ab"))
        queue.cycleRepeat()
        queue.jumpTo(state.entries.last().id)
        settle()
        assertEquals("", next)
        queue.cycleRepeat()
        queue.cycleRepeat()
        settle()
        assertEquals("gh", next)
        // Repeating starts again from what the user chose.
        queue.cycleRepeat()
        settle()
        assertEquals("", next)
        assertEquals(1, asked.size)

        queue.cycleRepeat()
        queue.play(songs("c"))
        queue.toggleStopAfterThis()
        settle()
        assertEquals("", next)
        assertEquals(1, asked.size)
    }

    @Test
    fun switchingAutoplayOffTakesItsSongsOut() {
        val on = MutableStateFlow(true)
        autoplay("gh", on)
        queue.play(songs("a"))
        settle()
        queue.add(songs("b"))
        settle()
        assertEquals("bgh", next)
        on.value = false
        settle()
        assertEquals("b", next)
    }

    @Test
    fun autoplayedSongsAreStillKnownAfterClosingTheApp() {
        autoplay("gh")
        queue.play(songs("a"))
        settle()
        queue.add(songs("b"))
        settle()
        queue.save()
        val file = File(temp.root, "queue.json")
        RobolectricUtil.runMainLooperUntil { file.exists() && file.readText().contains("[false,false,true,true]") }
        queue.player.release()
        queue = newQueue()
        assertEquals("bgh", next)
        assertEquals(1, state.chosenNext)
    }
}
