package app.crate.player.ui

import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.animateBounds
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.LookaheadScope
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.crate.player.R
import app.crate.player.settings.Tab
import kotlin.math.abs

val Tab.label: String get() = name

@get:DrawableRes
val Tab.icon: Int
    get() = when (this) {
        Tab.Home -> R.drawable.ic_home
        Tab.Folders -> R.drawable.ic_folder
        Tab.Library -> R.drawable.ic_library
        Tab.Queue -> R.drawable.ic_queue
    }

@get:DrawableRes
val Tab.selectedIcon: Int
    get() = when (this) {
        Tab.Home -> R.drawable.ic_home_filled
        Tab.Folders -> R.drawable.ic_folder_filled
        Tab.Library -> R.drawable.ic_library_filled
        Tab.Queue -> R.drawable.ic_queue
    }

/** The tabs at the bottom. Swiping along them goes to the one before or after. */
/** [selected] is null while something is shown that belongs to no tab. */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun TabBar(tabs: List<Tab>, selected: Tab?, onSelect: (Tab) -> Unit) {
    val finger = remember { mutableFloatStateOf(0f) }
    val farEnough = with(LocalDensity.current) { 48.dp.toPx() }
    // The tabs glide to their new places when they are rearranged in the settings.
    LookaheadScope {
        Row(
            Modifier
                .fillMaxWidth()
                .draggable(
                    rememberDraggableState { finger.floatValue += it },
                    Orientation.Horizontal,
                    onDragStarted = { finger.floatValue = 0f },
                    onDragStopped = { velocity ->
                        val moved = finger.floatValue
                        if (selected != null && (abs(moved) > farEnough || abs(velocity) > FLING && velocity * moved > 0)) {
                            // The same way round as swiping to the next song.
                            tabs.getOrNull(tabs.indexOf(selected) + if (moved < 0) 1 else -1)?.let(onSelect)
                        }
                    },
                )
                .padding(vertical = 8.dp),
        ) {
            for (tab in tabs) key(tab) {
                TabButton(tab, tab == selected, Modifier.weight(1f).animateBounds(this@LookaheadScope)) { onSelect(tab) }
            }
        }
    }
}

@Composable
private fun TabButton(tab: Tab, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val colours = MaterialTheme.colorScheme
    val names = LocalDetails.current.tabNames
    val background by animateColorAsState(colours.primary.copy(alpha = if (selected) 1f else 0f), label = "background")
    val content by animateColorAsState(if (selected) colours.onPrimary else colours.onSurface, label = "icon")
    Column(
        modifier.clip(CircleShape).clickable(role = Role.Tab, onClick = onClick).padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .clip(CircleShape)
                .background(background)
                .padding(horizontal = 18.dp, vertical = 4.dp),
        ) {
            Icon(
                painterResource(if (selected) tab.selectedIcon else tab.icon),
                contentDescription = tab.label.takeUnless { names },
                Modifier.size(24.dp),
                content,
            )
        }
        AnimatedVisibility(names) {
            Text(tab.label, Modifier.padding(top = 2.dp), style = MaterialTheme.typography.labelMedium)
        }
    }
}

/** The top of a tab. [onSettings] is null when the settings are reached from another tab. */
@Composable
fun TabTitle(title: String, onSettings: (() -> Unit)?, onSearch: (() -> Unit)?, buttons: @Composable () -> Unit = {}) = Row(
    Modifier.fillMaxWidth().padding(start = 20.dp, end = 4.dp, top = 6.dp).height(52.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Text(title, Modifier.weight(1f), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
    if (onSearch != null) SearchButton(onSearch)
    buttons()
    if (onSettings != null) SymbolButton(R.drawable.ic_settings, "Settings", onClick = onSettings)
}

@Composable
fun SearchButton(onSearch: () -> Unit) = SymbolButton(R.drawable.ic_search, "Search", onClick = onSearch)
