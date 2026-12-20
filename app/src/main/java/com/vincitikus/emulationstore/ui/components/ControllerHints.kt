package com.vincitikus.emulationstore.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.vincitikus.emulationstore.R
import androidx.compose.ui.unit.sp
import com.vincitikus.emulationstore.data.settings.ControllerStyle
import com.vincitikus.emulationstore.ui.theme.Neon

/** Gamepad buttons by their printed letter. A confirms and B goes back everywhere. */
enum class PadButton { A, B, X, Y, L1, R1, L2, R2, Start, Select }

/** One button prompt, like "(Y) Search". */
data class Hint(val button: PadButton, val label: String)

/** True when a gamepad is connected; hints are hidden on touch-only devices. */
val LocalControllerConnected = compositionLocalOf { false }

val LocalControllerStyle = compositionLocalOf { ControllerStyle.Xbox }

/** What is printed on the physical button, for each family of controller. */
fun PadButton.glyph(style: ControllerStyle): String {
    val ps = style == ControllerStyle.PlayStation
    val xbox = style == ControllerStyle.Xbox
    return when (this) {
        PadButton.A -> if (ps) "✕" else "A"
        PadButton.B -> if (ps) "○" else "B"
        PadButton.X -> if (ps) "□" else "X"
        PadButton.Y -> if (ps) "△" else "Y"
        PadButton.L1 -> if (xbox) "LB" else if (ps) "L1" else "L"
        PadButton.R1 -> if (xbox) "RB" else if (ps) "R1" else "R"
        PadButton.L2 -> if (xbox) "LT" else if (ps) "L2" else "ZL"
        PadButton.R2 -> if (xbox) "RT" else if (ps) "R2" else "ZR"
        PadButton.Start -> if (xbox) "≡" else if (ps) "OPTIONS" else "+"
        PadButton.Select -> if (xbox) "⧉" else if (ps) "SHARE" else "−"
    }
}

/** Button presses that screens react to, sent by the activity. */
val LocalPad = staticCompositionLocalOf<Flow<PadButton>> { emptyFlow() }

/** Runs [onButton] for every pad button pressed while this is on screen. */
@Composable
fun PadHandler(enabled: Boolean = true, onButton: (PadButton) -> Unit) {
    val pad = LocalPad.current
    val current by rememberUpdatedState(onButton)
    LaunchedEffect(pad, enabled) { if (enabled) pad.collect { current(it) } }
}

/** The strip of button prompts shown at the bottom of each screen, console style. */
@Composable
fun ControllerHints(hints: List<Hint>, modifier: Modifier = Modifier) {
    if (!LocalControllerConnected.current) return
    val style = LocalControllerStyle.current
    Row(
        modifier
            .background(Neon.Night.copy(alpha = 0.88f), RoundedCornerShape(50))
            .border(1.dp, Neon.Violet.copy(alpha = 0.4f), RoundedCornerShape(50))
            .padding(horizontal = 18.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        hints.forEach { hint ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.height(22.dp).defaultMinSize(minWidth = 22.dp).background(Neon.Text, RoundedCornerShape(50)).padding(horizontal = 6.dp),
                    contentAlignment = Alignment.Center,
                ) { Text(hint.button.glyph(style), color = Neon.Night, fontWeight = FontWeight.Black, fontSize = 11.sp, maxLines = 1) }
                Text(hint.label, color = Neon.TextDim, fontSize = 13.sp, maxLines = 1, modifier = Modifier.padding(start = 6.dp))
            }
        }
    }
}


/** A face button drawn the way it looks on the controller: coloured on Xbox, symbols on PlayStation. */
@Composable
fun FaceButton(button: PadButton, style: ControllerStyle, modifier: Modifier = Modifier, size: Dp = 22.dp) {
    val (fill, ink) = when (style) {
        ControllerStyle.Xbox -> when (button) {
            PadButton.A -> Color(0xFF3FAE3F) to Color.White
            PadButton.B -> Color(0xFFD9382E) to Color.White
            PadButton.X -> Color(0xFF2F7FE0) to Color.White
            else -> Color(0xFFE8B923) to Color(0xFF1A1A1A)
        }
        ControllerStyle.PlayStation -> Color(0xFF2B2E3B) to when (button) {
            PadButton.A -> Color(0xFF7CB2E8)
            PadButton.B -> Color(0xFFFF6666)
            PadButton.X -> Color(0xFFF7A8D0)
            else -> Color(0xFF40E2A0)
        }
        ControllerStyle.Nintendo -> Color(0xFFE6E6EA) to Color(0xFF1A1A1A)
    }
    Box(
        modifier.size(size).background(fill, CircleShape).border(1.dp, ink.copy(alpha = if (style == ControllerStyle.PlayStation) 0.9f else 0.35f), CircleShape),
        contentAlignment = Alignment.Center,
    ) { Text(button.glyph(style), color = ink, fontWeight = FontWeight.Black, fontSize = (size.value * 0.52f).sp, lineHeight = (size.value * 0.6f).sp, maxLines = 1) }
}

/** "(A) confirms  (B) goes back", with the buttons of the chosen layout. */
@Composable
fun ConfirmBackLegend(style: ControllerStyle, modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        FaceButton(PadButton.A, style, size = 11.dp)
        Text(stringResource(R.string.controller_confirms), color = Neon.TextDim, fontSize = 13.sp, maxLines = 1)
        FaceButton(PadButton.B, style, Modifier.padding(start = 10.dp), size = 11.dp)
        Text(stringResource(R.string.controller_goes_back), color = Neon.TextDim, fontSize = 13.sp, maxLines = 1)
    }
}
