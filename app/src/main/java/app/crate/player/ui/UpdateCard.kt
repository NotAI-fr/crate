package app.crate.player.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import app.crate.player.R
import app.crate.player.updates.Step
import app.crate.player.updates.UpdateState
import app.crate.player.updates.Updates
import kotlin.math.roundToInt

/** Once it was put off, only while it is being downloaded or installed. */
val UpdateState.isForHome get() = release != null && (!later || step != Step.Out)

/** Says that there is a new version, and gets it. On Home it can be put off, after which it stays in the settings. */
@Composable
fun UpdateCard(updates: Updates, onHome: Boolean) {
    val state by updates.state.collectAsState()
    val release = state.release
    val step = state.step
    if (release == null || onHome && !state.isForHome) return
    val context = LocalContext.current
    val colours = MaterialTheme.colorScheme
    Column(
        Modifier
            .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 8.dp)
            .fillMaxWidth()
            .background(colours.soft, RoundedCornerShape(20.dp))
            .padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconTile(R.drawable.ic_down)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text("Crate ${release.version} is out", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                Text(
                    when (step) {
                        Step.Out -> "You have ${updates.installed}"
                        is Step.Downloading -> "Downloading, ${megabytes(step.bytes)} of ${megabytes(release.size)} MB"
                        Step.Downloaded -> "Downloaded. Android asks you to confirm."
                    },
                    color = colours.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        val buttons: List<Triple<String, Boolean, () -> Unit>> = when (step) {
            Step.Out -> listOfNotNull(
                Triple("What's new", false) { context.openPage(release.page) },
                Triple("Later", false, updates::later).takeIf { onHome },
                Triple("Update", true, updates::download),
            )
            is Step.Downloading -> listOf(Triple("Cancel", false, updates::cancel))
            Step.Downloaded -> listOf(Triple("Install", true, updates::install))
        }
        Row(Modifier.padding(top = 12.dp), Arrangement.spacedBy(3.dp)) {
            buttons.forEachIndexed { index, (label, main, action) ->
                Box(
                    Modifier
                        .weight(1f)
                        .height(44.dp)
                        .clip(joined(start = index == 0, end = index == buttons.lastIndex))
                        .background(if (main) colours.primary else colours.surface)
                        .clickable(role = Role.Button, onClick = action),
                    Alignment.Center,
                ) { Text(label, color = if (main) colours.onPrimary else colours.onSurface, style = MaterialTheme.typography.labelLarge, maxLines = 1) }
            }
        }
    }
}

private fun megabytes(bytes: Long) = (bytes / 1_000_000.0).roundToInt()

/** In the browser. A phone without one stays where it is. */
fun Context.openPage(address: String) {
    try {
        startActivity(Intent(Intent.ACTION_VIEW, address.toUri()))
    } catch (e: ActivityNotFoundException) {
        Log.w("Crate", "Nothing opens $address", e)
    }
}
