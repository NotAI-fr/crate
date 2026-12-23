package app.crate.player.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import app.crate.player.settings.BarShape
import app.crate.player.settings.Blur
import app.crate.player.settings.Corners
import app.crate.player.settings.Details
import app.crate.player.settings.Glide
import app.crate.player.settings.InfoLines
import app.crate.player.settings.LyricsPosition
import app.crate.player.settings.LyricsSize
import app.crate.player.settings.RowSize

val LocalDetails = compositionLocalOf { Details() }

private val Corners.label
    get() = when (this) {
        Corners.Square -> "Square"
        Corners.Slight -> "Slight"
        Corners.Rounded -> "Rounded"
        Corners.Round -> "Very round"
    }

private val InfoLines.label
    get() = when (this) {
        InfoLines.Off -> "Off"
        InfoLines.One -> "One line"
        InfoLines.Two -> "Two lines"
    }

private val LyricsSize.label
    get() = when (this) {
        LyricsSize.Small -> "Small"
        LyricsSize.Medium -> "Medium"
        LyricsSize.Large -> "Large"
        LyricsSize.VeryLarge -> "Very large"
    }

private val Glide.label
    get() = when (this) {
        Glide.Quick -> "Quick"
        Glide.Gentle -> "Gentle"
        Glide.VeryGentle -> "Very gentle"
    }

/** Everything about how Crate looks apart from its colours. */
@Composable
fun DetailSettings(details: Details, onChange: (Details.() -> Details) -> Unit) {
    SectionTitle("Background")
    StepSlider("Cover blur", "The soft cover behind now playing", Blur.entries, details.blur, Blur::name) {
        onChange { copy(blur = it) }
    }
    SectionTitle("Now playing")
    StepSlider("Cover corners", null, Corners.entries, details.corners, Corners::label) { onChange { copy(corners = it) } }
    TitledChoices("Progress bar", BarShape.entries, details.bar, BarShape::name) { onChange { copy(bar = it) } }
    TitledChoices("Info at the bottom", InfoLines.entries, details.info, InfoLines::label) { onChange { copy(info = it) } }
    SwitchRow("Scroll long titles", "Turn off to cut them short instead", details.scrollTitles) { onChange { copy(scrollTitles = it) } }
    SectionTitle("Lists")
    TitledChoices("Row size", RowSize.entries, details.rows, RowSize::name) { onChange { copy(rows = it) } }
    SwitchRow("Covers in the queue", "Turn off for plain text rows", details.queueCovers) { onChange { copy(queueCovers = it) } }
    SectionTitle("Lyrics")
    StepSlider("Text size", null, LyricsSize.entries, details.lyricsSize, LyricsSize::label) { onChange { copy(lyricsSize = it) } }
    TitledChoices("Position", LyricsPosition.entries, details.lyricsPosition, LyricsPosition::name) {
        onChange { copy(lyricsPosition = it) }
    }
    StepSlider("Scrolling", "How the lyrics move on to the next line", Glide.entries, details.glide, Glide::label) {
        onChange { copy(glide = it) }
    }
    SectionTitle(tabBarName)
    SwitchRow("Tab names", "Turn off for icons only", details.tabNames) { onChange { copy(tabNames = it) } }
}
