package app.crate.player.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.Alignment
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
            SheetRow("New playlist", R.drawable.ic_add) { naming = true }
            playlists.forEach { playlist ->
                SheetRow(playlist.name, R.drawable.ic_playlist) { close { onAdd(playlist) } }
            }
        }
    }
}

/** Asks for the name of a new playlist, or another name for the one called [current]. */
@Composable
fun NameSheet(current: String?, onClosed: () -> Unit, onName: (String) -> Unit) = NameSheet(
    if (current == null) "New playlist" else "Rename playlist",
    current.orEmpty(), R.drawable.ic_playlist, current.orEmpty(),
    if (current == null) "Create" else "Rename",
    onClosed, onName,
)

@Composable
fun NameSheet(title: String, about: String, @DrawableRes icon: Int, start: String, button: String, onClosed: () -> Unit, onName: (String) -> Unit) =
    BottomSheet(onClosed, header = { SheetHeader(title, about) { IconTile(icon) } }) { close ->
        NameField(start, button) { name -> close { onName(name) } }
    }

@Composable
private fun NameField(start: String, button: String, onDone: (String) -> Unit) {
    var name by remember { mutableStateOf(TextFieldValue(start, TextRange(0, start.length))) }
    val focus = remember { FocusRequester() }
    val done = { if (name.text.isNotBlank()) onDone(name.text.trim()) }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val field = @Composable { modifier: Modifier ->
        OutlinedTextField(
            name,
            onValueChange = { name = it },
            modifier.focusRequester(focus),
            singleLine = true,
            label = { Text("Name") },
            shape = RoundedCornerShape(14.dp),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { done() }),
        )
    }
    BoxWithConstraints(Modifier.imePadding().padding(horizontal = 20.dp, vertical = 8.dp)) {
        // Held sideways, the keyboard leaves too little height for a button below the field.
        if (maxWidth >= 480.dp) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                field(Modifier.weight(2f))
                BigButton(button, R.drawable.ic_check, CircleShape, main = true, onClick = done)
            }
        } else {
            Column {
                field(Modifier.fillMaxWidth())
                Row(Modifier.padding(top = 16.dp)) { BigButton(button, R.drawable.ic_check, CircleShape, main = true, onClick = done) }
            }
        }
    }
}
