package com.vincitikus.emulationstore.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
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
            shadowElevation = if (focused && glow) 18.dp.toPx() else 0f
            this.shape = shape
            ambientShadowColor = color ?: Neon.Cyan
            spotShadowColor = color ?: Neon.Magenta
        }
        .border(if (focused) FocusBorder else RestBorder, border, shape)
        // Without this the focus and press highlight would fill the item's square bounds, also on round items.
        .clip(shape)
        .clickable(interactionSource = interaction, indication = androidx.compose.material3.ripple(), onClick = onClick)
}

private val RestBorder = 1.5.dp
private val FocusBorder = 2.5.dp

/** A border that fades from an item's colour to a faint trace of it, stronger when [lit]. */
fun colorBorder(color: Color, lit: Boolean): Brush =
    Brush.linearGradient(listOf(color.copy(alpha = if (lit) 1f else 0.75f), color.copy(alpha = if (lit) 0.55f else 0.15f)))

/** The height of the system's bar at the bottom of the screen, which the app draws behind. */
@Composable
fun systemBarHeight(): Dp = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

@Composable
fun rememberFocusInteraction() = remember { MutableInteractionSource() }
