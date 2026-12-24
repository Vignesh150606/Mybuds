package com.mybuds.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.mybuds.protocol.ANC_MODE
import com.mybuds.protocol.TRANSPARENCY_MODE
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/** Quick to start and slow to settle. */
internal val Settle = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)

/** How much of the sound around you each mode lets in, from 0 to 1. For drawing only. */
internal fun letsThrough(mode: Int?) = when (mode) {
    ANC_MODE -> 0f
    TRANSPARENCY_MODE -> 1f
    else -> 0.35f
}

@Composable
internal fun ground(mode: Int?): Color {
    val grounds = LocalGrounds.current
    val target = when (mode) {
        ANC_MODE -> grounds.anc
        TRANSPARENCY_MODE -> grounds.transparency
        else -> grounds.off
    }
    return animateColorAsState(target, tween(700), label = "ground").value
}

/** One line of sound. It keeps its height at the edges and only gets through the middle as far as the mode lets it. */
private fun DrawScope.soundLine(path: Path, y: Float, height: Float, length: Float, phase: Float, through: Float, color: Color, stroke: Stroke) {
    val step = length / 24
    path.rewind()
    var x = 0f
    while (x <= size.width + step) {
        val away = ((abs(x / size.width - 0.5f) * 2f - 0.35f) / 0.6f).coerceIn(0f, 1f)
        val eased = away * away * (3 - 2 * away)
        val level = height * (through + (1 - through) * eased)
        val at = y + level * sin(x / length * 2f * PI.toFloat() + phase)
        if (x == 0f) path.moveTo(x, at) else path.lineTo(x, at)
        x += step
    }
    drawPath(path, color, style = stroke)
}

/**
 * The sound around the buds. It moves when the page opens and when the mode changes, then comes to rest,
 * so nothing keeps drawing in the background.
 */
@Composable
internal fun SoundField(mode: Int?, modifier: Modifier = Modifier, lines: Int = 5) {
    val through by animateFloatAsState(letsThrough(mode), tween(1_100, easing = Settle), label = "through")
    val phase = remember { Animatable(0f) }
    LaunchedEffect(mode) { phase.animateTo(phase.value + 8f, tween(2_600, easing = Settle)) }
    val color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (mode == null) 0.08f else 0.17f)
    val path = remember { Path() }
    Canvas(modifier) {
        val stroke = Stroke(1.75.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        repeat(lines) { line ->
            val y = size.height * (line + 0.5f) / lines
            soundLine(path, y, size.height / lines * 0.36f, 58.dp.toPx(), phase.value + line * 0.9f, through, color, stroke)
        }
    }
}

/** The same picture made small, to stand for a mode on its button. */
@Composable
internal fun ModeGlyph(mode: Int, modifier: Modifier = Modifier) {
    val color = LocalContentColor.current
    val path = remember { Path() }
    Canvas(modifier) {
        val stroke = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        soundLine(path, center.y, size.height * 0.38f, size.width / 3.5f, 0f, letsThrough(mode), color, stroke)
    }
}

/** Both buds over their case. They sit low and faded until they are connected. */
@Composable
internal fun BudsPair(connected: Boolean, modifier: Modifier = Modifier, charging: Boolean = false, ringing: Boolean = false) {
    Row(modifier, verticalAlignment = Alignment.Bottom) {
        val slot = Modifier.weight(1.25f).padding(horizontal = 6.dp)
        LiftedBud(Side.LEFT, connected, slot, ringing)
        Case(LocalFinish.current, charging, Modifier.weight(0.8f).padding(bottom = 2.dp))
        LiftedBud(Side.RIGHT, connected, slot, ringing)
    }
}

@Composable
internal fun LiftedBud(side: Side, connected: Boolean, modifier: Modifier = Modifier, ringing: Boolean = false) {
    val lift by animateFloatAsState(
        if (connected) 1f else 0f,
        // The second bud follows the first.
        spring(dampingRatio = 0.7f, stiffness = if (side == Side.LEFT) 220f else 150f),
        label = "lift",
    )
    Box(modifier, Alignment.Center) {
        if (ringing) Ringing(LocalSides.current.of(side), Modifier.matchParentSize())
        Bud(
            side, LocalFinish.current,
            Modifier.graphicsLayer {
                translationY = (1 - lift) * 14.dp.toPx()
                alpha = 0.45f + 0.55f * lift.coerceIn(0f, 1f)
            },
        )
    }
}

/** Rings spreading for as long as a sound plays. */
@Composable
private fun Ringing(color: Color, modifier: Modifier) {
    val time by rememberInfiniteTransition(label = "ringing")
        .animateFloat(0f, 1f, infiniteRepeatable(tween(1_600, easing = LinearEasing)), label = "rings")
    Canvas(modifier) {
        repeat(3) { ring ->
            val age = (time + ring / 3f) % 1f
            drawCircle(color.copy(alpha = 0.55f * (1 - age)), 30.dp.toPx() + 70.dp.toPx() * age, Offset(center.x, size.height * 0.32f), style = Stroke(2.dp.toPx()))
        }
    }
}

/** How a gesture is made: how many taps, or a hold. */
internal class GestureShape(val taps: Int, val hold: Boolean = false)

/**
 * One bud, seen from the side that is touched. [shape] is played on it once each time [shape] or [side] changes,
 * and the bud turns over when the side changes.
 */
@Composable
internal fun TouchBud(side: Side, shape: GestureShape, width: Dp, modifier: Modifier = Modifier) {
    val turn by animateFloatAsState(if (side == Side.LEFT) 0f else 1f, tween(520, easing = Settle), label = "turn")
    val shown = if (turn < 0.5f) Side.LEFT else Side.RIGHT
    val squeeze = abs(turn * 2 - 1)
    val beat = remember { Animatable(0f) }
    LaunchedEffect(side, shape) {
        beat.snapTo(0f)
        val length = if (shape.hold) 1_600 else 420 * shape.taps + 500
        beat.animateTo(1f, tween(length, delayMillis = 260, easing = LinearEasing))
    }
    val color = LocalSides.current.of(shown)
    Box(modifier) {
        Bud(
            shown, LocalFinish.current,
            Modifier
                .width(width)
                .graphicsLayer { scaleX = 0.06f + 0.94f * squeeze }
                .drawWithContent {
                    drawContent()
                    val spot = Offset(size.width * (if (shown == Side.LEFT) TouchSpot.x else 1 - TouchSpot.x), size.height * TouchSpot.y)
                    val unit = size.width / 200f
                    drawCircle(color.copy(alpha = 0.22f * squeeze), 27f * unit, spot)
                    drawCircle(color.copy(alpha = squeeze), 27f * unit, spot, style = Stroke(3f * unit))
                    if (beat.value > 0f && beat.value < 1f) touches(shape, beat.value, spot, unit, color)
                },
            Face.TOUCH,
        )
    }
}

private fun DrawScope.touches(shape: GestureShape, time: Float, spot: Offset, unit: Float, color: Color) {
    if (shape.hold) {
        // Fills while held, then lets go.
        val grow = (time / 0.8f).coerceAtMost(1f)
        drawCircle(color.copy(alpha = 0.5f * (1 - ((time - 0.8f) / 0.2f).coerceIn(0f, 1f))), (10f + 40f * grow) * unit, spot)
        return
    }
    val total = 420f * shape.taps + 500f
    repeat(shape.taps) { tap ->
        val age = (time * total - 420f * tap) / 620f
        if (age in 0f..1f) {
            val spread = Settle.transform(age)
            drawCircle(color.copy(alpha = 0.7f * (1 - age)), (20f + 46f * spread) * unit, spot, style = Stroke(6f * unit * (1 - age * 0.7f)))
        }
    }
}
