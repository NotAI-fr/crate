package app.crate.player.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import app.crate.player.R
import app.crate.player.library.Song

/** What can be done with songs from any list. */
interface SongActions {
    fun play(songs: List<Song>, startAt: Int = 0)
    fun shuffle(songs: List<Song>)
    fun add(songs: List<Song>)
    fun playNext(songs: List<Song>)

    /** What shows this follows along when it changes. */
    fun isLiked(song: Song): Boolean
    fun toggleLiked(song: Song)

    /** Asks which playlist. */
    fun addToPlaylist(songs: List<Song>)
}

/** The three buttons for everything on a screen. */
@Composable
fun PlayRow(actions: SongActions, songs: () -> List<Song>) =
    Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        BigButton("Shuffle", R.drawable.ic_shuffle, joined(start = true), main = true) { actions.shuffle(songs()) }
        BigButton("Play", R.drawable.ic_play, joined()) { actions.play(songs()) }
        BigButton("Queue", R.drawable.ic_queue_add, joined(end = true)) { actions.add(songs()) }
    }

/** The menu for a folder, artist, album or playlist. */
fun groupEntries(songs: List<Song>, actions: SongActions) = listOf(
    MenuEntry("Shuffle", R.drawable.ic_shuffle) { actions.shuffle(songs) },
    MenuEntry("Play", R.drawable.ic_play) { actions.play(songs) },
    MenuEntry("Play next", R.drawable.ic_play_next) { actions.playNext(songs) },
    MenuEntry("Add to queue", R.drawable.ic_queue_add) { actions.add(songs) },
    MenuEntry("Add to playlist", R.drawable.ic_playlist_add) { actions.addToPlaylist(songs) },
)

/** A song with its place on the album or in the folder in front, and its length at the end. */
@Composable
fun NumberedSongRow(number: Int?, song: Song, playing: Boolean, actions: SongActions, onPlay: () -> Unit) = SongRow(
    song,
    song.artist.orEmpty(),
    playing,
    actions,
    onPlay,
    leading = {
        Box(Modifier.width(30.dp), contentAlignment = Alignment.Center) {
            if (playing) {
                Symbol(R.drawable.ic_playing, tint = MaterialTheme.colorScheme.accentOnSoft)
            } else if (number != null) {
                Text(
                    "$number",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                )
            }
        }
    },
) {
    if (song.durationMs > 0) {
        Text(
            songLength(song.durationMs),
            Modifier.padding(start = 8.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

/** A song anywhere but in the queue. [trailing] comes between the heart and the three dots. */
@Composable
fun SongRow(
    song: Song,
    subtitle: String,
    playing: Boolean,
    actions: SongActions,
    onPlay: () -> Unit,
    modifier: Modifier = Modifier,
    leading: @Composable () -> Unit = { Cover(song.cover, 44.dp) },
    extraEntries: List<MenuEntry> = emptyList(),
    trailing: @Composable RowScope.() -> Unit = {},
) {
    val add = { actions.add(listOf(song)) }
    val playNext = { actions.playNext(listOf(song)) }
    val liked = actions.isLiked(song)
    SwipeRow(
        modifier,
        right = SwipeAction("Add to queue", R.drawable.ic_queue_add, action = add),
        left = SwipeAction("Play next", R.drawable.ic_play_next, action = playNext),
    ) {
        ItemRow(title = song.title, subtitle = subtitle, highlighted = playing, onClick = onPlay, leading = leading) {
            AnimatedVisibility(liked, enter = scaleIn() + fadeIn(), exit = scaleOut() + fadeOut()) {
                Icon(
                    painterResource(R.drawable.ic_heart_filled),
                    "Liked",
                    Modifier.padding(horizontal = 4.dp).size(20.dp),
                    if (playing) MaterialTheme.colorScheme.accentOnSoft else MaterialTheme.colorScheme.primary,
                )
            }
            trailing()
            MoreMenu("More for ${song.title}", { SongHeader(song) }) {
                listOf(
                    MenuEntry("Play next", R.drawable.ic_play_next, playNext),
                    MenuEntry("Add to queue", R.drawable.ic_queue_add, add),
                    MenuEntry(if (liked) "Unlike" else "Like", if (liked) R.drawable.ic_heart_filled else R.drawable.ic_heart) {
                        actions.toggleLiked(song)
                    },
                    MenuEntry("Add to playlist", R.drawable.ic_playlist_add) { actions.addToPlaylist(listOf(song)) },
                ) + extraEntries
            }
        }
    }
}
