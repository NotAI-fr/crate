package app.crate.player.equaliser

import app.crate.player.playback.Undo
import app.crate.player.settings.Behaviour
import app.crate.player.settings.Settings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** Keeps a tuning for everything that music is heard from, and applies the one for what is used now. */
class Equaliser(
    scope: CoroutineScope,
    private val settings: Settings,
    val current: StateFlow<Output>,
    /** Lets the user choose another output. */
    val chooseOutput: () -> Unit,
) {
    val state: StateFlow<EqualiserSettings> = settings.equaliser

    /** Has how loud Crate's own music is. */
    val behaviour: StateFlow<Behaviour> = settings.behaviour

    /** For the players, which read it from their own threads. */
    @Volatile
    var curve: Curve? = null
        private set

    private val _shown = MutableStateFlow(current.value.key)

    /** The output that the settings are about, by key. It goes along when another one is connected. */
    val shown: StateFlow<String> = _shown.asStateFlow()

    init {
        scope.launch {
            // Also when it was missing from a backup that was restored.
            combine(current, state) { output, known -> output.takeIf { it.key !in known.outputs } }.distinctUntilChanged().collect { new ->
                if (new != null) settings.changeEqualiser { copy(outputs = outputs + (new.key to KnownOutput(new))) }
            }
        }
        scope.launch { current.collect { _shown.value = it.key } }
        scope.launch {
            combine(current, state) { output, known ->
                val tuning = known.tuning(output.key)
                if (tuning.on) Triple(tuning, known.find(tuning.preset), known.avoidDistortion) else null
            }.distinctUntilChanged().map { it?.let { (tuning, preset, avoid) -> Curve.of(tuning, preset, avoid) } }.collect { curve = it }
        }
    }

    fun setVolume(percent: Int) = settings.changeBehaviour { copy(volume = percent) }

    fun show(output: String) {
        _shown.value = output
    }

    private fun change(output: String, change: Tuning.() -> Tuning) = settings.changeEqualiser {
        // One that was connected this very moment may not be noted yet.
        val known = outputs[output] ?: current.value.takeIf { it.key == output }?.let(::KnownOutput) ?: return@changeEqualiser this
        copy(outputs = outputs + (output to known.copy(tuning = known.tuning.change())))
    }

    fun switch(output: String, on: Boolean) = change(output) { copy(on = on) }

    /** Turns it on as well, like everything that is meant to be heard. */
    fun choose(output: String, preset: String) = change(output) { Tuning(on = true, preset) }

    fun tune(output: String, change: Tuning.() -> Tuning) = change(output) { change().copy(on = true) }

    /** Back to the preset as it is. */
    fun reset(output: String): Undo {
        val before = state.value.tuning(output)
        change(output) { reset() }
        return { change(output) { before } }
    }

    fun avoidDistortion(on: Boolean) = settings.changeEqualiser { copy(avoidDistortion = on) }

    /** Adds presets from files, and returns what they are called now. Those that are there already stay as they are. */
    fun add(presets: List<Preset>): List<String> = presets.map { preset ->
        val there = state.value.presets.find { it.points == preset.points && it.name.startsWith(preset.name) }
        if (there != null) return@map there.name
        val name = state.value.freeName(preset.name)
        settings.changeEqualiser { copy(presets = this.presets + preset.copy(name = name)) }
        name
    }

    /** Makes a preset of all that is set for [output] and uses it there. One of the user's own with that name is replaced. */
    fun save(output: String, name: String): Undo {
        val before = state.value
        val tuning = before.tuning(output)
        val from = before.find(tuning.preset)
        // As fine as what it is made from.
        val pitches = (Curve.PITCHES.toList() + from.points.map { it.hz }).distinct().sorted()
        val free = if (builtInPresets.any { it.name == name }) before.freeName(name) else name
        val preset = Preset(free, pitches.map { Point(it, tuning.at(it, from)) })
        settings.changeEqualiser {
            val new = if (presets.any { it.name == free }) presets.map { if (it.name == free) preset else it } else presets + preset
            copy(presets = new)
        }
        change(output) { Tuning(on, free) }
        return backTo(before)
    }

    fun rename(preset: String, name: String): Undo {
        val before = state.value
        if (name == preset) return {}
        val free = before.freeName(name)
        settings.changeEqualiser {
            copy(
                presets = presets.map { if (it.name == preset) it.copy(name = free) else it },
                outputs = outputs.mapValues { (_, known) ->
                    if (known.tuning.preset == preset) known.copy(tuning = known.tuning.copy(preset = free)) else known
                },
            )
        }
        return backTo(before)
    }

    /** What used it goes back to a flat sound. */
    fun delete(preset: String): Undo {
        val before = state.value
        settings.changeEqualiser {
            copy(
                presets = presets.filter { it.name != preset },
                outputs = outputs.mapValues { (_, known) ->
                    if (known.tuning.preset == preset) known.copy(tuning = Tuning(known.tuning.on)) else known
                },
            )
        }
        return backTo(before)
    }

    fun forget(output: String): Undo {
        val before = state.value
        if (shown.value == output) show(current.value.key)
        settings.changeEqualiser { copy(outputs = outputs - output) }
        return backTo(before)
    }

    private fun backTo(before: EqualiserSettings): Undo = { settings.changeEqualiser { before } }
}
