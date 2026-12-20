package com.vincitikus.emulationstore.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vincitikus.emulationstore.ui.theme.Neon

/** One button prompt, like "(Y) Search". */
data class Hint(val button: String, val label: String)

/** The strip of button prompts shown at the bottom of each screen, console style. */
@Composable
fun ControllerHints(hints: List<Hint>, modifier: Modifier = Modifier) {
    if (!LocalControllerConnected.current) return
    Row(
        modifier
            .background(Neon.Night.copy(alpha = 0.85f), RoundedCornerShape(50))
            .border(1.dp, Neon.Violet.copy(alpha = 0.4f), RoundedCornerShape(50))
            .padding(horizontal = 18.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        hints.forEach { hint ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(22.dp).background(Neon.Text, CircleShape),
                    contentAlignment = Alignment.Center,
                ) { Text(hint.button, color = Neon.Night, fontWeight = FontWeight.Black, fontSize = 11.sp) }
                Text(hint.label, color = Neon.TextDim, fontSize = 13.sp, modifier = Modifier.padding(start = 6.dp))
            }
        }
    }
}

/** True when a gamepad is connected; hints are hidden on touch-only devices. */
val LocalControllerConnected = androidx.compose.runtime.compositionLocalOf { false }

/** Gamepad buttons the screens react to, besides A/B which act as select/back everywhere. */
enum class PadButton { X, Y, L1, R1, Start, Select }

/** Maps a key event to a [PadButton] on key-up, or null. */
fun KeyEvent.padButton(): PadButton? {
    if (type != KeyEventType.KeyUp) return null
    return when (key) {
        Key.ButtonX -> PadButton.X
        Key.ButtonY -> PadButton.Y
        Key.ButtonL1 -> PadButton.L1
        Key.ButtonR1 -> PadButton.R1
        Key.ButtonStart, Key.Menu -> PadButton.Start
        Key.ButtonSelect -> PadButton.Select
        else -> null
    }
}
