package com.mybuds.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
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
@Composable
internal fun BudsPage(title: String, buds: BudsState, read: () -> Unit, back: (() -> Unit)?, content: LazyListScope.() -> Unit) {
    val ready = buds.connection is Connection.Ready
    LaunchedEffect(ready) { if (ready) read() }
    Page(title, back) {
        if (!ready) {
            item { BudsPair(connected = false, Modifier.fillMaxWidth().padding(horizontal = 48.dp, vertical = 24.dp)) }
            item { Note("These settings are kept on your buds. Connect them to see and change this.") }
            return@Page
        }
        if (buds.changeFailed) {
            item {
                Note(
                    "The buds didn't make that change. Try it again.",
                    Modifier.semantics { liveRegion = LiveRegionMode.Polite }, error = true,
                )
            }
        }
        content()
    }
}
