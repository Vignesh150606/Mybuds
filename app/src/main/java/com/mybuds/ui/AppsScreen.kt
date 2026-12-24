package com.mybuds.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.mybuds.ScreenState
import com.mybuds.automation.RuleSettings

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
