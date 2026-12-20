package com.vincitikus.emulationstore.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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

/** One button prompt, like "(Y) Search". [second] adds a paired button, like "(LB)(RB) Tabs". */
data class Hint(val button: PadButton, val label: String, val second: PadButton? = null)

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

/**
 * Runs [onButton] for every pad button pressed while this is on screen. Buttons belong to the
 * popup on top: while one is open, only the handlers inside it run (see [OpenPopups]).
 */
@Composable
fun PadHandler(enabled: Boolean = true, onButton: (PadButton) -> Unit) {
    val pad = LocalPad.current
    val popup = LocalPopup.current
    val current by rememberUpdatedState(onButton)
    LaunchedEffect(pad, enabled, popup) { if (enabled) pad.collect { if (OpenPopups.accepts(popup)) current(it) } }
}

/**
 * The strip of button prompts shown at the bottom of each screen, console style. It is small and
 * half see-through so the covers behind it stay visible.
 */
@Composable
fun ControllerHints(hints: List<Hint>, modifier: Modifier = Modifier) {
    if (!LocalControllerConnected.current) return
    val style = LocalControllerStyle.current
    Row(
        modifier
            .background(Neon.Night.copy(alpha = 0.5f), RoundedCornerShape(50))
            .border(0.5.dp, Neon.Violet.copy(alpha = 0.25f), RoundedCornerShape(50))
            .padding(horizontal = 11.dp, vertical = 2.5.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        hints.forEach { hint ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                PadPicture(hint.button, style)
                hint.second?.let { PadPicture(it, style) }
                Text(
                    hint.label, color = Neon.Text.copy(alpha = 0.85f), fontSize = 9.sp, lineHeight = 11.sp, maxLines = 1,
                    modifier = Modifier.padding(start = 3.dp),
                )
            }
        }
    }
}

/** The drawings have a margin around them, so 18dp gives a button about 13dp across. */
@Composable
private fun PadPicture(button: PadButton, style: ControllerStyle) {
    Image(painterResource(padPicture(button, style)), button.glyph(style), Modifier.size(18.dp))
}

/** The picture of a button as it is printed on the controller of a layout. */
private fun padPicture(button: PadButton, style: ControllerStyle): Int = when (style) {
    ControllerStyle.Nintendo -> when (button) {
        PadButton.A -> R.drawable.pad_nintendo_a
        PadButton.B -> R.drawable.pad_nintendo_b
        PadButton.X -> R.drawable.pad_nintendo_x
        PadButton.Y -> R.drawable.pad_nintendo_y
        PadButton.L1 -> R.drawable.pad_nintendo_l1
        PadButton.R1 -> R.drawable.pad_nintendo_r1
        PadButton.L2 -> R.drawable.pad_nintendo_l2
        PadButton.R2 -> R.drawable.pad_nintendo_r2
        PadButton.Start -> R.drawable.pad_nintendo_start
        PadButton.Select -> R.drawable.pad_nintendo_select
    }
    ControllerStyle.Xbox -> when (button) {
        PadButton.A -> R.drawable.pad_xbox_a
        PadButton.B -> R.drawable.pad_xbox_b
        PadButton.X -> R.drawable.pad_xbox_x
        PadButton.Y -> R.drawable.pad_xbox_y
        PadButton.L1 -> R.drawable.pad_xbox_l1
        PadButton.R1 -> R.drawable.pad_xbox_r1
        PadButton.L2 -> R.drawable.pad_xbox_l2
        PadButton.R2 -> R.drawable.pad_xbox_r2
        PadButton.Start -> R.drawable.pad_xbox_start
        PadButton.Select -> R.drawable.pad_xbox_select
    }
    ControllerStyle.PlayStation -> when (button) {
        PadButton.A -> R.drawable.pad_playstation_a
        PadButton.B -> R.drawable.pad_playstation_b
        PadButton.X -> R.drawable.pad_playstation_x
        PadButton.Y -> R.drawable.pad_playstation_y
        PadButton.L1 -> R.drawable.pad_playstation_l1
        PadButton.R1 -> R.drawable.pad_playstation_r1
        PadButton.L2 -> R.drawable.pad_playstation_l2
        PadButton.R2 -> R.drawable.pad_playstation_r2
        PadButton.Start -> R.drawable.pad_playstation_start
        PadButton.Select -> R.drawable.pad_playstation_select
    }
}

/** A face button as it looks on the controller of the chosen layout. */
@Composable
fun FaceButton(button: PadButton, style: ControllerStyle, modifier: Modifier = Modifier, size: Dp = 22.dp) {
    Image(painterResource(padPicture(button, style)), button.glyph(style), modifier.size(size))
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
