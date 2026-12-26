package com.mybuds.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.roundToInt

/** Which bud, as the buds number them. */
enum class Side(val bud: Int, val label: String) { LEFT(1, "Left"), RIGHT(2, "Right") }

/** The colours the Nord Buds 3 are sold in, as light, middle and shade of the same plastic. */
enum class Finish(
    val label: String,
    internal val light: Color,
    internal val mid: Color,
    internal val shade: Color,
    internal val mark: Color,
) {
    GRAY("Harmonic Gray", Color(0xFF85898D), Color(0xFF4C5054), Color(0xFF25282B), Color(0xFFF1F3F4)),
    WHITE("Melodic White", Color(0xFFFFFFFF), Color(0xFFEDF0F2), Color(0xFFAFBAC1), Color(0xFF33393D)),
    BLUE("Chromatic Blue", Color(0xFFC3D3DF), Color(0xFF8BA1B2), Color(0xFF526777), Color(0xFF1B2932)),
}

/** The side that faces the ear, with the L or R mark, or the side that is touched. */
enum class Face { EAR, TOUCH }

private const val W = 200f
private const val H = 260f

/** Where the touch area sits on [Face.TOUCH], as a fraction of the drawing, for the left bud. */
internal val TouchSpot = Offset(1f - 62f / W, 96f / H)

// The left bud seen from the ear side: tip to the right, stem outside. Everything else mirrors this.
private val Stem = Path().apply {
    moveTo(26f, 76f)
    cubicTo(24f, 52f, 74f, 52f, 78f, 78f)
    lineTo(94f, 222f)
    cubicTo(97f, 256f, 48f, 260f, 44f, 226f)
    close()
}
private val Body = Path().apply {
    moveTo(82f, 22f)
    cubicTo(122f, 18f, 148f, 46f, 147f, 82f)
    cubicTo(146f, 120f, 118f, 146f, 84f, 146f)
    cubicTo(48f, 146f, 22f, 118f, 22f, 82f)
    cubicTo(22f, 48f, 48f, 25f, 82f, 22f)
    close()
}
private val Neck = Path().apply {
    moveTo(128f, 44f)
    lineTo(158f, 40f)
    lineTo(164f, 104f)
    lineTo(134f, 116f)
    close()
}
private val Tip = Path().apply {
    moveTo(143f, 24f)
    cubicTo(168f, 14f, 194f, 34f, 197f, 62f)
    cubicTo(200f, 92f, 186f, 116f, 164f, 122f)
    cubicTo(155f, 124f, 151f, 118f, 153f, 110f)
    cubicTo(158f, 86f, 153f, 60f, 140f, 40f)
    cubicTo(136f, 33f, 137f, 27f, 143f, 24f)
    close()
}

private fun Path.mirrored() = Path().also { copy ->
    copy.addPath(this)
    copy.transform(Matrix().apply { translate(W, 0f); scale(-1f, 1f) })
}

private class Shapes(val flip: Boolean) {
    val stem = if (flip) Stem.mirrored() else Stem
    val body = if (flip) Body.mirrored() else Body
    val neck = if (flip) Neck.mirrored() else Neck
    val tip = if (flip) Tip.mirrored() else Tip
    fun x(value: Float) = if (flip) W - value else value
}

/** One earbud. Decorative: the text beside it carries the meaning. */
@Composable
fun Bud(side: Side, finish: Finish, modifier: Modifier = Modifier, face: Face = Face.EAR) {
    // Turning a bud over mirrors its outline.
    val shapes = remember(side, face) { Shapes((side == Side.RIGHT) == (face == Face.EAR)) }
    val accent = BadgeColors.of(side)
    Canvas(modifier.aspectRatio(W / H)) {
        scale(size.width / W, size.height / H, Offset.Zero) {
            if (face == Face.EAR) earSide(shapes, side, finish, accent) else touchSide(shapes, finish)
        }
    }
}

/** The ear side of a bud as a bitmap, for the home screen widget, which can't draw. */
internal fun budPicture(side: Side, finish: Finish, height: Int): Bitmap {
    val picture = ImageBitmap((height * W / H).roundToInt(), height)
    CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(picture), Size(picture.width.toFloat(), height.toFloat())) {
        scale(size.width / W, size.height / H, Offset.Zero) {
            earSide(Shapes(flip = side == Side.RIGHT), side, finish, BadgeColors.of(side))
        }
    }
    return picture.asAndroidBitmap()
}

// The light always comes from the upper left, so shading is never mirrored.

private fun DrawScope.earSide(s: Shapes, side: Side, finish: Finish, accent: Color) {
    stem(s, finish)
    // The body's shadow on the stem.
    clipPath(s.stem) {
        drawCircle(
            Brush.radialGradient(0.8f to finish.shade.copy(alpha = 0.75f), 1f to Color.Transparent, center = Offset(s.x(84f), 92f), radius = 76f),
            76f, Offset(s.x(84f), 92f),
        )
    }
    tip(s, finish)
    body(s, finish)

    val centre = Offset(s.x(80f), 80f)
    drawCircle(accent, 25f, centre)
    letter(side, centre)

    // The microphone near the foot of the stem.
    rotate(if (s.flip) 6f else -6f, Offset(s.x(70f), 226f)) {
        drawRoundRect(finish.shade, Offset(s.x(70f) - 5f, 217f), Size(10f, 16f), CornerRadius(5f))
        drawRoundRect(finish.light.copy(alpha = 0.7f), Offset(s.x(70f) - 5f, 217f), Size(10f, 16f), CornerRadius(5f), Stroke(1.2f))
    }
}

private fun DrawScope.touchSide(s: Shapes, finish: Finish) {
    tip(s, finish)
    body(s, finish)
    // The stem's shadow on the body.
    clipPath(s.body) {
        rotate(if (s.flip) 6f else -6f, Offset(s.x(60f), 120f)) {
            drawRoundRect(finish.shade.copy(alpha = 0.35f), Offset(s.x(60f) - 30f, 56f), Size(62f, 200f), CornerRadius(30f))
        }
    }
    stem(s, finish)
    rotate(if (s.flip) 6f else -6f, Offset(s.x(62f), 96f)) {
        val recess = Rect(Offset(s.x(62f), 96f), 13f).let { Rect(it.left, it.top - 12f, it.right, it.bottom + 12f) }
        val shape = Path().apply { addRoundRect(RoundRect(recess, CornerRadius(13f))) }
        drawPath(shape, Brush.verticalGradient(listOf(finish.shade, finish.mid), recess.top, recess.bottom))
        drawPath(shape, Brush.verticalGradient(listOf(finish.shade, finish.light), recess.top, recess.bottom), style = Stroke(1.6f))
    }
}

private fun DrawScope.stem(s: Shapes, finish: Finish) {
    val left = minOf(s.x(26f), s.x(94f))
    drawPath(
        s.stem,
        Brush.linearGradient(
            0f to finish.mid, 0.28f to finish.light, 0.55f to finish.mid, 1f to finish.shade,
            start = Offset(left, 150f), end = Offset(left + 66f, 162f),
        ),
    )
    drawPath(s.stem, Brush.verticalGradient(0.7f to Color.Transparent, 1f to finish.shade.copy(alpha = 0.55f), startY = 60f, endY = 254f))
    rim(s.stem, finish)
}

private fun DrawScope.body(s: Shapes, finish: Finish) {
    drawPath(
        s.body,
        Brush.radialGradient(
            0f to finish.light, 0.5f to finish.mid, 1f to finish.shade,
            center = Offset(s.x(84f) - 26f, 48f), radius = 122f,
        ),
    )
    rim(s.body, finish)
}

private fun DrawScope.tip(s: Shapes, finish: Finish) {
    drawPath(s.neck, finish.shade)
    drawPath(
        s.tip,
        Brush.radialGradient(
            0f to finish.light, 0.45f to finish.mid, 1f to finish.shade,
            center = Offset(s.x(168f) - 8f, 44f), radius = 92f,
        ),
    )
    rim(s.tip, finish)
}

/** A thin lit edge, so a dark bud still stands out from a dark page and a light one from a light page. */
private fun DrawScope.rim(path: Path, finish: Finish) = drawPath(
    path,
    Brush.verticalGradient(listOf(finish.light.copy(alpha = 0.9f), finish.shade.copy(alpha = 0.6f)), 20f, 200f),
    style = Stroke(1.4f),
)

/** Drawn rather than typed, so it stays the same size and never turns with the bud. */
private fun DrawScope.letter(side: Side, centre: Offset) {
    val path = Path().apply {
        if (side == Side.LEFT) {
            moveTo(-6f, -11f); lineTo(-6f, 11f); lineTo(8f, 11f)
        } else {
            moveTo(-7f, 11f); lineTo(-7f, -11f); lineTo(1f, -11f)
            cubicTo(10f, -11f, 10f, 2f, 1f, 2f)
            lineTo(-7f, 2f); moveTo(1f, 2f); lineTo(8f, 11f)
        }
        translate(centre)
    }
    drawPath(path, Color.White, style = Stroke(4.6f, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

/** The charging case, closed: a wide pebble with its light. */
@Composable
fun Case(finish: Finish, charging: Boolean, modifier: Modifier = Modifier) {
    Canvas(modifier.aspectRatio(120f / 92f)) {
        scale(size.width / 120f, size.height / 92f, Offset.Zero) {
            val shell = Path().apply {
                moveTo(60f, 3f)
                cubicTo(98f, 3f, 118f, 22f, 118f, 46f)
                cubicTo(118f, 72f, 96f, 89f, 60f, 89f)
                cubicTo(24f, 89f, 2f, 72f, 2f, 46f)
                cubicTo(2f, 22f, 22f, 3f, 60f, 3f)
                close()
            }
            drawPath(
                shell,
                Brush.radialGradient(
                    0f to finish.light, 0.5f to finish.mid, 1f to finish.shade,
                    center = Offset(42f, 18f), radius = 98f,
                ),
            )
            val seam = Path().apply { moveTo(3f, 38f); quadraticTo(60f, 50f, 117f, 38f) }
            drawPath(seam, finish.shade, style = Stroke(1.6f))
            drawPath(Path().apply { addPath(seam, Offset(0f, 1.6f)) }, finish.light.copy(alpha = 0.6f), style = Stroke(1f))
            drawCircle(if (charging) Color(0xFF5BE08A) else finish.shade, 2.6f, Offset(60f, 62f))
            rim(shell, finish)
        }
    }
}
