package app.crate.player.playback

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.Clock
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.test.utils.FakeMediaSourceFactory
import androidx.media3.test.utils.TestExoPlayerBuilder
import androidx.test.core.app.ApplicationProvider
import app.crate.player.library.Song
import app.crate.player.settings.Loudness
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
class SoundTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val scope = CoroutineScope(Dispatchers.Main + Job())
    private val songs = "abcd".map { Song("/m/$it.mp3", 1, 1, title = "$it", durationMs = 10_000) }
    private lateinit var player: ExoPlayer
    private lateinit var queue: PlayQueue
    private lateinit var sound: Sound
    private var tail: ExoPlayer? = null
    private val tailPlayed = mutableListOf<String>()

    private val current get() = queue.state.value!!.current?.song?.title

    private fun newPlayer() = TestExoPlayerBuilder(context).setMediaSourceFactory(FakeMediaSourceFactory()).setClock(Clock.DEFAULT).build()

    @Before
    fun setUp() {
        player = newPlayer()
        queue = PlayQueue(player, scope, File(temp.root, "queue.json"))
        scope.launch { queue.restore(songs.associateBy { it.path }) }
        runUntil { queue.state.value != null }
        sound = Sound(player, scope, volumeOf = { song, _ -> if (song.title == "a") 0.5f else 0.25f }) {
            val made = newPlayer()
            tail = made
            made.addListener(object : Player.Listener {
                override fun onVolumeChanged(volume: Float) {
                    if (volume > 0) tailPlayed += made.currentMediaItem!!.songOrNull!!.title
                }
            })
            Tail(made) { 0 }
        }
    }

    @After
    fun tearDown() {
        sound.release()
        scope.cancel()
        player.release()
    }

    private fun settle() = shadowOf(Looper.getMainLooper()).idle()

    /** Moves the clock in small steps, and lets the players keep up with it however busy the computer is. */
    private fun runUntil(condition: () -> Boolean) {
        repeat(6000) {
            if (condition()) return
            for (each in listOfNotNull(player, tail)) shadowOf(each.playbackLooper).idle()
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(5))
        }
        throw AssertionError("Nothing happened for 30 seconds")
    }

    private fun playUntilNext() {
        val before = current
        runUntil { player.isPlaying }
        player.seekTo(player.duration - 6000)
        runUntil { current != before }
    }

    /** Right when it goes on to the next song. A moment later, the test's clocks may already be past the blend. */
    private fun onNext(action: () -> Unit) = player.addListener(object : Player.Listener {
        override fun onMediaItemTransition(item: MediaItem?, reason: Int) {
            if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_SEEK) {
                player.removeListener(this)
                action()
            }
        }
    })

    @Test
    fun songsAreEvenedOut() {
        queue.play(songs)
        settle()
        assertEquals(1f, player.volume)
        sound.loudness = Loudness.PerSong
        settle()
        assertEquals(0.5f, player.volume)
        queue.next()
        settle()
        assertEquals(0.25f, player.volume)
        sound.loudness = Loudness.Off
        settle()
        assertEquals(1f, player.volume)
    }

    @Test
    fun cratesOwnVolumeComesOnTopAndLeavesThePhonesAlone() {
        val audio = context.getSystemService(AudioManager::class.java)
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, 7, 0)
        sound.own = 0.5f
        queue.play(songs)
        settle()
        assertEquals(0.5f, player.volume)
        sound.loudness = Loudness.PerSong
        settle()
        assertEquals(0.25f, player.volume)
        sound.own = 1f
        assertEquals(0.5f, player.volume)
        assertEquals(7, audio.getStreamVolume(AudioManager.STREAM_MUSIC))
        assertEquals(1f, volumeFrom(100))
        assertEquals(0.25f, volumeFrom(50))
        assertEquals(0f, volumeFrom(0))
    }

    @Test
    fun blendedSongsStayAsQuietAsTheRest() {
        sound.own = 0.5f
        sound.crossfadeMs = 2000
        queue.play(songs)
        var volumes: Pair<Float, Float>? = null
        onNext { volumes = player.volume to tail!!.volume }
        playUntilNext()
        assertEquals(0f to 0.5f, volumes)
        runUntil { player.volume == 0.5f }
        assertEquals(0, tail!!.mediaItemCount)
    }

    @Test
    fun theEndOfASongIsHeardUnderTheNext() {
        sound.crossfadeMs = 2000
        queue.play(songs)
        var volumes: Pair<Float, Float>? = null
        onNext { volumes = player.volume to tail!!.volume }
        playUntilNext()
        assertEquals("b", current)
        assertEquals(0f to 1f, volumes)
        assertEquals(setOf("a"), tailPlayed.toSet())
        runUntil { player.volume == 1f }
        assertEquals(0, tail!!.mediaItemCount)
        assertEquals("b", current)
        // The queue is as it would be without blending.
        assertEquals(listOf("c", "d"), queue.state.value!!.next.map { it.song.title })
    }

    @Test
    fun pausingAlsoPausesTheEndAndSkippingEndsIt() {
        sound.crossfadeMs = 2000
        queue.play(songs)
        onNext { queue.togglePlaying() }
        playUntilNext()
        settle()
        assertFalse(tail!!.playWhenReady)
        queue.togglePlaying()
        settle()
        assertTrue(tail!!.playWhenReady)
        queue.next()
        settle()
        assertEquals("c", current)
        assertEquals(0, tail!!.mediaItemCount)
        assertEquals(1f, player.volume)
    }

    @Test
    fun nothingIsBlendedAtTheEndOrWhenStoppingAfterThis() {
        sound.crossfadeMs = 2000
        queue.play(songs.take(2))
        queue.toggleStopAfterThis()
        playUntilNext()
        assertFalse(queue.state.value!!.playing)
        queue.togglePlaying()
        runUntil { player.isPlaying }
        player.seekTo(player.duration - 6000)
        runUntil { !queue.state.value!!.playing }
        assertEquals(emptyList<String>(), tailPlayed)
    }

    @Test
    fun consumeWorksWithBlending() {
        sound.crossfadeMs = 2000
        queue.play(songs)
        queue.toggleConsume()
        playUntilNext()
        settle()
        assertEquals(listOf("b", "c", "d"), queue.state.value!!.entries.map { it.song.title })
        runUntil { player.volume == 1f }
        assertEquals("b", current)
    }

    @Test
    fun musicCarriesOnWhenBluetoothComesBack() {
        fun lose() {
            runUntil { player.isPlaying }
            context.sendBroadcast(Intent(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
            runUntil { !player.playWhenReady }
        }
        player.setHandleAudioBecomingNoisy(true)
        queue.play(songs)
        lose()
        queue.reconnected()
        assertFalse(player.playWhenReady)

        queue.resumeOnReconnect = true
        queue.togglePlaying()
        lose()
        queue.reconnected()
        assertTrue(player.playWhenReady)
        // Not when the user paused it.
        queue.togglePlaying()
        queue.reconnected()
        assertFalse(player.playWhenReady)
    }

    @Test
    fun replayGainTagsAreRead() {
        val tags = mapOf("REPLAYGAIN_TRACK_GAIN" to listOf("-6.02 dB"), "REPLAYGAIN_ALBUM_GAIN" to listOf("-12,04 dB"))
        assertEquals(0.5f, volumeFrom(tags, Loudness.PerSong), 0.001f)
        assertEquals(0.25f, volumeFrom(tags, Loudness.PerAlbum), 0.001f)
        assertEquals(1f, volumeFrom(tags, Loudness.Off))
        assertEquals(0.5f, volumeFrom(tags - "REPLAYGAIN_ALBUM_GAIN", Loudness.PerAlbum), 0.001f)
        assertEquals(1f, volumeFrom(mapOf("REPLAYGAIN_TRACK_GAIN" to listOf("+3.1 dB")), Loudness.PerSong))
        assertEquals(1f, volumeFrom(emptyMap(), Loudness.PerSong))
        assertEquals(0.5f, volumeFrom(mapOf("R128_TRACK_GAIN" to listOf("-2821")), Loudness.PerSong), 0.001f)
    }
}
