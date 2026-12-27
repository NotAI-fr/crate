package app.crate.player.ui

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.progressSemantics
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import app.crate.player.R
import app.crate.player.equaliser.Curve
import app.crate.player.equaliser.OutputKind
import app.crate.player.equaliser.Preset
import app.crate.player.equaliser.Tuning
import app.crate.player.settings.Behaviour
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt

@get:DrawableRes
val OutputKind.icon: Int
    get() = when (this) {
        OutputKind.Speaker, OutputKind.Other -> R.drawable.ic_volume
        OutputKind.Wired -> R.drawable.ic_headphones
        OutputKind.Usb -> R.drawable.ic_usb
        OutputKind.Bluetooth -> R.drawable.ic_bluetooth
    }

/** Written as +2, −1.5 or 0. */
fun decibels(db: Double): String {
    val halves = (db * 2).roundToInt()
    val size = abs(halves / 2.0).toString().removeSuffix(".0")
    return if (halves == 0) "0" else if (halves > 0) "+$size" else "−$size"
}

/** The three that are enough for most people. */
@Composable
fun ToneSliders(tuning: Tuning, onTune: (Tuning.() -> Tuning) -> Unit) {
    ToneSlider("Bass", tuning.bass) { onTune { copy(bass = it) } }
    ToneSlider("Mids", tuning.mids) { onTune { copy(mids = it) } }
    ToneSlider("Treble", tuning.treble) { onTune { copy(treble = it) } }
}

/** Filled from the middle, where it changes nothing. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ToneSlider(title: String, value: Double, onChange: (Double) -> Unit) = Setting(title, null, decibels(value)) {
    val colours = MaterialTheme.colorScheme
    val most = Tuning.TONE.endInclusive.toFloat()
    val slider = remember { SliderState(value.toFloat(), steps = (most * 4).toInt() - 1, trackRange = -most..most) }
    SideEffect { slider.value = value.toFloat() }
    Slider(
        state = slider,
        onValueChange = { new -> ((new * 2).roundToInt() / 2.0).let { if (it != value) onChange(it) } },
        modifier = Modifier.graspable().fillMaxWidth().height(40.dp).semantics {
            contentDescription = title
            stateDescription = decibels(value)
        },
        thumb = { GraspableThumb() },
        track = {
            Canvas(Modifier.fillMaxWidth().height(24.dp)) {
                val line = 4.dp.toPx()
                val middle = size.height / 2
                val mark = line / 2 + (size.width - line) * (value.toFloat() / most + 1) / 2
                drawLine(colours.empty, Offset(line / 2, middle), Offset(size.width - line / 2, middle), line, StrokeCap.Round)
                drawLine(colours.primary, Offset(size.width / 2, middle), Offset(mark, middle), line, StrokeCap.Round)
                drawCircle(if (value == 0.0) colours.onSurfaceVariant else colours.primary, line, Offset(size.width / 2, middle))
                drawRoundRect(colours.primary, Offset(mark - line / 2, 0f), Size(line, size.height), CornerRadius(line / 2))
            }
        },
    )
}

/** For Crate's own music, in percent, with a dot where it is as in the files. The buttons on the phone do the rest. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VolumeSlider(volume: Int, onChange: (Int) -> Unit, modifier: Modifier = Modifier) {
    val colours = MaterialTheme.colorScheme
    val slider = remember { SliderState(volume.toFloat(), trackRange = 0f..Behaviour.MOST_VOLUME.toFloat()) }
    SideEffect { slider.value = volume.toFloat() }
    val percent = "$volume%"
    Row(modifier.padding(start = 32.dp, end = 20.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
        Symbol(R.drawable.ic_volume)
        Slider(
            state = slider,
            onValueChange = { new ->
                // 100 is easy to hit.
                new.roundToInt().let { if (abs(it - 100) <= 2) 100 else it }.let { if (it != volume) onChange(it) }
            },
            modifier = Modifier.weight(1f).graspable().fillMaxWidth().height(44.dp).semantics {
                contentDescription = "Crate's volume"
                stateDescription = percent
            },
            thumb = { GraspableThumb() },
            track = {
                Canvas(Modifier.fillMaxWidth().height(24.dp)) {
                    val line = 4.dp.toPx()
                    val middle = size.height / 2
                    fun x(percent: Int) = line / 2 + (size.width - line) * percent / Behaviour.MOST_VOLUME
                    val mark = x(volume)
                    drawLine(colours.empty, Offset(mark, middle), Offset(size.width - line / 2, middle), line, StrokeCap.Round)
                    drawLine(colours.primary, Offset(line / 2, middle), Offset(mark, middle), line, StrokeCap.Round)
                    drawCircle(if (volume < 100) colours.onSurfaceVariant else colours.primary, line, Offset(x(100), middle))
                    drawRoundRect(colours.primary, Offset(mark - line / 2, 0f), Size(line, size.height), CornerRadius(line / 2))
                }
            },
        )
        Box(contentAlignment = Alignment.CenterEnd) {
            val style = MaterialTheme.typography.bodyMedium
            // As wide as it ever gets, so that the slider doesn't change length.
            Text("100%", Modifier.graphicsLayer { alpha = 0f }.clearAndSetSemantics {}, style = style)
            Text(percent, color = colours.onSurfaceVariant, style = style)
        }
    }
}

/** What the preset and the sliders do together, from low sounds to high ones. */
@Composable
fun CurvePicture(tuning: Tuning, preset: Preset, modifier: Modifier = Modifier) {
    val colours = MaterialTheme.colorScheme
    val line = remember(tuning, preset) { Curve.of(tuning, preset, avoidDistortion = false).db }
    val strength by animateFloatAsState(if (tuning.on) 1f else 0.35f, label = "curve")
    Column(modifier.padding(horizontal = 16.dp, vertical = 8.dp).background(colours.onSurface.copy(alpha = 0.06f), RoundedCornerShape(24.dp)).padding(horizontal = 16.dp).padding(top = 12.dp, bottom = 8.dp)) {
        Canvas(Modifier.fillMaxWidth().height(92.dp)) {
            val middle = size.height / 2
            fun at(i: Int) = Offset(size.width * i / line.lastIndex, middle - (line[i].toFloat() / CURVE_DB).coerceIn(-1f, 1f) * middle)
            val path = Path().apply {
                moveTo(at(0).x, at(0).y)
                for (i in 1..line.lastIndex) lineTo(at(i).x, at(i).y)
            }
            drawLine(colours.onSurface.copy(alpha = 0.25f), Offset(0f, middle), Offset(size.width, middle), 1.dp.toPx())
            val filled = Path().apply {
                addPath(path)
                lineTo(size.width, middle)
                lineTo(0f, middle)
                close()
            }
            drawPath(filled, colours.primary, alpha = 0.16f * strength)
            drawPath(path, colours.primary, alpha = strength, style = Stroke(3.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), Arrangement.SpaceBetween) {
            for (name in listOf("Bass", "Mids", "Treble")) Text(name, color = colours.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
    }
}

/** How far up and down [CurvePicture] reaches. */
private const val CURVE_DB = 9f

/** An upright slider for each octave, with the line they make together. */
@Composable
fun BandSliders(tuning: Tuning, preset: Preset, onChange: (index: Int, db: Double) -> Unit, modifier: Modifier = Modifier) {
    val colours = MaterialTheme.colorScheme
    val most = Tuning.BAND.endInclusive.toFloat()
    val strength by animateFloatAsState(if (tuning.on) 1f else 0.35f, label = "curve")
    // Three points for every slider, starting half a slider before the first.
    val line = remember(tuning, preset) { List(28) { tuning.at(Tuning.BANDS[0] * 2.0.pow(it / 3.0), preset).toFloat() } }
    Row(
        modifier
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .background(colours.onSurface.copy(alpha = 0.06f), RoundedCornerShape(24.dp))
            .padding(horizontal = 4.dp, vertical = 10.dp)
            .fillMaxWidth(),
    ) {
        Tuning.BANDS.forEachIndexed { index, hz ->
            val total = tuning.at(hz, preset).coerceIn(Tuning.BAND)
            val shown by rememberUpdatedState(total)
            val change by rememberUpdatedState(onChange)
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(decibels(total), style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false)
                Box(
                    Modifier
                        .padding(vertical = 6.dp)
                        .fillMaxWidth()
                        .height(280.dp)
                        .semantics {
                            contentDescription = "${pitch(hz)} hertz"
                            stateDescription = decibels(shown)
                            setProgress { change(index, halves(it.toDouble())); true }
                        }
                        .progressSemantics(total.toFloat(), -most..most)
                        .pointerInput(index) {
                            var at = 0f
                            detectVerticalDragGestures(onDragStart = { at = shown.toFloat() }) { touch, amount ->
                                touch.consume()
                                at = (at - amount / size.height * 2 * most).coerceIn(-most, most)
                                val new = halves(at.toDouble())
                                if (new != halves(shown)) change(index, new)
                            }
                        }
                        .drawBehind {
                            fun y(db: Float) = size.height / 2 * (1 - (db / most).coerceIn(-1f, 1f))
                            val middle = size.width / 2
                            val thick = 4.dp.toPx()
                            drawLine(colours.empty, Offset(middle, thick / 2), Offset(middle, size.height - thick / 2), thick, StrokeCap.Round)
                            drawLine(colours.onSurface.copy(alpha = 0.25f), Offset(0f, size.height / 2), Offset(size.width, size.height / 2), 1.dp.toPx())
                            drawStretch(line, index, ::y, colours.primary.copy(alpha = 0.55f * strength))
                            val wide = 24.dp.toPx().coerceAtMost(size.width - 4.dp.toPx())
                            val high = 8.dp.toPx()
                            drawRoundRect(colours.primary, Offset(middle - wide / 2, y(total.toFloat()) - high / 2), Size(wide, high), CornerRadius(high / 2))
                        },
                )
                Text(pitch(hz), color = colours.onSurfaceVariant, style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false)
            }
        }
    }
}

/** The part of the line that belongs to one slider: from halfway the one before to halfway the next. */
private fun DrawScope.drawStretch(line: List<Float>, index: Int, y: (Float) -> Float, colour: Color) {
    val here = index * 3
    val width = size.width
    val third = width / 3
    fun between(a: Int, b: Int) = (line[a] + line[b]) / 2
    val points = buildList<Pair<Float, Float>> {
        if (index > 0) {
            add(0f to between(here - 2, here - 1))
            add(width / 2 - third to line[here - 1])
        }
        add(width / 2 to line[here])
        if (here < line.lastIndex) {
            add(width / 2 + third to line[here + 1])
            add(width to between(here + 1, here + 2))
        }
    }
    val path = Path()
    points.forEachIndexed { i, (x, db) -> if (i == 0) path.moveTo(x, y(db)) else path.lineTo(x, y(db)) }
    drawPath(path, colour, style = Stroke(2.5.dp.toPx(), join = StrokeJoin.Round))
}

private fun halves(db: Double) = (db * 2).roundToInt() / 2.0

private fun pitch(hz: Double) = if (hz < 1000) "${hz.toInt()}" else "${(hz / 1000).roundToInt()}k"
