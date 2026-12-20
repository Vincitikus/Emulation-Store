package com.vincitikus.emulationstore.ui.onboarding

import androidx.compose.foundation.Canvas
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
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

// Everything below is measured in dp from the top-left corner of the controller's body.
private const val BodyW = 240f
private const val BodyH = 108f
private const val GripBottom = 146f
private const val BodyTop = 54f
private const val DiagramH = 222f
private const val LabelH = 26f

/** Where the pointer lines end, just outside the body on each side. */
private const val LeftEnd = -8f
private const val RightEnd = BodyW + 8f

private val DPad = Offset(50f, 46f)
private val LeftStick = Offset(84f, 84f)
private val RightStick = Offset(156f, 84f)
private val FaceTop = Offset(190f, 27f)
private val FaceRight = Offset(209f, 46f)
private val FaceBottom = Offset(190f, 65f)
private val FaceLeft = Offset(171f, 46f)
private val SelectAt = Offset(107f, 36f)
private val StartAt = Offset(133f, 36f)
private val L1At = Offset(48f, -14f)
private val L2At = Offset(48f, -40f)
private val R1At = Offset(192f, -14f)
private val R2At = Offset(192f, -40f)

/** Height of the row the Start and Select lines run along, under the grips. */
private const val UnderY = 155f
private const val MoveY = 56f

/** A button on the diagram: its picture, where it sits, and the path of its pointer line. */
private class Spot(val button: PadButton, val at: Offset, val size: Float, val line: List<Offset>, val right: Boolean) {
    val labelY get() = line.last().y
}

/** The point on a circle of [radius] around [center] that faces [toward]. */
private fun edge(center: Offset, toward: Offset, radius: Float): Offset {
    val dx = toward.x - center.x
    val dy = toward.y - center.y
    val length = hypot(dx, dy).coerceAtLeast(0.001f)
    return Offset(center.x + dx / length * radius, center.y + dy / length * radius)
}

private fun spots(style: ControllerStyle): List<Spot> {
    val nintendo = style == ControllerStyle.Nintendo
    val top = if (nintendo) PadButton.X else PadButton.Y
    val right = if (nintendo) PadButton.A else PadButton.B
    val bottom = if (nintendo) PadButton.B else PadButton.A
    val left = if (nintendo) PadButton.Y else PadButton.X
    val face = 28f
    val faceRadius = 11.5f
    fun straight(at: Offset, radius: Float, end: Offset) = listOf(edge(at, end, radius), end)
    val leftBend = Offset(179f, 90f)
    return listOf(
        Spot(PadButton.L2, L2At, 30f, straight(L2At, 12f, Offset(LeftEnd, L2At.y)), right = false),
        Spot(PadButton.L1, L1At, 30f, straight(L1At, 12f, Offset(LeftEnd, L1At.y)), right = false),
        Spot(PadButton.Select, SelectAt, 24f, listOf(Offset(SelectAt.x, SelectAt.y + 10f), Offset(SelectAt.x, UnderY), Offset(LeftEnd, UnderY)), right = false),
        Spot(PadButton.R2, R2At, 30f, straight(R2At, 12f, Offset(RightEnd, R2At.y)), right = true),
        Spot(PadButton.R1, R1At, 30f, straight(R1At, 12f, Offset(RightEnd, R1At.y)), right = true),
        Spot(top, FaceTop, face, straight(FaceTop, faceRadius, Offset(RightEnd, 18f)), right = true),
        Spot(right, FaceRight, face, straight(FaceRight, faceRadius, Offset(RightEnd, 46f)), right = true),
        Spot(bottom, FaceBottom, face, straight(FaceBottom, faceRadius, Offset(RightEnd, 74f)), right = true),
        Spot(left, FaceLeft, face, listOf(edge(FaceLeft, leftBend, faceRadius), leftBend, Offset(RightEnd, 102f)), right = true),
        Spot(PadButton.Start, StartAt, 24f, listOf(Offset(StartAt.x, StartAt.y + 10f), Offset(StartAt.x, UnderY), Offset(RightEnd, UnderY)), right = true),
    )
}

/**
 * A gamepad with a line from every button to what it does on the chosen screen. The buttons are
 * drawn as they are printed on a controller of [style], in the places that layout puts them.
 */
@Composable
fun ControllerDiagram(style: ControllerStyle, mode: PadDiagramMode, modifier: Modifier = Modifier) {
    val all = spots(style)
    BoxWithConstraints(modifier.fillMaxWidth().height(DiagramH.dp)) {
        val left = (maxWidth - BodyW.dp) / 2
        val labelWidth = (left - 16.dp).coerceAtLeast(40.dp)
        val moveEnd = Offset(LeftEnd, MoveY)

        Canvas(Modifier.fillMaxWidth().height(DiagramH.dp)) {
            val unit = 1.dp.toPx()
            fun at(point: Offset) = Offset(left.toPx() + point.x * unit, (BodyTop + point.y) * unit)
            drawBody(::at, unit)

            val lineColor = Neon.Cyan.copy(alpha = 0.6f)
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
            pointer(listOf(Offset(DPad.x - 17f, DPad.y), moveEnd))
            pointer(listOf(edge(LeftStick, moveEnd, 15f), moveEnd))
        }

        all.forEach { spot ->
            val used = padFunction(spot.button, mode) != null
            FaceButton(
                spot.button, style,
                Modifier.offset(left + (spot.at.x - spot.size / 2).dp, (BodyTop + spot.at.y - spot.size / 2).dp).alpha(if (used) 1f else 0.3f),
                size = spot.size.dp,
            )
        }

        all.forEach { spot ->
            val function = padFunction(spot.button, mode) ?: return@forEach
            val x = if (spot.right) left + RightEnd.dp + 6.dp else 0.dp
            PadLabel(str(function), spot.button, style, spot.right, labelWidth, Modifier.offset(x, (BodyTop + spot.labelY - LabelH / 2).dp))
        }
        PadLabel(str(R.string.pad_fn_move), null, style, right = false, labelWidth, Modifier.offset(0.dp, (BodyTop + MoveY - LabelH / 2).dp))
    }
}

/** One function beside the controller, with the button's picture on the side nearest its line. */
@Composable
private fun PadLabel(text: String, button: PadButton?, style: ControllerStyle, right: Boolean, width: Dp, modifier: Modifier) {
    Row(
        modifier.width(width).height(LabelH.dp),
        horizontalArrangement = if (right) Arrangement.Start else Arrangement.End,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (right && button != null) FaceButton(button, style, size = 20.dp)
        Text(
            text, color = Neon.Text, fontSize = 12.sp, lineHeight = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
            textAlign = if (right) TextAlign.Start else TextAlign.End,
            modifier = Modifier.weight(1f, fill = false).padding(horizontal = 4.dp),
        )
        if (!right && button != null) FaceButton(button, style, size = 20.dp)
    }
}

/** The controller itself: body with two grips, D-pad and both sticks. Buttons are pictures on top. */
private fun DrawScope.drawBody(at: (Offset) -> Offset, unit: Float) {
    fun rounded(left: Float, top: Float, right: Float, bottom: Float, radius: Float) = Path().apply {
        val a = at(Offset(left, top))
        val b = at(Offset(right, bottom))
        addRoundRect(RoundRect(Rect(a, b), CornerRadius(radius * unit)))
    }
    val middle = rounded(0f, 0f, BodyW, BodyH, 46f)
    val grips = Path.combine(PathOperation.Union, rounded(0f, 18f, 70f, GripBottom, 33f), rounded(BodyW - 70f, 18f, BodyW, GripBottom, 33f))
    val body = Path.combine(PathOperation.Union, middle, grips)
    val stripe = Brush.horizontalGradient(listOf(Neon.Cyan, Neon.Magenta), at(Offset.Zero).x, at(Offset(BodyW, 0f)).x)
    drawPath(body, stripe, alpha = 0.16f, style = Stroke(7f * unit, join = StrokeJoin.Round))
    drawPath(body, Neon.Panel)
    drawPath(body, stripe, style = Stroke(2f * unit, join = StrokeJoin.Round))

    // D-pad: a plus with rounded ends.
    val arm = 15f
    val half = 5.5f
    val plus = Path.combine(
        PathOperation.Union,
        rounded(DPad.x - arm, DPad.y - half, DPad.x + arm, DPad.y + half, 2.5f),
        rounded(DPad.x - half, DPad.y - arm, DPad.x + half, DPad.y + arm, 2.5f),
    )
    drawPath(plus, Neon.PanelHigh)
    drawPath(plus, Neon.Text, style = Stroke(1.6f * unit, join = StrokeJoin.Round))

    fun stick(center: Offset, alpha: Float) {
        drawCircle(Neon.PanelHigh, 14f * unit, at(center), alpha = alpha)
        drawCircle(Neon.Text, 14f * unit, at(center), alpha = alpha, style = Stroke(1.6f * unit))
        drawCircle(Neon.Text, 8f * unit, at(center), alpha = alpha * 0.6f, style = Stroke(1.2f * unit))
    }
    stick(LeftStick, 1f)
    stick(RightStick, 0.3f)
}
