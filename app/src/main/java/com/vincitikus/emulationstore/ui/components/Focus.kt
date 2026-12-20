package com.vincitikus.emulationstore.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import com.vincitikus.emulationstore.ui.theme.Neon

/**
 * Makes an item clickable and gives it a neon glow and slight zoom while it has focus, so the
 * D-pad or a controller always shows where you are.
 */
fun Modifier.neonClickable(
    shape: Shape = RoundedCornerShape(14.dp),
    zoom: Float = 1.05f,
    onClick: () -> Unit,
): Modifier = composed {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val scale by animateFloatAsState(if (focused) zoom else 1f, label = "focus-zoom")
    this
        .scale(scale)
        .then(
            if (focused) Modifier
                .shadow(18.dp, shape, ambientColor = Neon.Cyan, spotColor = Neon.Magenta)
                .border(2.dp, Neon.Stripe, shape)
            else Modifier,
        )
        .clickable(interactionSource = interaction, indication = androidx.compose.material3.ripple(), onClick = onClick)
}

@Composable
fun rememberFocusInteraction() = remember { MutableInteractionSource() }
