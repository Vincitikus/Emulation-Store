package com.vincitikus.emulationstore.ui.onboarding

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vincitikus.emulationstore.R
import com.vincitikus.emulationstore.data.settings.ControllerStyle
import com.vincitikus.emulationstore.ui.components.FaceButton
import com.vincitikus.emulationstore.ui.components.PadButton
import com.vincitikus.emulationstore.ui.str
import com.vincitikus.emulationstore.ui.theme.Neon
import kotlin.math.hypot

/** Which screen's button functions the diagram explains. */
enum class PadDiagramMode { MainMenu, ConsolesMenu }

/** What [button] does in [mode], or null when it does nothing there. */
private fun padFunction(button: PadButton, mode: PadDiagramMode): Int? = when (mode) {
    PadDiagramMode.MainMenu -> when (button) {
        PadButton.A -> R.string.pad_fn_open
        PadButton.B -> R.string.pad_fn_back_exit
        PadButton.Y -> R.string.pad_fn_search
        PadButton.X -> R.string.pad_fn_shelves
        PadButton.Select -> R.string.pad_fn_downloads
        PadButton.Start -> R.string.pad_fn_quick_menu
        else -> null
    }
    PadDiagramMode.ConsolesMenu -> when (button) {
        PadButton.A -> R.string.pad_fn_open_game
        PadButton.B -> R.string.pad_fn_back
        PadButton.Y -> R.string.pad_fn_filter
        PadButton.X -> R.string.pad_fn_shelves
        PadButton.Select -> R.string.pad_fn_favorite
        PadButton.Start -> R.string.pad_fn_quick_menu
        PadButton.L1, PadButton.R1 -> R.string.pad_fn_switch_tabs
        PadButton.L2 -> R.string.pad_fn_zoom_out
        PadButton.R2 -> R.string.pad_fn_zoom_in
    }
}

// The controller pictures are 48 x 34 units; everything below is in dp from the picture's top-left corner.
private const val Unit = 5f
private const val BodyW = 48 * Unit
/** The controller picture's width at scale 1, and the least room its labels need on each side, in dp. */
internal const val DiagramBodyW = BodyW
internal const val DiagramLabelRoom = 104f
private const val BodyH = 34 * Unit
/** Room above the picture for the shoulder buttons and the Start and Select labels. */
private const val BodyTop = 92f
/** The height of the whole drawing at scale 1, in dp. */
internal const val DiagramH = BodyTop + BodyH + 4f
private const val LabelH = 26f

/** Where the pointer lines end, just outside the picture on each side. */
private const val LeftEnd = -8f
private const val RightEnd = BodyW + 8f

/** Height of the Start and Select labels, above the shoulder buttons. */
private const val OverY = -76f
private const val MoveY = 70f

/** A point of the controller picture, given in the picture's own units. */
private fun p(x: Float, y: Float) = Offset((x - 8f) * Unit, (y - 15f) * Unit)

/** Where things are on one controller's picture. */
private class PadShape(
    val picture: Int,
    val dPad: Offset, val leftStick: Offset, val rightStick: Offset,
    val top: Offset, val right: Offset, val bottom: Offset, val left: Offset,
    val select: Offset, val start: Offset,
    /** Size of a face button's picture. */
    val face: Float,
)

private fun padShape(style: ControllerStyle): PadShape = when (style) {
    ControllerStyle.Nintendo -> PadShape(
        R.drawable.pad_body_nintendo, dPad = p(25f, 32f), leftStick = p(19f, 24f), rightStick = p(38f, 32f),
        top = p(45f, 22f), right = p(49f, 25f), bottom = p(45f, 28f), left = p(41f, 25f),
        select = p(27f, 20.5f), start = p(36f, 20.5f), face = 24f,
    )
    ControllerStyle.Xbox -> PadShape(
        R.drawable.pad_body_xbox, dPad = p(25.5f, 32.5f), leftStick = p(20.5f, 23.5f), rightStick = p(36f, 32f),
        top = p(43f, 21f), right = p(47f, 25f), bottom = p(43f, 29f), left = p(39f, 25f),
        select = p(28.5f, 25f), start = p(33.5f, 25f), face = 24f,
    )
    ControllerStyle.PlayStation -> PadShape(
        R.drawable.pad_body_playstation, dPad = p(18f, 26f), leftStick = p(25f, 32f), rightStick = p(39f, 32f),
        top = p(46.5f, 23.5f), right = p(49.5f, 26.5f), bottom = p(46.5f, 29.5f), left = p(43.5f, 26.5f),
        select = p(22f, 19.5f), start = p(42f, 19.5f), face = 21f,
    )
}

private val L1At = Offset(44f, -16f)
private val L2At = Offset(44f, -42f)
private val R1At = Offset(BodyW - 44f, -16f)
private val R2At = Offset(BodyW - 44f, -42f)

/** A button on the diagram: its picture, where it sits, the path of its pointer line and where its label goes. */
private class Spot(val button: PadButton, val at: Offset, val size: Float, val line: List<Offset>, val side: Side) {
    val labelY get() = line.last().y
}

/** Labels stand left or right of the controller, or above it beside their line. */
private enum class Side { Left, Right, OverLeft, OverRight }

/** The point on a circle of [radius] around [center] that faces [toward]. */
private fun edge(center: Offset, toward: Offset, radius: Float): Offset {
    val dx = toward.x - center.x
    val dy = toward.y - center.y
    val length = hypot(dx, dy).coerceAtLeast(0.001f)
    return Offset(center.x + dx / length * radius, center.y + dy / length * radius)
}

private fun spots(style: ControllerStyle, shape: PadShape): List<Spot> {
    val nintendo = style == ControllerStyle.Nintendo
    val top = if (nintendo) PadButton.X else PadButton.Y
    val right = if (nintendo) PadButton.A else PadButton.B
    val bottom = if (nintendo) PadButton.B else PadButton.A
    val left = if (nintendo) PadButton.Y else PadButton.X
    val faceRadius = shape.face * 0.4f
    fun straight(at: Offset, radius: Float, end: Offset) = listOf(edge(at, end, radius), end)
    fun up(at: Offset) = listOf(Offset(at.x, at.y - 9f), Offset(at.x, OverY))
    val leftBend = Offset(shape.bottom.x - 8f, shape.bottom.y + 24f)
    return listOf(
        Spot(PadButton.L2, L2At, 30f, straight(L2At, 12f, Offset(LeftEnd, L2At.y)), Side.Left),
        Spot(PadButton.L1, L1At, 30f, straight(L1At, 12f, Offset(LeftEnd, L1At.y)), Side.Left),
        Spot(PadButton.Select, shape.select, 20f, up(shape.select), Side.OverLeft),
        Spot(PadButton.R2, R2At, 30f, straight(R2At, 12f, Offset(RightEnd, R2At.y)), Side.Right),
        Spot(PadButton.R1, R1At, 30f, straight(R1At, 12f, Offset(RightEnd, R1At.y)), Side.Right),
        Spot(top, shape.top, shape.face, straight(shape.top, faceRadius, Offset(RightEnd, 18f)), Side.Right),
        Spot(right, shape.right, shape.face, straight(shape.right, faceRadius, Offset(RightEnd, 48f)), Side.Right),
        Spot(bottom, shape.bottom, shape.face, straight(shape.bottom, faceRadius, Offset(RightEnd, 78f)), Side.Right),
        Spot(left, shape.left, shape.face, listOf(edge(shape.left, leftBend, faceRadius), leftBend, Offset(RightEnd, 108f)), Side.Right),
        Spot(PadButton.Start, shape.start, 20f, up(shape.start), Side.OverRight),
    )
}

/**
 * A gamepad with a line from every button to what it does on the chosen screen. The buttons are
 * drawn as they are printed on a controller of [style], in the places that layout puts them.
 */
@Composable
fun ControllerDiagram(style: ControllerStyle, mode: PadDiagramMode, modifier: Modifier = Modifier, scale: Float = 1f) {
    // Every measure of the drawing grows with [scale]; the texts keep their size.
    fun d(value: Float) = (value * scale).dp
    val shape = padShape(style)
    val all = spots(style, shape)
    BoxWithConstraints(modifier.fillMaxWidth().height(d(DiagramH))) {
        val left = (maxWidth - d(BodyW)) / 2
        val labelWidth = (left - 16.dp).coerceAtLeast(40.dp)
        val moveEnd = Offset(LeftEnd, MoveY)

        // The controller's shape, filled with the app's two colours; its buttons are holes the pictures sit in.
        Image(
            painterResource(shape.picture), null,
            Modifier.offset(left, d(BodyTop)).size(d(BodyW), d(BodyH))
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                .drawWithContent {
                    drawContent()
                    drawRect(Brush.horizontalGradient(listOf(Neon.Cyan, Neon.Violet, Neon.Magenta)), blendMode = BlendMode.SrcIn)
                    drawRect(Neon.Night.copy(alpha = 0.45f), blendMode = BlendMode.SrcAtop)
                },
        )

        Canvas(Modifier.fillMaxWidth().height(d(DiagramH))) {
            val unit = scale.dp.toPx()
            fun at(point: Offset) = Offset(left.toPx() + point.x * unit, (BodyTop + point.y) * unit)
            val lineColor = Neon.Cyan.copy(alpha = 0.85f)
            fun pointer(points: List<Offset>) {
                val path = Path()
                points.forEachIndexed { index, point ->
                    val spot = at(point)
                    if (index == 0) path.moveTo(spot.x, spot.y) else path.lineTo(spot.x, spot.y)
                }
                drawPath(path, lineColor, style = Stroke(unit, cap = StrokeCap.Round, join = StrokeJoin.Round))
                drawCircle(Neon.Cyan, 2f * unit, at(points.last()))
            }
            all.filter { padFunction(it.button, mode) != null }.forEach { pointer(it.line) }
            pointer(listOf(edge(shape.dPad, moveEnd, 4f), moveEnd))
            pointer(listOf(edge(shape.leftStick, moveEnd, 4f), moveEnd))
            drawCircle(Neon.Cyan, 3f * unit, at(shape.dPad))
            drawCircle(Neon.Cyan, 3f * unit, at(shape.leftStick))
        }

        all.forEach { spot ->
            val used = padFunction(spot.button, mode) != null
            // Shoulder buttons float above the picture, so they are only shown where they do something.
            if (!used && spot.at.y < 0f) return@forEach
            FaceButton(
                spot.button, style,
                Modifier.offset(left + d(spot.at.x - spot.size / 2), d(BodyTop + spot.at.y - spot.size / 2)).alpha(if (used) 1f else 0.3f),
                size = d(spot.size),
            )
        }

        all.forEach { spot ->
            val function = padFunction(spot.button, mode) ?: return@forEach
            val end = spot.line.last()
            val y = d(BodyTop + spot.labelY) - (LabelH / 2).dp
            when (spot.side) {
                Side.Right -> PadLabel(str(function), right = true, labelWidth, Modifier.offset(left + d(RightEnd) + 6.dp, y))
                Side.Left -> PadLabel(str(function), right = false, labelWidth, Modifier.offset(0.dp, y))
                // Above the controller the label ends, or starts, at its line.
                Side.OverLeft -> PadLabel(str(function), right = false, OverLabelW.dp, Modifier.offset(left + d(end.x) - (6f + OverLabelW).dp, y))
                Side.OverRight -> PadLabel(str(function), right = true, OverLabelW.dp, Modifier.offset(left + d(end.x) + 6.dp, y))
            }
        }
        PadLabel(str(R.string.pad_fn_move), right = false, labelWidth, Modifier.offset(0.dp, d(BodyTop + MoveY) - (LabelH / 2).dp))
    }
}

private const val OverLabelW = 150f

/** One function beside the controller, as text at the end of its line. */
@Composable
private fun PadLabel(text: String, right: Boolean, width: Dp, modifier: Modifier) {
    Row(
        modifier.width(width).height(LabelH.dp),
        horizontalArrangement = if (right) Arrangement.Start else Arrangement.End,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text, color = Neon.Text, fontSize = 12.sp, lineHeight = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
            textAlign = if (right) TextAlign.Start else TextAlign.End,
            modifier = Modifier.weight(1f, fill = false).padding(horizontal = 4.dp),
        )
    }
}

