package com.mybuds.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.mybuds.BudsState
import com.mybuds.protocol.BassLevel
import com.mybuds.protocol.CustomEq
import com.mybuds.protocol.EqBand
import com.mybuds.protocol.PRESETS
import com.mybuds.protocol.SwitchId
import kotlin.math.roundToInt

private const val MAX_NAME = 16
private val BANDS = listOf(62, 250, 1_000, 4_000, 8_000, 16_000)

@Composable
fun SoundScreen(buds: BudsState, actions: BudsActions, read: () -> Unit, back: () -> Unit) {
    val settings = buds.settings
    var naming by rememberSaveable { mutableStateOf(false) }
    if (naming) {
        NameDialog("New equaliser", "", "Add", { naming = false }) { name ->
            actions.addCustomEq(CustomEq(0, name, -6, 6, BANDS.map { EqBand(it, 0) }))
        }
    }

    BudsPage("Sound", buds, read, back) {
        if (settings.preset != null) {
            item { SectionTitle("Equaliser") }
            items(PRESETS.entries.toList(), key = { "preset${it.key}" }) { (id, name) ->
                RadioRow(name, null, settings.preset == id) { actions.setPreset(id) }
            }
            items(settings.customEqs.orEmpty(), key = { "custom${it.id}" }) { eq ->
                val selected = settings.preset == eq.id
                Column {
                    RadioRow(eq.name, "Your own", selected) { actions.useCustomEq(eq) }
                    if (selected) CustomEqEditor(eq, buds.changeFailed, actions)
                }
            }
            if (settings.customEqs != null) {
                item { TextButton({ naming = true }, Modifier.padding(horizontal = 4.dp)) { Text("Add your own") } }
            }
        }
        val boosted = settings.switches[SwitchId.BASS_WAVE]
        if (boosted != null) {
            item { SectionTitle("Bass") }
            item {
                SwitchRow("BassWave", "Adds bass on top of the equaliser", boosted) {
                    actions.setSwitch(SwitchId.BASS_WAVE, it)
                }
            }
            if (boosted && settings.bass != null) item { BassSlider(settings.bass, buds.changeFailed, actions.setBass) }
        }
        val gaming = settings.switches[SwitchId.GAME_MODE]
        if (gaming != null) {
            item { SectionTitle("Games") }
            item {
                SwitchRow("Game mode", "Less delay between picture and sound", gaming) {
                    actions.setSwitch(SwitchId.GAME_MODE, it)
                }
            }
        }
    }
}

@Composable
private fun CustomEqEditor(eq: CustomEq, failed: Boolean, actions: BudsActions) {
    // Starts again from what the buds have, also when they turned a change down.
    var levels by remember(eq, failed) { mutableStateOf(eq.bands.map { it.decibels }) }
    var renaming by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf(false) }

    Column(Modifier.padding(horizontal = Edge)) {
        eq.bands.forEachIndexed { index, band ->
            val pitch = if (band.hertz >= 1_000) "${band.hertz / 1_000} kHz" else "${band.hertz} Hz"
            LevelSlider(
                pitch,
                "%+d dB".format(levels[index]).replace("+0", "0"),
                levels[index],
                eq.min..eq.max,
                { level -> levels = levels.toMutableList().also { it[index] = level } },
                { actions.useCustomEq(eq.copy(bands = eq.bands.zip(levels) { old, level -> old.copy(decibels = level) })) },
            )
        }
    }
    Row(Modifier.padding(horizontal = 4.dp)) {
        TextButton({ renaming = true }) { Text("Rename") }
        TextButton({ deleting = true }) { Text("Delete") }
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

@Composable
private fun BassSlider(bass: BassLevel, failed: Boolean, setBass: (BassLevel) -> Unit) {
    var level by remember(bass, failed) { mutableIntStateOf(bass.value) }
    Column(Modifier.padding(horizontal = Edge)) {
        LevelSlider("Strength", "%+d".format(level).replace("+0", "0"), level, bass.min..bass.max, { level = it }) {
            setBass(bass.copy(value = level))
        }
    }
}

/** Reports every step while dragging, and once more when let go, so the buds get one change and not dozens. */
@Composable
private fun LevelSlider(
    label: String,
    value: String,
    level: Int,
    range: IntRange,
    onChange: (Int) -> Unit,
    onDone: () -> Unit,
) {
    Column(Modifier.padding(vertical = 4.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            Text(value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Slider(
            level.toFloat(),
            { onChange(it.roundToInt()) },
            Modifier.semantics {
                contentDescription = label
                stateDescription = value
            },
            valueRange = range.first.toFloat()..range.last.toFloat(),
            steps = range.last - range.first - 1,
            onValueChangeFinished = onDone,
        )
    }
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
