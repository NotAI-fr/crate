package app.crate.player.playback

import android.content.Context
import android.content.Intent
import android.media.audiofx.AudioEffect
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch

/**
 * Tells equaliser apps, such as Wavelet, which sound is Crate's, from when music starts until it is
 * stopped. Not at every pause, or they would let go and take hold again each time.
 */
@OptIn(UnstableApi::class)
fun announceToEqualisers(context: Context, scope: CoroutineScope, player: ExoPlayer, state: StateFlow<QueueState?>) {
    // The player gets its number a moment after it is made.
    val session = MutableStateFlow(player.audioSessionId)
    player.addListener(object : Player.Listener {
        override fun onAudioSessionIdChanged(audioSessionId: Int) {
            session.value = audioSessionId
        }
    })
    fun tell(action: String, id: Int) = context.sendBroadcast(
        Intent(action)
            .putExtra(AudioEffect.EXTRA_AUDIO_SESSION, id)
            .putExtra(AudioEffect.EXTRA_PACKAGE_NAME, context.packageName)
            .putExtra(AudioEffect.EXTRA_CONTENT_TYPE, AudioEffect.CONTENT_TYPE_MUSIC),
    )
    scope.launch {
        var open = C.AUDIO_SESSION_ID_UNSET
        combine(state.filterNotNull(), session, ::Pair).collect { (queue, id) ->
            val wanted = if (queue.stopped || !queue.playing && open == C.AUDIO_SESSION_ID_UNSET) C.AUDIO_SESSION_ID_UNSET else id
            if (wanted == open) return@collect
            if (open != C.AUDIO_SESSION_ID_UNSET) tell(AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION, open)
            if (wanted != C.AUDIO_SESSION_ID_UNSET) tell(AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION, wanted)
            open = wanted
        }
    }
}
