package app.crate.player.playback

import android.app.Application
import android.content.Intent
import android.media.audiofx.AudioEffect
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.test.utils.TestExoPlayerBuilder
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class EqualisersTest {
    private val context: Application = ApplicationProvider.getApplicationContext()
    private val scope = CoroutineScope(Dispatchers.Main + Job())
    private val player: ExoPlayer = TestExoPlayerBuilder(context).build()
    private val state = MutableStateFlow<QueueState?>(null)

    @After
    fun tearDown() {
        scope.cancel()
        player.release()
    }

    private fun settle() = repeat(3) {
        shadowOf(player.playbackLooper).idle()
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun told(): List<Pair<String?, Int>> = shadowOf(context).broadcastIntents
        .filter { it.hasExtra(AudioEffect.EXTRA_AUDIO_SESSION) }
        .map { it.also(::checkSender).action to it.getIntExtra(AudioEffect.EXTRA_AUDIO_SESSION, 0) }

    private fun checkSender(told: Intent) = assertEquals(context.packageName, told.getStringExtra(AudioEffect.EXTRA_PACKAGE_NAME))

    private fun now(queue: QueueState) {
        state.value = queue
        settle()
    }

    @Test
    fun theyHearAboutMusicUntilItIsStopped() {
        player.audioSessionId = 7
        settle()
        announceToEqualisers(context, scope, player, state)
        now(QueueState())
        assertEquals(emptyList<Any>(), told())

        val opened = AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION
        val closed = AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION
        now(QueueState(playing = true))
        now(QueueState(playing = false))
        now(QueueState(playing = true, index = 1))
        assertEquals(listOf(opened to 7), told())
        player.audioSessionId = 8
        settle()
        assertEquals(listOf(opened to 7, closed to 7, opened to 8), told())
        now(QueueState(stopped = true))
        now(QueueState(stopped = true, index = 1))
        assertEquals(listOf(opened to 7, closed to 7, opened to 8, closed to 8), told())
        now(QueueState(playing = true))
        assertEquals(opened to 8, told().last())
        assertEquals(5, told().size)
    }
}
