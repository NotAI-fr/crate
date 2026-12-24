package app.crate.player.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.crate.player.R
import app.crate.player.library.Song
import kotlinx.coroutines.launch

/**
 * What everything that opens over a screen looks like: a sheet from the bottom, in the colour of the
 * tab bar. [header] says what it is about. Call close to slide it away and then run something.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BottomSheet(
    onClosed: () -> Unit,
    header: @Composable () -> Unit,
    content: @Composable ColumnScope.(close: (then: () -> Unit) -> Unit) -> Unit,
) {
    val state = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded))
    val scope = rememberCoroutineScope()
    val colours = MaterialTheme.colorScheme
    ModalBottomSheet(
        onDismissRequest = onClosed,
        sheetState = state,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = colours.bar,
        contentColor = colours.onSurface,
        tonalElevation = 0.dp,
    ) {
        header()
        HorizontalDivider(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), color = colours.onSurface.copy(alpha = 0.12f))
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 12.dp)) {
            content { then ->
                scope.launch {
                    state.hide()
                    onClosed()
                    then()
                }
            }
        }
    }
}

/** The top of a sheet about one thing, looking like its row in a list. */
@Composable
fun SheetHeader(title: String, subtitle: String, leading: @Composable () -> Unit) =
    ItemRow(title, subtitle, leading = leading)

@Composable
fun SongHeader(song: Song) = SheetHeader(song.title, artistAndLength(song)) { Cover(song.cover, 48.dp) }

/** One line in a sheet to tap. */
@Composable
fun SheetRow(label: String, @DrawableRes icon: Int?, chosen: Boolean = false, about: String? = null, onClick: () -> Unit) {
    val colours = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 52.dp)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Box(Modifier.width(48.dp), Alignment.Center) { Symbol(icon, tint = colours.primary) }
            Spacer(Modifier.width(14.dp))
        }
        Column(Modifier.weight(1f).padding(vertical = if (about != null) 8.dp else 0.dp)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            if (about != null) Text(about, color = colours.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        }
        if (chosen) Symbol(R.drawable.ic_check, tint = colours.primary)
    }
}

class MenuEntry(val label: String, @DrawableRes val icon: Int, val chosen: Boolean = false, val action: () -> Unit)

/** The three dots at the end of a row. */
@Composable
fun MoreMenu(description: String, header: @Composable () -> Unit, entries: () -> List<MenuEntry>) {
    var open by remember { mutableStateOf(false) }
    SymbolButton(R.drawable.ic_more, description) { open = true }
    if (open) MenuSheet({ open = false }, header, entries)
}

@Composable
fun MenuSheet(onClosed: () -> Unit, header: @Composable () -> Unit, entries: () -> List<MenuEntry>) =
    BottomSheet(onClosed, header) { close ->
        entries().forEach { entry -> SheetRow(entry.label, entry.icon, entry.chosen) { close(entry.action) } }
    }
