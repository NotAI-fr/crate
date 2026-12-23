package app.crate.player.ui

import android.graphics.Color as AndroidColor
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import app.crate.player.R
import app.crate.player.settings.Appearance
import app.crate.player.settings.ColourPair
import app.crate.player.settings.Settings
import app.crate.player.settings.colourFrom
import app.crate.player.settings.hex

private val suggestions = listOf(
    "Red" to 0xF35F5D, "Coral" to 0xFF8A65, "Amber" to 0xF6B537, "Lime" to 0xC5F05A, "Green" to 0x4CC38B,
    "Teal" to 0x2A9D8F, "Sky blue" to 0x49A8E0, "Blue" to 0x5A7CFA, "Violet" to 0x7B5BD6, "Pink" to 0xE26DB4,
)

/** Which of the two colours is being picked. */
private enum class Part(val title: String, val use: String) {
    Main("Main colour", "Play button, progress bar, highlights"),
    Second("Second colour", "Bars, folder icons, softer buttons");

    fun of(pair: ColourPair) = if (this == Main) pair.main else pair.second

    fun change(pair: ColourPair, colour: Int) = if (this == Main) pair.copy(main = colour) else pair.copy(second = colour)
}

@Composable
fun CustomColoursSettings(settings: Settings, announce: Announce) {
    val appearance by settings.appearance.collectAsState()
    val onChange = settings::change
    var picking by remember { mutableStateOf<Part?>(null) }
    val pair = appearance.custom
    Example()
    Part.entries.forEach { part ->
        SectionTitle(part.title)
        Text(
            part.use,
            Modifier.padding(start = 20.dp, end = 20.dp, bottom = 10.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
        Swatches(part.title, part.of(pair), { onChange { copy(custom = part.change(custom, it)) } }) { picking = part }
    }
    Row(
        Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        CodeButton(pair.main, "Change the main colour") { picking = Part.Main }
        Box(
            Modifier
                .size(width = 56.dp, height = 48.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(MaterialTheme.colorScheme.soft)
                .clickable(role = Role.Button) { onChange { copy(custom = ColourPair(custom.second, custom.main)) } }
                .semantics { contentDescription = "Swap the two colours" },
            contentAlignment = Alignment.Center,
        ) { Symbol(R.drawable.ic_swap, tint = MaterialTheme.colorScheme.onSurface) }
        CodeButton(pair.second, "Change the second colour") { picking = Part.Second }
    }
    SavedPairs(appearance, onChange, announce)
    picking?.let { part ->
        ColourPicker(part.title, part.of(pair), onClosed = { picking = null }) {
            onChange { copy(custom = part.change(custom, it)) }
        }
    }
}

/** A little of everything the colours are used for. */
@Composable
private fun Example() = Column(
    Modifier
        .padding(horizontal = 16.dp, vertical = 12.dp)
        .fillMaxWidth()
        .border(1.dp, MaterialTheme.colorScheme.soft, RoundedCornerShape(20.dp))
        .padding(bottom = 14.dp, top = 6.dp),
) {
    ItemRow("Example", "This is how it looks", leading = { IconTile(R.drawable.ic_folder_filled) })
    Column(Modifier.padding(horizontal = 14.dp)) {
        Wave(0.4f, playing = true)
        Row(
            Modifier.padding(top = 10.dp).semantics { contentDescription = "Example buttons" },
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            BigButton("Shuffle", R.drawable.ic_shuffle, joined(start = true), main = true, onClick = null)
            BigButton("Play", R.drawable.ic_play, joined(end = true), onClick = null)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Swatches(title: String, chosen: Int, onChoose: (Int) -> Unit, onPick: () -> Unit) {
    val colours = MaterialTheme.colorScheme
    val ownColour = suggestions.none { it.second == chosen }
    FlowRow(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.spacedBy(4.dp),
        maxItemsInEachRow = 6,
    ) {
        suggestions.forEach { (name, colour) ->
            Swatch(colourOf(colour), "$title: $name", colour == chosen, { onChoose(colour) })
        }
        Swatch(if (ownColour) colourOf(chosen) else colours.soft, "$title: pick any colour", ownColour, onPick) {
            val on = if (ownColour) colourOf(chosen) else colours.soft
            Symbol(
                R.drawable.ic_pick,
                Modifier.size(20.dp),
                if (contrast(on, Color.White) > contrast(on, Color.Black)) Color.White else Color.Black,
            )
        }
        // Fills the row, so that the others line up below the ones above.
        Spacer(Modifier.size(50.dp))
    }
}

@Composable
private fun Swatch(
    colour: Color,
    description: String,
    chosen: Boolean,
    onClick: () -> Unit,
    content: @Composable () -> Unit = {},
) {
    val ring = MaterialTheme.colorScheme.onSurface
    Box(
        Modifier
            .size(50.dp)
            .clip(CircleShape)
            .clickable(role = Role.RadioButton, onClick = onClick)
            .then(if (chosen) Modifier.border(2.5.dp, ring, CircleShape) else Modifier)
            .padding(5.dp)
            .background(colour, CircleShape)
            .semantics {
                contentDescription = description
                selected = chosen
            },
        contentAlignment = Alignment.Center,
    ) { content() }
}

@Composable
private fun RowScope.CodeButton(colour: Int, description: String, onClick: () -> Unit) {
    val colours = MaterialTheme.colorScheme
    Row(
        Modifier
            .weight(1f)
            .height(48.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(colours.soft)
            .clickable(onClickLabel = description, role = Role.Button, onClick = onClick),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(18.dp).background(colourOf(colour), CircleShape).border(1.dp, colours.onSurface.copy(alpha = 0.25f), CircleShape))
        Spacer(Modifier.width(10.dp))
        Text(hex(colour), color = colours.onSurface, style = MaterialTheme.typography.labelLarge)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SavedPairs(appearance: Appearance, onChange: (Appearance.() -> Appearance) -> Unit, announce: Announce) {
    val pair = appearance.custom
    val isSaved = pair in appearance.savedPairs
    SectionTitle("Saved pairs")
    FlowRow(Modifier.padding(horizontal = 12.dp)) {
        appearance.savedPairs.forEach { saved ->
            Box(
                Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .then(if (saved == pair) Modifier.background(MaterialTheme.colorScheme.soft) else Modifier)
                    .clickable(role = Role.RadioButton) { onChange { copy(custom = saved) } }
                    .semantics {
                        contentDescription = "Use ${hex(saved.main)} and ${hex(saved.second)}"
                        selected = saved == pair
                    }
                    .padding(horizontal = 8.dp, vertical = 10.dp),
            ) { TwoCircles(saved) }
        }
        if (isSaved) {
            SymbolButton(R.drawable.ic_close, "Remove this pair") {
                val before = appearance.savedPairs
                onChange { copy(savedPairs = savedPairs - pair) }
                announce("Removed the pair") { onChange { copy(savedPairs = before) } }
            }
        } else {
            SymbolButton(R.drawable.ic_add, "Save this pair") { onChange { copy(savedPairs = savedPairs + pair) } }
        }
    }
}

/** Any colour there is. Nothing changes until it is confirmed. */
@Composable
private fun ColourPicker(title: String, start: Int, onClosed: () -> Unit, onUse: (Int) -> Unit) {
    val parts = remember { FloatArray(3).also { AndroidColor.colorToHSV(start, it) } }
    var hue by remember { mutableFloatStateOf(parts[0]) }
    var saturation by remember { mutableFloatStateOf(parts[1]) }
    var brightness by remember { mutableFloatStateOf(parts[2]) }
    var code by remember { mutableStateOf(hex(start)) }
    val picked = colourFrom(code) ?: rgb(hue, saturation, brightness)
    val focus = LocalFocusManager.current

    fun slid() {
        code = hex(rgb(hue, saturation, brightness))
        focus.clearFocus()
    }

    BottomSheet(
        onClosed,
        header = {
            Row(Modifier.padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                Box(Modifier.size(width = 72.dp, height = 40.dp).background(colourOf(picked), RoundedCornerShape(14.dp)))
            }
        },
    ) { close ->
        Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(190.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .semantics { contentDescription = "Lightness and strength of the colour" }
                    .touched { x, y ->
                        saturation = x
                        brightness = 1 - y
                        slid()
                    },
            ) {
                Canvas(Modifier.fillMaxSize()) {
                    drawRect(Brush.horizontalGradient(listOf(Color.White, colourOf(rgb(hue, 1f, 1f)))))
                    drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))
                    mark(Offset(size.width * saturation, size.height * (1 - brightness)), colourOf(picked))
                }
            }
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(36.dp)
                    .clip(CircleShape)
                    .semantics { contentDescription = "Colour" }
                    .touched { x, _ ->
                        hue = x * 360
                        slid()
                    },
            ) {
                Canvas(Modifier.fillMaxSize()) {
                    drawRect(Brush.horizontalGradient(List(7) { colourOf(rgb(it * 60f, 1f, 1f)) }))
                    mark(Offset(size.width * hue / 360, size.height / 2), colourOf(rgb(hue, 1f, 1f)))
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    code,
                    onValueChange = { text ->
                        code = text.take(7)
                        colourFrom(code)?.let {
                            val typed = FloatArray(3)
                            AndroidColor.colorToHSV(it, typed)
                            hue = typed[0]
                            saturation = typed[1]
                            brightness = typed[2]
                        }
                    },
                    Modifier.width(132.dp),
                    singleLine = true,
                    isError = colourFrom(code) == null,
                    label = { Text("Code") },
                    shape = RoundedCornerShape(14.dp),
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Characters,
                        autoCorrectEnabled = false,
                        imeAction = ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
                )
                BigButton("Use this colour", R.drawable.ic_check, CircleShape, main = true) { close { onUse(picked) } }
            }
        }
    }
}

private fun rgb(hue: Float, saturation: Float, brightness: Float) =
    AndroidColor.HSVToColor(floatArrayOf(hue.coerceIn(0f, 360f), saturation, brightness)) and 0xFFFFFF

/** Where the finger is, from 0 to 1 in both directions, from the first touch until it lets go. */
@Composable
private fun Modifier.touched(onTouch: (x: Float, y: Float) -> Unit): Modifier {
    val current by rememberUpdatedState(onTouch)
    return pointerInput(Unit) {
        fun report(at: Offset) = current((at.x / size.width).coerceIn(0f, 1f), (at.y / size.height).coerceIn(0f, 1f))
        awaitEachGesture {
            val down = awaitFirstDown()
            down.consume()
            report(down.position)
            drag(down.id) {
                // Otherwise the sheet would move along.
                it.consume()
                report(it.position)
            }
        }
    }
}

private fun DrawScope.mark(at: Offset, colour: Color) {
    val radius = 12.dp.toPx()
    val inside = Offset(
        at.x.coerceIn(radius, size.width - radius),
        at.y.coerceIn(radius, size.height - radius),
    )
    drawCircle(colour, radius, inside)
    drawCircle(Color.White, radius, inside, style = Stroke(3.dp.toPx()))
    drawCircle(Color.Black.copy(alpha = 0.4f), radius + 2.dp.toPx(), inside, style = Stroke(1.dp.toPx()))
}
