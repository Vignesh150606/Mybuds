package com.mybuds.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.mybuds.Connection
import com.mybuds.ScreenState
import com.mybuds.automation.RuleSettings
import com.mybuds.protocol.PRESETS

/** Chooses which apps' pauses count. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppsScreen(
    state: ScreenState,
    hasAccess: Boolean,
    updateRule: (RuleSettings) -> Unit,
    openAccess: () -> Unit,
    openAppSettings: () -> Unit,
    back: () -> Unit,
) {
    Scaffold(
        topBar = { TopAppBar(title = { Text("Choose apps") }, navigationIcon = { BackButton(back) }) },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding)) {
            if (!hasAccess) {
                item { AccessRequest(openAccess, openAppSettings) }
                return@LazyColumn
            }
            item {
                Text(
                    if (state.apps.isEmpty()) "Play something with your buds connected, and the app will show up here."
                    else "Switch to transparency when these apps pause. New apps appear after they play something.",
                    Modifier.padding(horizontal = Edge, vertical = 8.dp),
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
            items(state.apps, key = { it.packageName }) { app ->
                val ignored = state.rule.ignoredApps
                SwitchRow(app.name, null, app.packageName !in ignored) { counts ->
                    updateRule(
                        state.rule.copy(ignoredApps = if (counts) ignored - app.packageName else ignored + app.packageName),
                    )
                }
            }
        }
    }
}

/** Chooses which equaliser each app plays with. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppSoundsScreen(
    state: ScreenState,
    hasAccess: Boolean,
    updateRule: (RuleSettings) -> Unit,
    openAccess: () -> Unit,
    openAppSettings: () -> Unit,
    readSound: () -> Unit,
    back: () -> Unit,
) {
    // The app being changed, or an empty name for every other app.
    var changing by rememberSaveable { mutableStateOf<String?>(null) }
    val rule = state.rule
    val ready = state.buds.connection is Connection.Ready
    // For the names of the user's own equalisers.
    LaunchedEffect(ready) { if (ready) readSound() }
    val sounds = PRESETS + state.buds.settings.customEqs.orEmpty().associate { it.id to it.name }
    fun name(sound: Int?) = if (sound == null) "Leave as it is" else sounds[sound] ?: "Your own"

    changing?.let { app ->
        val current = if (app.isEmpty()) rule.otherAppsSound else rule.appSounds[app]
        SoundDialog(
            state.apps.find { it.packageName == app }?.name ?: "Every other app",
            // Keeps a choice in the list when its name isn't known yet.
            (listOf(null) + (sounds.keys + setOfNotNull(current))).map { it to if (it == null && app.isNotEmpty()) "Same as every other app" else name(it) },
            current,
            { changing = null },
        ) { sound ->
            updateRule(
                when {
                    app.isEmpty() -> rule.copy(otherAppsSound = sound)
                    sound == null -> rule.copy(appSounds = rule.appSounds - app)
                    else -> rule.copy(appSounds = rule.appSounds + (app to sound))
                },
            )
        }
    }

    Scaffold(
        topBar = { TopAppBar(title = { Text("Sound for each app") }, navigationIcon = { BackButton(back) }) },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding)) {
            if (!hasAccess) {
                item { AccessRequest(openAccess, openAppSettings) }
                return@LazyColumn
            }
            item {
                Text(
                    if (state.apps.isEmpty()) "Play something with an automation on, and the app will show up here."
                    else "The equaliser changes when one of these apps starts playing. New apps appear after they play something.",
                    Modifier.padding(horizontal = Edge, vertical = 8.dp),
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
            items(state.apps, key = { it.packageName }) { app ->
                val own = rule.appSounds[app.packageName]
                LinkRow(app.name, if (own == null) "Same as every other app" else name(own)) { changing = app.packageName }
            }
            item { LinkRow("Every other app", name(rule.otherAppsSound)) { changing = "" } }
        }
    }
}

@Composable
private fun SoundDialog(title: String, choices: List<Pair<Int?, String>>, current: Int?, close: () -> Unit, onPick: (Int?) -> Unit) {
    AlertDialog(
        onDismissRequest = close,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                choices.forEach { (sound, name) ->
                    RadioRow(name, null, sound == current, edge = false) {
                        close()
                        onPick(sound)
                    }
                }
            }
        },
        confirmButton = { TextButton(close) { Text("Cancel") } },
    )
}

@Composable
private fun AccessRequest(openAccess: () -> Unit, openAppSettings: () -> Unit) {
    Column(Modifier.padding(horizontal = Edge, vertical = 8.dp), Arrangement.spacedBy(16.dp)) {
        Text(
            "To tell apps apart, Mybuds needs notification access. Android has no narrower permission for this. " +
                "Mybuds only checks which app is playing and doesn't read your notifications.",
            style = MaterialTheme.typography.bodyLarge,
        )
        Button(openAccess) { Text("Allow notification access") }
        Text(
            "If Android calls it a restricted setting, open app settings, tap the menu in the top corner, " +
                "choose Allow restricted settings, then try again.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        TextButton(openAppSettings) { Text("Open app settings") }
    }
}
