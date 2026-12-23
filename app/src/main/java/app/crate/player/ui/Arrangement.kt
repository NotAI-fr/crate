package app.crate.player.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.unit.dp

/** Where everything goes in the window Crate has. An upright phone gets the values that are the defaults here. */
data class Arrangement(
    /** The tabs are in a bar at the side instead of the bottom. */
    val sideTabs: Boolean = false,
    /** Too low for the names of the tabs in that bar. */
    val low: Boolean = false,
    /** Room for bigger covers. */
    val roomy: Boolean = false,
    /** How wide now playing is when it stays open beside everything else. Null when that doesn't fit. */
    val playerWidth: Dp? = null,
    /** How many rows fit next to each other in a list. */
    val columns: Int = 1,
    /** How many covers fit next to each other in a grid. */
    val tiles: Int = 2,
    /** The list of settings stays open beside the page that was chosen from it. */
    val settingsBeside: Boolean = false,
)

/** [playing] is whether there is a song to show beside everything else. */
fun arrange(width: Dp, height: Dp, playing: Boolean): Arrangement {
    val sideTabs = width >= 600.dp || width > height && height < 480.dp
    if (!sideTabs) return Arrangement()
    val playerWidth = if (width >= 840.dp && height >= 600.dp) (width * 0.32f).coerceIn(360.dp, 440.dp) else null
    val forLists = width - SideTabsWidth - (playerWidth?.takeIf { playing } ?: 0.dp)
    return Arrangement(
        sideTabs = true,
        low = height < 340.dp,
        roomy = width >= 600.dp && height >= 600.dp,
        playerWidth = playerWidth,
        columns = (forLists / 340.dp).toInt().coerceIn(1, 3),
        tiles = (forLists / 180.dp).toInt().coerceIn(2, 6),
        settingsBeside = forLists >= 600.dp,
    )
}

val LocalArrangement = compositionLocalOf { Arrangement() }

val SideTabsWidth = 88.dp

/** In the middle, and no wider than is comfortable to read or reach. */
fun Modifier.centred(max: Dp = 640.dp) = fillMaxWidth().wrapContentWidth(Alignment.CenterHorizontally).widthIn(max = max)

/** Rows next to each other when there is room for that, in reading order. */
fun <T> LazyListScope.rows(
    columns: Int,
    all: List<T>,
    key: (T) -> Any,
    contentType: String,
    row: @Composable LazyItemScope.(index: Int, T) -> Unit,
) {
    if (columns == 1) {
        return itemsIndexed(all, key = { _, item -> key(item) }, contentType = { _, _ -> contentType }, itemContent = row)
    }
    items(all.indices.step(columns).toList(), key = { key(all[it]) }, contentType = { "$contentType in columns" }) { first ->
        Row(Modifier.animateItem()) {
            for (index in first until first + columns) {
                val item = all.getOrNull(index)
                if (item == null) Spacer(Modifier.weight(1f)) else key(key(item)) { Box(Modifier.weight(1f)) { row(index, item) } }
            }
        }
    }
}
