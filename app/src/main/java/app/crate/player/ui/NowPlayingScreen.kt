package app.crate.player.ui

import androidx.annotation.DrawableRes
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.crate.player.R
import app.crate.player.library.Lyrics
import app.crate.player.library.Song
import app.crate.player.library.findLyrics
import app.crate.player.library.flacBits
import app.crate.player.playback.PlayQueue
import app.crate.player.playback.QueueEntry
import app.crate.player.playback.QueueState
import app.crate.player.playback.Repeat
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** What is only read from the file while its song is on now playing. */
class SongExtras(val lyrics: Lyrics?, val bits: Int?)

@Composable
fun NowPlayingScreen(
    state: QueueState,
    current: QueueEntry,
    queue: PlayQueue,
    showLyrics: Boolean,
    onShowLyrics: (Boolean) -> Unit,
    onOpenQueue: () -> Unit,
    onOpenFolder: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val song = current.song
    // Null while it is being read.
    val extras by produceState<Pair<String, SongExtras>?>(null, song.path) {
        value = song.path to withContext(Dispatchers.IO) {
            File(song.path).let { SongExtras(findLyrics(it), flacBits(it)) }
        }
    }
    val known = extras?.takeIf { it.first == song.path }?.second

    val covers = LocalCovers.current
    LaunchedEffect(state.following, state.preceding) {
        // Ready before a swipe or the end of the song brings them on screen.
        listOfNotNull(state.following, state.preceding).forEach { entry -> entry.song.cover?.let { covers?.loadLarge(it) } }
    }

    Box(modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        Backdrop(song.cover)
        BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
            val art = @Composable { space: Modifier ->
                if (showLyrics) {
                    LyricsView(current.id, known != null, known?.lyrics, queue, space) { onShowLyrics(false) }
                } else {
                    SwipeThrough(state, current, queue, space.fillMaxWidth()) { entry ->
                        Box(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 12.dp), Alignment.Center) {
                            LargeCover(
                                entry.song.cover,
                                Modifier
                                    .clip(RoundedCornerShape(24.dp))
                                    .clickable(onClickLabel = "Show the lyrics") { onShowLyrics(true) }
                                    .semantics { contentDescription = "Cover" },
                            )
                        }
                    }
                }
            }
            val controls = @Composable { space: Modifier ->
                Column(space.padding(horizontal = 20.dp)) {
                    if (!showLyrics) Titles(song)
                    ProgressBar(current, state.playing, queue)
                    PlayButtons(state, queue)
                    Modes(state, queue, showLyrics, onShowLyrics, onOpenQueue)
                    if (showLyrics) Spacer(Modifier.height(12.dp)) else Info(song, known?.bits) { onOpenFolder(song.folder) }
                }
            }
            if (maxWidth > maxHeight) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    art(Modifier.weight(1f))
                    controls(Modifier.weight(1f))
                }
            } else {
                Column {
                    art(Modifier.weight(1f))
                    controls(Modifier)
                }
            }
        }
    }
}

/** The cover, blurred and faded far enough that text on top stays readable. */
@Composable
private fun Backdrop(cover: String?) {
    val loader = LocalCovers.current
    val surface = MaterialTheme.colorScheme.surface
    Crossfade(cover, animationSpec = tween(400), label = "backdrop") { key ->
        val picture by produceState(key?.let { loader?.readyBlurred(it) }, key) {
            value = key?.let { loader?.loadBlurred(it) }
        }
        picture?.let { bitmap ->
            Image(
                remember(bitmap) { bitmap.asImageBitmap() },
                null,
                Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
            Box(Modifier.fillMaxSize().background(surface.copy(alpha = 0.78f)))
        }
    }
}

@Composable
private fun Titles(song: Song) {
    Text(
        song.title,
        style = MaterialTheme.typography.headlineSmall,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
    song.artist?.let {
        Text(
            it,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun PlayButtons(state: QueueState, queue: PlayQueue) {
    val colours = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SkipButton(R.drawable.ic_skip_previous, "Previous song", enabled = true, queue::previous)
        Box(
            Modifier
                .size(width = 116.dp, height = 68.dp)
                .clip(CircleShape)
                .background(colours.primary)
                .clickable(role = Role.Button, onClick = queue::togglePlaying),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painterResource(if (state.playing) R.drawable.ic_pause else R.drawable.ic_play),
                if (state.playing) "Pause" else "Play",
                Modifier.size(36.dp),
                colours.onPrimary,
            )
        }
        SkipButton(R.drawable.ic_skip_next, "Next song", state.following != null, queue::next)
    }
}

@Composable
private fun SkipButton(@DrawableRes icon: Int, description: String, enabled: Boolean, onClick: () -> Unit) =
    IconButton(onClick, Modifier.size(64.dp), enabled) { Icon(painterResource(icon), description, Modifier.size(38.dp)) }

/** The heart belongs between consume and lyrics. It comes once liked songs exist. */
@Composable
private fun Modes(
    state: QueueState,
    queue: PlayQueue,
    showLyrics: Boolean,
    onShowLyrics: (Boolean) -> Unit,
    onOpenQueue: () -> Unit,
) = Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), Arrangement.SpaceBetween) {
    ModeButton(R.drawable.ic_shuffle, "Shuffle", state.shuffled, onClick = queue::shuffleUpcoming)
    ModeButton(
        if (state.repeat == Repeat.One) R.drawable.ic_repeat_one else R.drawable.ic_repeat,
        "Repeat",
        state.repeat != Repeat.Off,
        when (state.repeat) {
            Repeat.Off -> "Off"
            Repeat.All -> "All songs"
            Repeat.One -> "This song"
        },
        queue::cycleRepeat,
    )
    ModeButton(R.drawable.ic_consume, "Consume", state.consume, onClick = queue::toggleConsume)
    ModeButton(R.drawable.ic_lyrics, "Lyrics", showLyrics) { onShowLyrics(!showLyrics) }
    ModeButton(R.drawable.ic_queue, "Open the queue", on = null, onClick = onOpenQueue)
}

/** [on] is null for a button that isn't a switch. */
@Composable
private fun RowScope.ModeButton(
    @DrawableRes icon: Int,
    description: String,
    on: Boolean?,
    spoken: String? = on?.let { if (it) "On" else "Off" },
    onClick: () -> Unit,
) {
    val colours = MaterialTheme.colorScheme
    Box(
        Modifier
            .weight(1f, fill = false)
            .widthIn(max = 56.dp)
            .fillMaxWidth()
            .height(48.dp)
            .clip(RoundedCornerShape(16.dp))
            .then(if (on == true) Modifier.background(colours.primaryContainer) else Modifier)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { if (spoken != null) stateDescription = spoken },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painterResource(icon),
            description,
            Modifier.size(24.dp),
            if (on == true) colours.onPrimaryContainer else colours.onSurface,
        )
    }
}

@Composable
private fun Info(song: Song, bits: Int?, onOpenFolder: () -> Unit) = Column(
    Modifier
        .fillMaxWidth()
        .padding(vertical = 4.dp)
        .clip(RoundedCornerShape(12.dp))
        .clickable(onClickLabel = "Open its folder", onClick = onOpenFolder)
        .padding(8.dp),
) {
    for (line in listOf(albumLine(song), fileLine(song, bits))) {
        if (line.isEmpty()) continue
        Text(
            line,
            Modifier.fillMaxWidth(),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
