package app.crate.player.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.crate.player.R
import app.crate.player.library.Song
import app.crate.player.playback.PlayQueue
import app.crate.player.radio.Progress
import app.crate.player.radio.Radio
import app.crate.player.radio.Sounds
import app.crate.player.radio.Tuned
import app.crate.player.settings.Analyse
import app.crate.player.settings.RadioChoice
import app.crate.player.settings.Settings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val NOTICED_MS = 400L

/** Starts a radio, or says why there is none. */
class Tuner(
    private val queue: PlayQueue,
    private val radio: Radio,
    private val scope: CoroutineScope,
    private val announce: Announce,
    private val insist: Announce,
    /** Shows a message until this is cancelled. */
    private val keepSaying: suspend (String) -> Unit,
    private val onTooSoon: (Song) -> Unit,
) {
    private var tuning: Job? = null

    fun tuneTo(song: Song) {
        // The last one that was asked for counts.
        tuning?.cancel()
        tuning = scope.launch {
            // A song that isn't analysed yet takes a while, and without a word it would look as if nothing happened.
            val waiting = launch {
                delay(NOTICED_MS)
                keepSaying("Analysing ${song.title} for its radio")
            }
            val found = try {
                radio.from(song)
            } finally {
                waiting.cancel()
            }
            when (found) {
                is Tuned.In -> announce("Radio from ${song.title}", queue.startRadio(song, found.songs))
                Tuned.NotYet -> onTooSoon(song)
                Tuned.Nothing -> insist("No radio for ${song.title}, it can't be analysed", null)
            }
        }
    }
}

@Composable
fun RadioNotReadySheet(song: Song, sounds: Sounds, onStart: () -> Unit, onClosed: () -> Unit) {
    val progress by sounds.progress.collectAsState()
    val ready = progress?.isEnough == true
    BottomSheet(onClosed, header = { SheetHeader(if (ready) "Radio is ready" else "Radio isn't ready yet", song.title) { IconTile(R.drawable.ic_radio) } }) { close ->
        Explanation(
            "Radio plays songs that sound like the one you picked. For that, Crate listens through each of your songs once, " +
                "without playing them out loud. " +
                if (ready) "It knows enough of them now." else "Until then it knows too few to choose from.",
        )
        progress?.let { AnalysisProgress(it) }
        Row(Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp)) {
            if (ready) {
                BigButton("Start radio", R.drawable.ic_radio, CircleShape, main = true) { close(onStart) }
            } else if (progress?.working == true) {
                BigButton("OK", R.drawable.ic_check, CircleShape, main = true) { close {} }
            } else {
                BigButton("Analyse now", R.drawable.ic_radio, CircleShape, main = true, onClick = sounds::workNow)
            }
        }
    }
}

@Composable
private fun AnalysisProgress(progress: Progress) = Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
    Text("${progress.analysed} of ${songs(progress.songs)} analysed", style = MaterialTheme.typography.bodyLarge)
    LinearProgressIndicator(
        { if (progress.songs == 0) 0f else 1 - progress.left / progress.songs.toFloat() },
        Modifier.fillMaxWidth().padding(top = 8.dp),
    )
}

private val Analyse.label
    get() = when (this) {
        Analyse.Charging -> "While charging"
        Analyse.Always -> "Any time"
        Analyse.Never -> "Never"
    }

@Composable
fun RadioSettings(settings: Settings, sounds: Sounds) {
    val behaviour by settings.behaviour.collectAsState()
    val progress by sounds.progress.collectAsState()
    SectionTitle("Radio and autoplay")
    SwitchRow("Autoplay", "When the queue ends, carries on with songs that sound like the last ones", behaviour.autoplay) {
        settings.changeBehaviour { copy(autoplay = it) }
    }
    TitledChoices("Analyse songs", Analyse.entries, behaviour.analyse, Analyse::label, "Once for each song, on this device. Radio and autoplay need it.") {
        settings.changeBehaviour { copy(analyse = it) }
        if (it == Analyse.Never) sounds.stopNow()
    }
    val now = progress ?: return
    AnalysisProgress(now)
    // For the user, reading the songs in two ways is one thing.
    var left = now.left
    var working = now.working
    sounds.styles?.let { styles ->
        val comparison = styles.progress.collectAsState().value ?: return
        left += comparison.left
        working = working || comparison.working
        if (comparison.isNearlyDone) {
            TitledChoices(
                "Compare radios", RadioChoice.entries, behaviour.radio, { "Radio ${it.name}" },
                "Two ways to choose the songs, also for autoplay. Try both for a while, starting with the same songs.",
            ) { settings.changeBehaviour { copy(radio = it) } }
        } else {
            Explanation("Preparing Radio A and Radio B: ${comparison.analysed} of ${songs(comparison.songs)}. After that you can compare them here.")
        }
    }
    ItemRow(
        when {
            working -> "Analysing your songs"
            left > 0 -> "Analyse now"
            else -> "All songs are analysed"
        },
        when {
            working -> "You can keep using Crate"
            left > 0 && behaviour.analyse == Analyse.Never -> "Takes a while. Keep Crate open."
            left > 0 -> "Takes a while. Keep Crate open, or leave it to go on by itself."
            now.unreadable > 0 -> "${songs(now.unreadable)} couldn't be read"
            else -> "New ones are added by themselves"
        },
        onClick = if (left > 0 && !working) sounds::workNow else null,
        leading = { IconTile(R.drawable.ic_radio) },
    )
}
