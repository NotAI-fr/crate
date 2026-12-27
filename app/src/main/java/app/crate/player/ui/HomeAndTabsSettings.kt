package app.crate.player.ui

import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.crate.player.R
import app.crate.player.settings.HomeLayout
import app.crate.player.settings.HomePart
import app.crate.player.settings.RecentAs
import app.crate.player.settings.Settings
import app.crate.player.settings.Tab
import sh.calvin.reorderable.ReorderableColumn
import sh.calvin.reorderable.ReorderableItem

val HomePart.label
    get() = when (this) {
        HomePart.Play -> "Play button"
        HomePart.CarryOn -> "Carry on listening"
        HomePart.ShuffleAll -> "Shuffle all"
        HomePart.Pinned -> "Pinned folders"
        HomePart.RecentSongs -> "Recently added songs"
        HomePart.RecentAlbums -> "Recently added albums"
        HomePart.Liked -> "Liked songs"
        HomePart.Playlists -> "Playlists"
    }

/** What is on Home and in the bar with the tabs. The real bar is on screen too and follows along. */
@Composable
fun HomeAndTabsSettings(settings: Settings, onTabs: (List<Tab>.() -> List<Tab>) -> Unit) {
    val home by settings.home.collectAsState()
    val tabs by settings.tabs.collectAsState()
    val details by settings.details.collectAsState()
    val sideTabs = LocalArrangement.current.sideTabs

    Panel("Home screen", "What's on it, from top to bottom") {
        Arrange(
            shown = home.parts,
            all = HomePart.entries,
            name = { it.label },
            canHide = true,
            onChange = { change -> settings.changeHome { copy(parts = parts.change()) } },
        ) { part ->
            when (part) {
                HomePart.RecentSongs -> Extra(
                    home.songs, { settings.changeHome { copy(songs = it) } },
                    "Songs on Home", home.songCount, { settings.changeHome { copy(songCount = it) } },
                )
                HomePart.RecentAlbums -> Extra(
                    home.albums, { settings.changeHome { copy(albums = it) } },
                    "Albums on Home", home.albumCount, { settings.changeHome { copy(albumCount = it) } },
                )
                else -> null
            }
        }
        if (HomePart.Play in home.parts) {
            SwitchRow("Suggestions", "Four other ways to start, below the Play button", home.suggestions) {
                settings.changeHome { copy(suggestions = it) }
            }
        }
    }
    Panel(
        if (sideTabs) "Side bar" else "Bottom bar",
        if (sideTabs) "The tabs, from top to bottom" else "The tabs, from left to right",
    ) {
        Arrange(
            shown = tabs,
            all = Tab.entries,
            name = { it.label },
            icon = { it.icon },
            // A bar without any tabs would lead nowhere.
            canHide = tabs.size > 1,
            onChange = onTabs,
        )
        SwitchRow("Tab names", "Turn off for icons only", details.tabNames) { settings.changeDetails { copy(tabNames = it) } }
    }
}

/** Keeps a group of rows apart from the others. */
@Composable
private fun Panel(title: String, subtitle: String, content: @Composable ColumnScope.() -> Unit) = Column(
    Modifier
        .padding(horizontal = 12.dp, vertical = 8.dp)
        .fillMaxWidth()
        .clip(RoundedCornerShape(24.dp))
        .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f))
        .padding(vertical = 12.dp),
) {
    Column(Modifier.padding(horizontal = 20.dp).padding(top = 4.dp, bottom = 8.dp)) {
        Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        Text(subtitle, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
    }
    content()
}

/** How something recently added is shown and how much of it, which folds open below its row. */
private class Extra(
    val chosen: RecentAs,
    val onChoose: (RecentAs) -> Unit,
    val countTitle: String,
    val count: Int,
    val onCount: (Int) -> Unit,
)

/** Rows to drag, hide and bring back. */
@Composable
private fun <T : Enum<T>> Arrange(
    shown: List<T>,
    all: List<T>,
    name: (T) -> String,
    icon: ((T) -> Int)? = null,
    canHide: Boolean,
    onChange: (List<T>.() -> List<T>) -> Unit,
    extra: (T) -> Extra? = { null },
) {
    fun move(item: T, to: Int) = onChange { if (item in this && to in indices) (this - item).toMutableList().apply { add(to, item) } else this }
    ReorderableColumn(shown, onSettle = { from, to -> move(shown[from], to) }) { index, item, _ ->
        key(item) {
            ReorderableItem {
                val more = extra(item)
                var open by rememberSaveable(item.name) { mutableStateOf(false) }
                val steps = listOf("Move up" to index - 1, "Move down" to index + 1).filter { it.second in shown.indices }
                Column {
                    PanelRow(
                        name(item),
                        more?.chosen?.name?.takeIf { !open },
                        icon?.invoke(item),
                        Modifier.semantics(mergeDescendants = true) {
                            // Dragging isn't for everyone.
                            customActions = steps.map { (label, to) -> CustomAccessibilityAction(label) { move(item, to); true } }
                        },
                        unfolded = if (more == null) null else open,
                        onClick = if (more == null) null else ({ open = !open }),
                    ) {
                        if (canHide) SymbolButton(R.drawable.ic_close, "Hide ${name(item)}") { onChange { this - item } }
                        DragHandle(name(item)) { Modifier.draggableHandle(dragGestureDetector = it) }
                    }
                    if (more != null) {
                        AnimatedVisibility(open) {
                            Column {
                                Box(Modifier.padding(horizontal = 20.dp).widthIn(max = 400.dp)) {
                                    Choices(RecentAs.entries, more.chosen, RecentAs::name, more.onChoose, small = true)
                                }
                                // A button only leads to the page with everything.
                                AnimatedVisibility(more.chosen != RecentAs.Button) {
                                    StepSlider(more.countTitle, null, HomeLayout.COUNTS.toList(), more.count, Int::toString, more.onCount)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    val hidden = all - shown.toSet()
    if (hidden.isEmpty()) return
    val colours = MaterialTheme.colorScheme
    HorizontalDivider(Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp), color = colours.onSurface.copy(alpha = 0.25f))
    Text(
        "Not shown",
        Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 2.dp),
        color = colours.onSurfaceVariant,
        style = MaterialTheme.typography.labelLarge,
    )
    hidden.forEach { item ->
        val show = { onChange { if (item in this) this else this + item } }
        PanelRow(name(item), null, icon?.invoke(item), dim = true, onClick = show) {
            SymbolButton(R.drawable.ic_add, "Show ${name(item)}", onClick = show)
        }
    }
}

@Composable
private fun PanelRow(
    title: String,
    subtitle: String?,
    @DrawableRes icon: Int?,
    modifier: Modifier = Modifier,
    dim: Boolean = false,
    /** Null for a row with nothing to fold open. */
    unfolded: Boolean? = null,
    onClick: (() -> Unit)?,
    buttons: @Composable RowScope.() -> Unit,
) {
    val colours = MaterialTheme.colorScheme
    val content = if (dim) colours.onSurfaceVariant else colours.onSurface
    Row(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp)
            .clip(RoundedCornerShape(14.dp))
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .then(if (unfolded != null) Modifier.semantics { stateDescription = if (unfolded) "Open" else "Closed" } else Modifier)
            .heightIn(min = 52.dp)
            .padding(start = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Symbol(icon, tint = content)
            Spacer(Modifier.width(14.dp))
        }
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    title,
                    Modifier.weight(1f, fill = false),
                    color = content,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (unfolded != null) FoldArrow(unfolded, colours.onSurfaceVariant)
            }
            if (subtitle != null) Text(subtitle, color = colours.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        }
        buttons()
    }
}

/** Points down while there is something to fold open, and up when it is. */
@Composable
fun FoldArrow(open: Boolean, tint: Color) {
    val turned by animateFloatAsState(if (open) -90f else 90f, label = "arrow")
    Symbol(R.drawable.ic_chevron, Modifier.padding(start = 4.dp).size(20.dp).rotate(turned), tint)
}
