package com.mybuds.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.mybuds.BudsState
import com.mybuds.R
import com.mybuds.protocol.BassLevel
import com.mybuds.protocol.CustomEq
import com.mybuds.protocol.EqBand
import com.mybuds.protocol.PRESETS
import com.mybuds.protocol.SwitchId
import kotlin.math.roundToInt

private const val MAX_NAME = 16
private val BANDS = listOf(62, 250, 1_000, 4_000, 8_000, 16_000)

@Composable
fun SoundScreen(buds: BudsState, actions: BudsActions, read: () -> Unit, back: (() -> Unit)? = null) {
    val settings = buds.settings
    var naming by rememberSaveable { mutableStateOf(false) }
    if (naming) {
        NameDialog("New equaliser", "", "Add", { naming = false }) { name ->
            actions.addCustomEq(CustomEq(0, name, -6, 6, BANDS.map { EqBand(it, 0) }))
        }
    }

    BudsPage("Sound", buds, read, back) {
        if (settings.preset != null) {
            item { SectionTitle("Equaliser", top = 0) }
            item {
                val ids = PRESETS.keys.toList()
                PillSelector(
                    PRESETS.values.toList(), ids.indexOf(settings.preset),
                    Modifier.padding(horizontal = Edge), MaterialTheme.colorScheme.surfaceContainer,
                ) { actions.setPreset(ids[it]) }
            }
            if (settings.customEqs != null) {
                item { Spacer(Modifier.height(12.dp)) }
                item { CustomEqs(settings.customEqs, settings.preset, buds.changeFailed, actions) { naming = true } }
            }
        }
        val boosted = settings.switches[SwitchId.BASS_WAVE]
        if (boosted != null) {
            item { SectionTitle("Bass") }
            item {
                Group {
                    SwitchRow("BassWave", "Adds bass on top of the equaliser", boosted, R.drawable.ic_bass) {
                        actions.setSwitch(SwitchId.BASS_WAVE, it)
                    }
                    AnimatedVisibility(boosted && settings.bass != null) {
                        settings.bass?.let { BassSlider(it, buds.changeFailed, actions.setBass) }
                    }
                }
            }
        }
        val gaming = settings.switches[SwitchId.GAME_MODE]
        if (gaming != null) {
            item { SectionTitle("Games") }
            item {
                Group {
                    SwitchRow("Game mode", "Less delay between picture and sound", gaming, R.drawable.ic_game) {
                        actions.setSwitch(SwitchId.GAME_MODE, it)
                    }
                }
            }
        }
    }
}

@Composable
private fun CustomEqs(eqs: List<CustomEq>, inUse: Int, failed: Boolean, actions: BudsActions, add: () -> Unit) {
    Group {
        eqs.forEach { eq ->
            val selected = inUse == eq.id
            RadioRow(eq.name, "Your own", selected, { if (!selected) CurvePreview(eq) }) { actions.useCustomEq(eq) }
            AnimatedVisibility(selected) { CustomEqEditor(eq, failed, actions) }
        }
        TextButton(add, Modifier.padding(horizontal = 8.dp, vertical = 8.dp)) { Text("Add your own") }
    }
}

/** A smooth line through the level of each band. */
private fun DrawScope.curve(levels: List<Int>, range: IntRange, color: Color, stroke: Float) {
    val points = levels.mapIndexed { index, level ->
        val up = (level - range.first) / (range.last - range.first).toFloat()
        Offset(size.width * (index + 0.5f) / levels.size, size.height * (1 - up))
    }
    val path = Path()
    points.forEachIndexed { index, point ->
        if (index == 0) {
            path.moveTo(point.x, point.y)
        } else {
            val before = points[index - 1]
            val half = (before.x + point.x) / 2
            path.cubicTo(half, before.y, half, point.y, point.x, point.y)
        }
    }
    drawPath(path, color, style = Stroke(stroke, cap = StrokeCap.Round))
}

@Composable
private fun CurvePreview(eq: CustomEq) {
    val color = MaterialTheme.colorScheme.primary
    Canvas(Modifier.size(64.dp, 28.dp)) { curve(eq.bands.map { it.decibels }, eq.min..eq.max, color, 2.dp.toPx()) }
}

@Composable
private fun CustomEqEditor(eq: CustomEq, failed: Boolean, actions: BudsActions) {
    // Starts again from what the buds have, also when they turned a change down.
    var levels by remember(eq, failed) { mutableStateOf(eq.bands.map { it.decibels }) }
    // Locked at first, because a scroll that starts on an upright slider would move it.
    var editing by rememberSaveable(eq.id) { mutableStateOf(false) }
    var renaming by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf(false) }

    Column {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
            levels.forEach { level ->
                Text(
                    signed(level), Modifier.weight(1f).clearAndSetSemantics {},
                    style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center,
                )
            }
        }
        val line = MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp).height(200.dp)
                .drawBehind { curve(levels, eq.min..eq.max, line, 3.dp.toPx()) },
        ) {
            eq.bands.forEachIndexed { index, band ->
                Fader(
                    if (band.hertz >= 1_000) "${band.hertz / 1_000} kHz" else "${band.hertz} Hz",
                    levels[index],
                    eq.min..eq.max,
                    editing,
                    Modifier.weight(1f),
                    { level -> levels = levels.toMutableList().also { it[index] = level } },
                    { actions.useCustomEq(eq.copy(bands = eq.bands.zip(levels) { old, level -> old.copy(decibels = level) })) },
                )
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp).clearAndSetSemantics {}) {
            eq.bands.forEach { band ->
                Text(
                    if (band.hertz >= 1_000) "${band.hertz / 1_000}k" else "${band.hertz}", Modifier.weight(1f),
                    style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center,
                )
            }
        }
        FlowRow(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp), Arrangement.spacedBy(4.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            FilledTonalButton({ editing = !editing }) { Text(if (editing) "Done" else "Edit levels") }
            TextButton({ renaming = true }) { Text("Rename") }
            TextButton({ deleting = true }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
        }
    }

    if (renaming) {
        NameDialog("Rename equaliser", eq.name, "Rename", { renaming = false }) { actions.useCustomEq(eq.copy(name = it)) }
    }
    if (deleting) {
        AlertDialog(
            onDismissRequest = { deleting = false },
            title = { Text("Delete ${eq.name}?") },
            text = { Text("It will be removed from your buds. This can't be undone.") },
            confirmButton = {
                TextButton({
                    deleting = false
                    actions.deleteCustomEq(eq)
                }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton({ deleting = false }) { Text("Keep") } },
        )
    }
}

private fun signed(level: Int) = "%+d".format(level).replace("+0", "0")

/** Material's own slider stood on end, as this version has no upright one to offer. */
@Composable
private fun Fader(pitch: String, level: Int, range: IntRange, enabled: Boolean, modifier: Modifier, onChange: (Int) -> Unit, onDone: () -> Unit) {
    LevelSlider(
        pitch, "${signed(level)} dB", level, range, enabled,
        modifier
            .graphicsLayer {
                rotationZ = -90f
                transformOrigin = TransformOrigin(0f, 0f)
            }
            .layout { slider, space ->
                val placed = slider.measure(Constraints.fixed(space.maxHeight, space.maxWidth))
                layout(space.maxWidth, space.maxHeight) { placed.place(-placed.width, 0) }
            },
        onChange, onDone = onDone,
    )
}

@Composable
private fun BassSlider(bass: BassLevel, failed: Boolean, setBass: (BassLevel) -> Unit) {
    var level by remember(bass, failed) { mutableIntStateOf(bass.value) }
    Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 12.dp)) {
        Row(Modifier.fillMaxWidth().clearAndSetSemantics {}, Arrangement.SpaceBetween) {
            Text("Strength", style = MaterialTheme.typography.bodyLarge)
            Text(signed(level), style = MaterialTheme.typography.titleMedium)
        }
        LevelSlider("Strength", signed(level), level, bass.min..bass.max, true, Modifier.fillMaxWidth(), { level = it }) {
            setBass(bass.copy(value = level))
        }
    }
}

/** Reports every step while dragging, and once more when let go, so the buds get one change and not dozens. */
@Composable
internal fun LevelSlider(
    label: String,
    value: String,
    level: Int,
    range: IntRange,
    enabled: Boolean,
    modifier: Modifier,
    onChange: (Int) -> Unit,
    step: Int = 1,
    onDone: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Slider(
        level.toFloat(),
        { onChange(it.roundToInt()) },
        modifier.semantics {
            contentDescription = label
            stateDescription = value
        },
        enabled = enabled,
        valueRange = range.first.toFloat()..range.last.toFloat(),
        steps = (range.last - range.first) / step - 1,
        onValueChangeFinished = onDone,
        colors = SliderDefaults.colors(
            activeTickColor = Color.Transparent,
            inactiveTickColor = Color.Transparent,
            // Paler while locked, but still easy to read.
            disabledThumbColor = colors.primary.copy(alpha = 0.55f),
            disabledActiveTrackColor = colors.primary.copy(alpha = 0.55f),
            disabledInactiveTrackColor = colors.secondaryContainer,
            disabledActiveTickColor = Color.Transparent,
            disabledInactiveTickColor = Color.Transparent,
        ),
    )
}

@Composable
private fun NameDialog(title: String, name: String, action: String, close: () -> Unit, onName: (String) -> Unit) {
    var text by rememberSaveable { mutableStateOf(name) }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(title) },
        text = {
            OutlinedTextField(text, { text = it.take(MAX_NAME) }, label = { Text("Name") }, singleLine = true)
        },
        confirmButton = {
            TextButton(
                {
                    close()
                    onName(text.trim())
                },
                enabled = text.isNotBlank(),
            ) { Text(action) }
        },
        dismissButton = { TextButton(close) { Text("Cancel") } },
    )
}
