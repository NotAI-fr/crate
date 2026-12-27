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
import app.crate.player.settings.SongSwipe

/** What can be done with songs from any list. */
interface SongActions {
    fun play(songs: List<Song>, startAt: Int = 0)

    /** The song at [index] was tapped. What that does is up to the user. */
    fun tap(songs: List<Song>, index: Int)
    fun shuffle(songs: List<Song>)
    fun add(songs: List<Song>)
    fun playNext(songs: List<Song>)

    /** Plays it, and then songs that sound like it. */
    fun startRadio(song: Song)

    /** The same, from a song that the user loves. */
    fun startRadioFromFavourite()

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

private fun swipe(does: SongSwipe, liked: Boolean, add: () -> Unit, playNext: () -> Unit, like: () -> Unit) = when (does) {
    SongSwipe.Queue -> SwipeAction("Add to queue", R.drawable.ic_queue_add, action = add)
    SongSwipe.Next -> SwipeAction("Play next", R.drawable.ic_play_next, action = playNext)
    SongSwipe.Like -> SwipeAction(if (liked) "Unlike" else "Like", if (liked) R.drawable.ic_heart_filled else R.drawable.ic_heart, action = like)
    SongSwipe.Off -> null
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
    val like = { actions.toggleLiked(song) }
    val liked = actions.isLiked(song)
    val details = LocalDetails.current
    SwipeRow(
        modifier,
        right = swipe(details.swipeRight, liked, add, playNext, like),
        left = swipe(details.swipeLeft, liked, add, playNext, like),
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
                    MenuEntry("Play next", R.drawable.ic_play_next, action = playNext),
                    MenuEntry("Add to queue", R.drawable.ic_queue_add, action = add),
                    MenuEntry("Start radio", R.drawable.ic_radio) { actions.startRadio(song) },
                    MenuEntry(if (liked) "Unlike" else "Like", if (liked) R.drawable.ic_heart_filled else R.drawable.ic_heart, action = like),
                    MenuEntry("Add to playlist", R.drawable.ic_playlist_add) { actions.addToPlaylist(listOf(song)) },
                ) + extraEntries
            }
        }
    }
}
