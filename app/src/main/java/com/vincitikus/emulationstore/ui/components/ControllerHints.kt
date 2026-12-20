package com.vincitikus.emulationstore.ui.components

import androidx.compose.foundation.Image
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
import androidx.compose.ui.res.painterResource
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


/** The picture of the confirm (A) or back (B) button for a layout. */
private fun facePicture(button: PadButton, style: ControllerStyle): Int? = when (style) {
    ControllerStyle.Nintendo -> when (button) { PadButton.A -> R.drawable.pad_nintendo_a; PadButton.B -> R.drawable.pad_nintendo_b; else -> null }
    ControllerStyle.Xbox -> when (button) { PadButton.A -> R.drawable.pad_xbox_a; PadButton.B -> R.drawable.pad_xbox_b; else -> null }
    ControllerStyle.PlayStation -> when (button) { PadButton.A -> R.drawable.pad_playstation_a; PadButton.B -> R.drawable.pad_playstation_b; else -> null }
}

/** A face button as it looks on the controller of the chosen layout. */
@Composable
fun FaceButton(button: PadButton, style: ControllerStyle, modifier: Modifier = Modifier, size: Dp = 22.dp) {
    val picture = facePicture(button, style)
    if (picture != null) {
        Image(painterResource(picture), button.glyph(style), modifier.size(size))
    } else {
        Box(modifier.size(size).border(1.dp, Neon.Text, CircleShape), contentAlignment = Alignment.Center) {
            Text(button.glyph(style), color = Neon.Text, fontWeight = FontWeight.Black, fontSize = (size.value * 0.5f).sp, maxLines = 1)
        }
    }
}

/** "(A) confirms  (B) goes back", with the buttons of the chosen layout. */
@Composable
fun ConfirmBackLegend(style: ControllerStyle, modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        FaceButton(PadButton.A, style, size = 16.dp)
        Text(stringResource(R.string.controller_confirms), color = Neon.TextDim, fontSize = 13.sp, maxLines = 1)
        FaceButton(PadButton.B, style, Modifier.padding(start = 10.dp), size = 16.dp)
        Text(stringResource(R.string.controller_goes_back), color = Neon.TextDim, fontSize = 13.sp, maxLines = 1)
    }
}
