package app.crate.player.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import app.crate.player.R
import app.crate.player.settings.Tab
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

/** Choosing and ordering the tabs. The real bar is on screen below and follows along. */
@Composable
fun BottomBarScreen(tabs: List<Tab>, onChange: (List<Tab>.() -> List<Tab>) -> Unit, onUp: () -> Unit) {
    val list = rememberLazyListState()
    val reorder = rememberReorderableLazyListState(list) { from, to ->
        onChange {
            val start = indexOfFirst { it.name == from.key }
            val end = indexOfFirst { it.name == to.key }
            // The titles and the tabs that aren't shown are in the same list.
            if (start < 0 || end < 0) this else toMutableList().apply { add(end, removeAt(start)) }
        }
    }
    val hidden = Tab.entries - tabs.toSet()
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        SettingsWayUp(SettingsPage.BottomBar, onUp)
        LazyColumn(Modifier.weight(1f).widthIn(max = 640.dp), list, contentPadding = PaddingValues(bottom = 24.dp)) {
            item(key = "title") {
                Column {
                    SettingsTitle(SettingsPage.BottomBar)
                    Text(
                        "Drag to reorder",
                        Modifier.padding(horizontal = 20.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    SectionTitle("Shown")
                }
            }
            items(tabs, key = { it.name }) { tab ->
                ReorderableItem(reorder, tab.name) {
                    ItemRow(tab.label, "", leading = { IconTile(tab.selectedIcon) }) {
                        // A bar without any tabs would lead nowhere.
                        if (tabs.size > 1) SymbolButton(R.drawable.ic_close, "Hide ${tab.label}") { onChange { this - tab } }
                        IconButton(onClick = {}, Modifier.draggableHandle()) {
                            Icon(painterResource(R.drawable.ic_drag), "Drag ${tab.label}")
                        }
                    }
                }
            }
            if (hidden.isNotEmpty()) item(key = "not shown") { SectionTitle("Not shown") }
            items(hidden, key = { it.name }) { tab ->
                val show = { onChange { if (tab in this) this else this + tab } }
                ItemRow(tab.label, "", Modifier.animateItem(), onClick = show, leading = { IconTile(tab.selectedIcon) }) {
                    SymbolButton(R.drawable.ic_add, "Show ${tab.label}", onClick = show)
                }
            }
        }
    }
}
