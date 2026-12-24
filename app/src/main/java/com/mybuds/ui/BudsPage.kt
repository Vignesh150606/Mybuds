package com.mybuds.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.mybuds.BudsState
import com.mybuds.Connection
import com.mybuds.protocol.BassLevel
import com.mybuds.protocol.CustomEq
import com.mybuds.protocol.TouchControl

/** Changes to the buds themselves, as opposed to how Mybuds uses them. */
class BudsActions(
    val setSwitch: (id: Int, on: Boolean) -> Unit = { _, _ -> },
    val setPreset: (Int) -> Unit = {},
    val useCustomEq: (CustomEq) -> Unit = {},
    val addCustomEq: (CustomEq) -> Unit = {},
    val deleteCustomEq: (CustomEq) -> Unit = {},
    val setBass: (BassLevel) -> Unit = {},
    val setTouch: (TouchControl) -> Unit = {},
    val setHoldModes: (Int) -> Unit = {},
    val startFinding: () -> Unit = {},
    val stopFinding: () -> Unit = {},
)

/** A page of settings kept on the buds. Reads them when it opens, and again after a reconnection. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BudsPage(title: String, buds: BudsState, read: () -> Unit, back: () -> Unit, content: LazyListScope.() -> Unit) {
    val ready = buds.connection is Connection.Ready
    LaunchedEffect(ready) { if (ready) read() }
    Scaffold(
        topBar = { TopAppBar(title = { Text(title) }, navigationIcon = { BackButton(back) }) },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding)) {
            if (!ready) {
                item {
                    Text(
                        "These settings are kept on your buds. Connect them to see and change this.",
                        Modifier.padding(horizontal = Edge, vertical = 8.dp),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
                return@LazyColumn
            }
            if (buds.changeFailed) {
                item {
                    Text(
                        "The buds didn't make that change. Try it again.",
                        Modifier.padding(horizontal = Edge, vertical = 8.dp).semantics { liveRegion = LiveRegionMode.Polite },
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
            }
            content()
        }
    }
}

@Composable
internal fun RadioRow(title: String, supporting: String?, selected: Boolean, edge: Boolean = true, onSelect: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .selectable(selected, role = Role.RadioButton, onClick = onSelect)
            .heightIn(min = 56.dp)
            .padding(horizontal = if (edge) Edge else 0.dp, vertical = 8.dp),
        Arrangement.spacedBy(16.dp),
        Alignment.CenterVertically,
    ) {
        RadioButton(selected, onClick = null)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (supporting != null) Supporting(supporting)
        }
    }
}
