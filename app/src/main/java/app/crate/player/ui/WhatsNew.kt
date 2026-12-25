package app.crate.player.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import app.crate.player.updates.Changes

/** What is new in one version. The [older] ones follow when asked for. */
@Composable
fun WhatsNewSheet(changes: Changes, older: List<Changes> = emptyList(), onClosed: () -> Unit) {
    var all by rememberSaveable { mutableStateOf(false) }
    BottomSheet(onClosed, header = { VersionTitle("What's new in ${changes.version}", changes.headline) }) {
        ChangeLines(changes)
        if (all) {
            for (version in older) {
                VersionTitle(listOf(version.version, version.date).filter(String::isNotEmpty).joinToString(", "), version.headline)
                ChangeLines(version)
            }
        } else if (older.isNotEmpty()) {
            SheetRow("Older versions", icon = null) { all = true }
        }
    }
}

@Composable
private fun VersionTitle(title: String, headline: String) = Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
    Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
    if (headline.isNotEmpty()) {
        Text(headline, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun ChangeLines(changes: Changes) = Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 12.dp)) {
    val kind = SpanStyle(MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
    for (change in changes.lines) {
        Text(
            buildAnnotatedString {
                withStyle(kind) { append(change.kind) }
                append(" ${change.text}")
            },
            Modifier.padding(vertical = 5.dp),
            style = MaterialTheme.typography.bodyLarge,
        )
    }
}
