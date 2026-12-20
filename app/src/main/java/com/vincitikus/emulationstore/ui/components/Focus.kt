package com.vincitikus.emulationstore.ui.components

import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.onSizeChanged
import kotlinx.coroutines.launch
import androidx.compose.runtime.setValue
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import android.graphics.BlurMaskFilter
import androidx.compose.ui.draw.drawBehind
import android.graphics.LinearGradient
import android.graphics.Shader
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.vincitikus.emulationstore.ui.theme.Neon

/**
 * Makes an item clickable and shows where the D-pad or controller is: a slight zoom, a bright
 * border and, with [glow], a neon glow while it has focus.
 *
 * [color] gives the item a border in its own colour that is always there and grows with focus.
 *
 * The modifiers are the same with and without focus and only their values change. Adding or
 * removing one when focus arrives would rebuild the click handling in the middle of a tap, and
 * the tap that gave the item focus would be lost.
 */
fun Modifier.neonClickable(
    shape: Shape = RoundedCornerShape(14.dp),
    zoom: Float = 1.05f,
    glow: Boolean = true,
    color: Color? = null,
    onClick: () -> Unit,
): Modifier = composed {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val scale by animateFloatAsState(if (focused) zoom else 1f, label = "focus-zoom")
    val border: Brush = when {
        color != null -> colorBorder(color, focused)
        focused -> Neon.Stripe
        else -> SolidColor(Color.Transparent)
    }
    this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .evenGlow(if (color != null) listOf(color) else NeonGlow, shape, if (focused && glow) 14.dp else 0.dp)
        .border(if (focused) FocusBorder else RestBorder, border, shape)
        // Without this the focus and press highlight would fill the item's square bounds, also on round items.
        .clip(shape)
        .clickable(interactionSource = interaction, indication = androidx.compose.material3.ripple(), onClick = onClick)
}

private val RestBorder = 1.5.dp
private val FocusBorder = 2.5.dp

/**
 * A soft light of the same strength on every side of an item, in the item's own [shape]. A
 * shadow would do for a glow, but shadows fall downwards and look off-centre.
 */
fun Modifier.evenGlow(colors: List<Color>, shape: Shape, radius: Dp, alpha: Float = 0.75f): Modifier = drawBehind {
    val blur = radius.toPx()
    if (blur <= 0f || colors.isEmpty()) return@drawBehind
    val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    paint.color = colors.first().copy(alpha = alpha).toArgb()
    if (colors.size > 1) {
        paint.shader = LinearGradient(0f, 0f, size.width, 0f, colors.map { it.copy(alpha = alpha).toArgb() }.toIntArray(), null, Shader.TileMode.CLAMP)
    }
    paint.maskFilter = BlurMaskFilter(blur, BlurMaskFilter.Blur.NORMAL)
    val path = Path().apply { addOutline(shape.createOutline(size, layoutDirection, this@drawBehind)) }
    drawIntoCanvas { it.nativeCanvas.drawPath(path.asAndroidPath(), paint) }
}

/** The app's two colours, for glows. */
val NeonGlow = listOf(Neon.Cyan, Neon.Magenta)

/** A border that fades from an item's colour to a faint trace of it, stronger when [lit]. */
fun colorBorder(color: Color, lit: Boolean): Brush =
    Brush.linearGradient(listOf(color.copy(alpha = if (lit) 1f else 0.75f), color.copy(alpha = if (lit) 0.55f else 0.15f)))

/**
 * The height of the system's bar at the bottom of the screen, which the app draws behind. With
 * the keyboard open it is nothing: the app then ends at the keyboard, which covers that bar.
 */
@Composable
fun systemBarHeight(): Dp {
    val keyboard = WindowInsets.ime.asPaddingValues().calculateBottomPadding()
    return if (keyboard > 0.dp) 0.dp else WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
}

@Composable
fun rememberFocusInteraction() = remember { MutableInteractionSource() }

/**
 * Scrolling brings a focused item just inside the edge of a list, which cuts off its outline and
 * glow there. This asks for [room] more above and below, so the whole lit item is in view.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
fun Modifier.roomForGlow(room: androidx.compose.ui.unit.Dp = 22.dp): Modifier = composed {
    val requester = remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var size by remember { androidx.compose.runtime.mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
    val extra = with(androidx.compose.ui.platform.LocalDensity.current) { room.toPx() }
    this
        .onSizeChanged { size = it }
        .bringIntoViewRequester(requester)
        .onFocusChanged {
            if (it.hasFocus) scope.launch {
                requester.bringIntoView(androidx.compose.ui.geometry.Rect(0f, -extra, size.width.toFloat(), size.height + extra))
            }
        }
}
