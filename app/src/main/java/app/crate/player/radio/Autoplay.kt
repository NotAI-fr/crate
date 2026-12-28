package app.crate.player.radio

import app.crate.player.library.Song
import app.crate.player.playback.PlayQueue
import app.crate.player.playback.QueueState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Lets the music go on when the queue ends. The songs are added while the last one is playing, so that they can
 * be seen, changed and crossfaded into like any others.
 *
 * @param ready turns true once there are enough songs to choose from.
 */
fun autoplay(
    scope: CoroutineScope,
    queue: PlayQueue,
    on: Flow<Boolean>,
    ready: Flow<Boolean>,
    after: suspend (last: List<Song>, without: List<String>) -> List<Song>,
) {
    scope.launch {
        on.distinctUntilChanged().collect { if (!it) queue.dropAutoplayed() }
    }
    scope.launch {
        // Taking the songs out again is a way of saying no, for as long as this song lasts.
        var done: String? = null
        combine(queue.state.filterNotNull(), on, ready) { state, isOn, isReady -> state.takeIf { isOn && isReady && it.isEnding }?.current?.id }
            .distinctUntilChanged()
            .collectLatest { last ->
                if (last == null || last == done) return@collectLatest
                val heard = queue.state.value?.heard() ?: return@collectLatest
                queue.carryOn(last, after(heard.takeLast(LIKE), heard.takeLast(LATELY).map { it.path }))
                done = last
            }
    }
}

private fun QueueState.heard(): List<Song> = (played + listOfNotNull(current)).map { it.song }

/** One song says little about what the user is in the mood for, and with only a few it soon wanders off. */
private const val LIKE = 10
private const val LATELY = 300
