package app.crate.player.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import app.crate.player.R
import app.crate.player.library.Playlist
import app.crate.player.library.Song

/** Asks which playlist [songs] should go in. */
@Composable
fun AddToPlaylistSheet(
    songs: List<Song>,
    playlists: List<Playlist>,
    onClosed: () -> Unit,
    onAdd: (Playlist) -> Unit,
    onCreate: (String) -> Unit,
) {
    var naming by rememberSaveable { mutableStateOf(playlists.isEmpty()) }
    BottomSheet(
        onClosed,
        header = {
            SheetHeader(if (naming) "New playlist" else "Add to playlist", songs.singleOrNull()?.title ?: songs(songs.size)) {
                IconTile(R.drawable.ic_playlist_add)
            }
        },
    ) { close ->
        if (naming) {
            NameField("", "Create") { name -> close { onCreate(name) } }
        } else {
            LazyColumn {
                item { SheetRow("New playlist", R.drawable.ic_add) { naming = true } }
                items(playlists, key = { it.id }) { playlist ->
                    SheetRow(playlist.name, R.drawable.ic_playlist) { close { onAdd(playlist) } }
                }
            }
        }
    }
}

/** Asks for the name of a new playlist, or another name for the one called [current]. */
@Composable
fun NameSheet(current: String?, onClosed: () -> Unit, onName: (String) -> Unit) = BottomSheet(
    onClosed,
    header = {
        SheetHeader(if (current == null) "New playlist" else "Rename playlist", current.orEmpty()) { IconTile(R.drawable.ic_playlist) }
    },
) { close ->
    NameField(current.orEmpty(), if (current == null) "Create" else "Rename") { name -> close { onName(name) } }
}

@Composable
private fun NameField(start: String, button: String, onDone: (String) -> Unit) {
    var name by remember { mutableStateOf(TextFieldValue(start, TextRange(0, start.length))) }
    val focus = remember { FocusRequester() }
    val done = { if (name.text.isNotBlank()) onDone(name.text.trim()) }
    LaunchedEffect(Unit) { focus.requestFocus() }
    Column(Modifier.imePadding().padding(horizontal = 20.dp, vertical = 8.dp)) {
        OutlinedTextField(
            name,
            onValueChange = { name = it },
            Modifier.fillMaxWidth().focusRequester(focus),
            singleLine = true,
            label = { Text("Name") },
            shape = RoundedCornerShape(14.dp),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { done() }),
        )
        Row(Modifier.padding(top = 16.dp)) { BigButton(button, R.drawable.ic_check, CircleShape, main = true, onClick = done) }
    }
}
