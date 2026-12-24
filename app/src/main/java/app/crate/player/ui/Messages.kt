package app.crate.player.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.AccessibilityManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.crate.player.playback.Undo
import kotlinx.coroutines.withTimeoutOrNull

private const val READING_MS = 1500L
private const val UNDOING_MS = 2500L

/**
 * Shows [message] in place of the one before, for less time than Android's own messages. [accessibility]
 * makes that longer for people who asked their phone for more time.
 */
suspend fun SnackbarHostState.showBriefly(message: String, undo: Undo?, accessibility: AccessibilityManager?) {
    currentSnackbarData?.dismiss()
    val wanted = if (undo != null) UNDOING_MS else READING_MS
    val time = accessibility?.calculateRecommendedTimeoutMillis(
        wanted, containsIcons = false, containsText = true, containsControls = undo != null,
    ) ?: wanted
    val result = withTimeoutOrNull(time) {
        showSnackbar(message, if (undo != null) "Undo" else null, duration = SnackbarDuration.Indefinite)
    }
    if (result == SnackbarResult.ActionPerformed) undo?.invoke()
}

/** Shows [message] in place of the one before, until this is cancelled or the user sends it away. */
suspend fun SnackbarHostState.keepShowing(message: String) {
    currentSnackbarData?.dismiss()
    showSnackbar(message, duration = SnackbarDuration.Indefinite)
}

/** A small message that is only as wide as its text. A tap on it sends it away. */
@Composable
fun Messages(state: SnackbarHostState, modifier: Modifier = Modifier) = SnackbarHost(state, modifier) { shown ->
    val colours = MaterialTheme.colorScheme
    Row(
        Modifier
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .widthIn(max = 420.dp)
            .clip(CircleShape)
            // Stands out from the search box, which it can lie over.
            .background(colours.primaryContainer)
            .clickable(onClickLabel = "Hide this message", onClick = shown::dismiss)
            .heightIn(min = 44.dp)
            .padding(start = 18.dp, end = if (shown.visuals.actionLabel == null) 18.dp else 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            shown.visuals.message,
            Modifier.weight(1f, fill = false).padding(vertical = 4.dp),
            color = colours.onPrimaryContainer,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        shown.visuals.actionLabel?.let {
            Text(
                it,
                Modifier.clip(CircleShape).clickable(onClick = shown::performAction).padding(horizontal = 14.dp, vertical = 12.dp),
                color = colours.onPrimaryContainer,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}
