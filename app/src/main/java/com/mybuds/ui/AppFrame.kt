package com.mybuds.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier

/**
 * Shows one page over the tabs and moves between them: tabs fade through, and pages opened from a tab slide in over it.
 * Each tab keeps its place in the page. The others start again, and are gone as soon as they have left the screen.
 */
@Composable
fun <P : Any> AppFrame(
    page: P,
    tabOf: (P) -> Tab?,
    showTabs: Boolean,
    openTab: (Tab) -> Unit,
    /** How many pages are under this one, so that Back always slides the other way. */
    depthOf: (P) -> Int = { if (tabOf(it) == null) 1 else 0 },
    content: @Composable (P) -> Unit,
) {
    val places = rememberSaveableStateHolder()
    val tab = tabOf(page)
    val bar = showTabs && tab != null
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        AnimatedContent(
            page,
            Modifier.weight(1f).then(if (bar) Modifier.consumeWindowInsets(WindowInsets.navigationBars) else Modifier),
            transitionSpec = {
                val deeper = depthOf(targetState) - depthOf(initialState)
                when {
                    deeper == 0 -> fadeThrough()
                    deeper > 0 -> slide(1)
                    else -> slide(-1)
                }
            },
            label = "page",
        ) { shown ->
            val its = tabOf(shown)
            if (its == null) content(shown) else places.SaveableStateProvider(its.name) { content(shown) }
        }
        AnimatedVisibility(bar, enter = expandVertically(tween(260, easing = Settle)), exit = shrinkVertically(tween(200))) {
            TabBar(tab ?: Tab.BUDS, openTab)
        }
    }
}

private fun fadeThrough(): ContentTransform =
    fadeIn(tween(240, delayMillis = 70)) + scaleIn(tween(320, delayMillis = 70, easing = Settle), initialScale = 0.97f) togetherWith
        fadeOut(tween(70))

private fun slide(direction: Int): ContentTransform =
    slideInHorizontally(tween(380, easing = Settle)) { it / 8 * direction } + fadeIn(tween(220, delayMillis = 50)) togetherWith
        slideOutHorizontally(tween(380, easing = Settle)) { -it / 8 * direction } + fadeOut(tween(90))
