package com.mybuds.ui

import androidx.annotation.DrawableRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mybuds.R
import kotlinx.coroutines.launch

internal val Edge = 16.dp

enum class Tab(val label: String, @DrawableRes val icon: Int) {
    BUDS("Buds", R.drawable.ic_buds),
    AUTOMATIONS("Automations", R.drawable.ic_automation),
    SOUND("Sound", R.drawable.ic_sound),
    TOUCH("Touch", R.drawable.ic_touch),
}

@Composable
fun TabBar(current: Tab, open: (Tab) -> Unit) {
    NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
        Tab.entries.forEach { tab ->
            NavigationBarItem(
                selected = tab == current,
                onClick = { open(tab) },
                icon = { Icon(painterResource(tab.icon), contentDescription = null) },
                label = { Text(tab.label, maxLines = 1, autoSize = TextAutoSize.StepBased(8.sp, 12.sp)) },
            )
        }
    }
}

/** A titled page. Only pages opened from another one have [back]. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun Page(
    title: String,
    back: (() -> Unit)?,
    actions: @Composable RowScope.() -> Unit = {},
    bottomBar: @Composable () -> Unit = {},
    content: LazyListScope.() -> Unit,
) {
    val ground = MaterialTheme.colorScheme.background
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        title,
                        Modifier.semantics { heading() },
                        style = if (back == null) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.titleLarge,
                    )
                },
                navigationIcon = { if (back != null) BackButton(back) },
                actions = actions,
                colors = TopAppBarDefaults.topAppBarColors(containerColor = ground, scrolledContainerColor = ground),
            )
        },
        bottomBar = bottomBar,
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp), content = content)
    }
}

@Composable
internal fun BackButton(onClick: () -> Unit) {
    IconButton(onClick) { Icon(painterResource(R.drawable.ic_back), contentDescription = "Back") }
}

@Composable
internal fun SectionTitle(text: String, top: Int = 28) {
    Text(
        text,
        Modifier.padding(start = Edge + 8.dp, end = Edge, top = top.dp, bottom = 10.dp).semantics { heading() },
        style = MaterialTheme.typography.titleMedium,
    )
}

/** Plain text on the page itself. */
@Composable
internal fun Note(text: String, modifier: Modifier = Modifier, error: Boolean = false) {
    Text(
        text,
        modifier.padding(horizontal = Edge + 8.dp, vertical = 8.dp),
        style = MaterialTheme.typography.bodyLarge,
        color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
    )
}

/** Rows that belong together, joined into one block. */
@Composable
internal fun Group(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxWidth().padding(horizontal = Edge).clip(MaterialTheme.shapes.large)
            .background(MaterialTheme.colorScheme.surfaceContainer),
        content = content,
    )
}

/** The layout shared by every row. */
@Composable
internal fun RowBody(
    title: String,
    supporting: String?,
    modifier: Modifier = Modifier,
    @DrawableRes icon: Int? = null,
    leading: (@Composable () -> Unit)? = icon?.let { { RowIcon(it) } },
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 16.dp, vertical = 12.dp),
        Arrangement.spacedBy(16.dp),
        Alignment.CenterVertically,
    ) {
        leading?.invoke()
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (supporting != null) Supporting(supporting)
        }
        trailing?.invoke()
    }
}

@Composable
private fun RowIcon(@DrawableRes icon: Int) =
    Icon(painterResource(icon), contentDescription = null, tint = MaterialTheme.colorScheme.primary)

@Composable
internal fun Supporting(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** Opens a page or a sheet. */
@Composable
internal fun LinkRow(
    title: String,
    supporting: String,
    @DrawableRes icon: Int? = null,
    leading: (@Composable () -> Unit)? = icon?.let { { RowIcon(it) } },
    onClick: () -> Unit,
) {
    RowBody(title, supporting, Modifier.clickable(role = Role.Button, onClick = onClick), leading = leading) {
        Icon(painterResource(R.drawable.ic_next), contentDescription = null, tint = MaterialTheme.colorScheme.outline)
    }
}

@Composable
internal fun SwitchRow(title: String, supporting: String?, checked: Boolean, @DrawableRes icon: Int? = null, onChange: (Boolean) -> Unit) {
    RowBody(title, supporting, Modifier.toggleable(checked, role = Role.Switch, onValueChange = onChange), icon) {
        Switch(checked, onCheckedChange = null)
    }
}

/** An automation with settings of its own: the row opens them and the switch turns it on. */
@Composable
internal fun SwitchLinkRow(title: String, supporting: String, checked: Boolean, @DrawableRes icon: Int, open: () -> Unit, onChange: (Boolean) -> Unit) {
    RowBody(title, supporting, Modifier.clickable(role = Role.Button, onClickLabel = "Open settings", onClick = open), icon) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.padding(end = 16.dp).size(1.dp, 32.dp).background(MaterialTheme.colorScheme.outlineVariant))
            Switch(checked, onChange, Modifier.semantics { contentDescription = title })
        }
    }
}

@Composable
internal fun RadioRow(title: String, supporting: String?, selected: Boolean, trailing: (@Composable () -> Unit)? = null, onSelect: () -> Unit) {
    RowBody(
        title, supporting,
        Modifier.selectable(selected, role = Role.RadioButton, onClick = onSelect),
        leading = { RadioButton(selected, onClick = null) },
        trailing = trailing,
    )
}

/**
 * Picks one of a few short choices. The marker slides to [selected], which is -1 when none is known.
 * It moves only when the caller's state does, so a choice the buds turn down never looks chosen.
 */
@Composable
internal fun PillSelector(
    labels: List<String>,
    selected: Int,
    modifier: Modifier = Modifier,
    ground: Color = MaterialTheme.colorScheme.surfaceContainerHighest,
    top: (@Composable (Int) -> Unit)? = null,
    onSelect: (Int) -> Unit,
) {
    val at by animateFloatAsState(selected.coerceAtLeast(0).toFloat(), spring(0.78f, 420f), label = "marker")
    val shown by animateFloatAsState(if (selected < 0) 0f else 1f, label = "marker shown")
    val marker = MaterialTheme.colorScheme.primary
    val shape = RoundedCornerShape(if (top == null) 24.dp else 28.dp)
    Row(
        modifier.fillMaxWidth().clip(shape).background(ground).padding(4.dp)
            .drawBehind {
                val width = size.width / labels.size
                drawRoundRect(marker, Offset(width * at, 0f), Size(width, size.height), CornerRadius(24.dp.toPx()), alpha = shown)
            }
            .selectableGroup(),
    ) {
        labels.forEachIndexed { index, label ->
            val color by animateColorAsState(
                if (index == selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface, label = "label",
            )
            Column(
                Modifier.weight(1f).clip(RoundedCornerShape(24.dp))
                    .selectable(index == selected, role = Role.RadioButton) { onSelect(index) }
                    .heightIn(min = 48.dp).padding(horizontal = 4.dp, vertical = if (top == null) 4.dp else 12.dp),
                Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
                Alignment.CenterHorizontally,
            ) {
                CompositionLocalProvider(LocalContentColor provides color) {
                    top?.invoke(index)
                    Text(
                        label, textAlign = TextAlign.Center, maxLines = 1, style = MaterialTheme.typography.labelLarge,
                        autoSize = TextAutoSize.StepBased(9.sp, 14.sp),
                    )
                }
            }
        }
    }
}

/** A setting's name with the control under it. */
@Composable
internal fun Setting(title: String, supporting: String?, control: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 16.dp), Arrangement.spacedBy(12.dp)) {
        Column {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (supporting != null) Supporting(supporting)
        }
        control()
    }
}

/** Something the user has to sort out before a setting can work. */
@Composable
internal fun Notice(title: String, text: String, action: String, onAction: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxWidth().padding(horizontal = Edge).clip(MaterialTheme.shapes.large)
            .background(MaterialTheme.colorScheme.primaryContainer).padding(20.dp),
        Arrangement.spacedBy(4.dp),
    ) {
        CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onPrimaryContainer) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(text, style = MaterialTheme.typography.bodyMedium)
            Button(onAction, Modifier.padding(top = 8.dp)) { Text(action) }
        }
    }
}

/** Slides up a list to pick one thing from, and closes once it is picked. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun <T> ChoiceSheet(
    title: String,
    choices: List<Pair<T, String>>,
    current: T,
    close: () -> Unit,
    art: (@Composable () -> Unit)? = null,
    onPick: (T) -> Unit,
) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    ModalBottomSheet(close, sheetState = sheet, containerColor = MaterialTheme.colorScheme.surfaceContainer) {
        ChoiceList(title, choices, current, art) { choice ->
            if (choice != current) onPick(choice)
            scope.launch { sheet.hide() }.invokeOnCompletion { if (!sheet.isVisible) close() }
        }
    }
}

@Composable
internal fun <T> ChoiceList(title: String, choices: List<Pair<T, String>>, current: T, art: (@Composable () -> Unit)?, onPick: (T) -> Unit) {
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 16.dp)) {
        if (art != null) Box(Modifier.fillMaxWidth().padding(bottom = 16.dp), Alignment.Center) { art() }
        Text(
            title,
            Modifier.padding(horizontal = 24.dp).padding(bottom = 8.dp).semantics { heading() },
            style = MaterialTheme.typography.headlineSmall,
        )
        Column(Modifier.selectableGroup().padding(horizontal = 8.dp)) {
            choices.forEach { (choice, name) -> RadioRow(name, null, choice == current) { onPick(choice) } }
        }
    }
}

/** A round swatch or badge. */
@Composable
internal fun Dot(color: Color, modifier: Modifier = Modifier) = Box(modifier.size(10.dp).clip(CircleShape).background(color))
