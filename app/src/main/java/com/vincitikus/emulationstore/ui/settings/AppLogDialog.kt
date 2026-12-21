package com.vincitikus.emulationstore.ui.settings

import com.vincitikus.emulationstore.ui.components.NeonPopup
import com.vincitikus.emulationstore.ui.components.PopupChoice
import com.vincitikus.emulationstore.ui.components.PadButton
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vincitikus.emulationstore.R
import com.vincitikus.emulationstore.ui.str
import com.vincitikus.emulationstore.ui.theme.Neon
import kotlinx.coroutines.launch

/** How many of the newest lines the viewer shows; the exported file has everything. */
const val AppLogViewLines = 800

/**
 * Shows the app log, newest lines last and scrolled to the end. With a controller, Up and Down
 * scroll the text; Clear and Share are one press on their own buttons.
 */
@Composable
fun AppLogDialog(lines: List<String>, onExport: () -> Unit, onClear: () -> Unit, onDismiss: () -> Unit) {
    NeonPopup(
        str(R.string.app_log), onDismiss,
        extras = if (lines.isEmpty()) emptyList() else listOf(
            PopupChoice(PadButton.Y, str(R.string.action_clear), Neon.Error, onClear),
            PopupChoice(PadButton.X, str(R.string.action_share), onClick = onExport),
        ),
        fillScreen = true,
    ) {
        val list = rememberLazyListState()
        val scope = rememberCoroutineScope()
        val interaction = remember { MutableInteractionSource() }
        val focused by interaction.collectIsFocusedAsState()
        val focus = remember { FocusRequester() }
        LaunchedEffect(lines.size) {
            if (lines.isNotEmpty()) list.scrollToItem(lines.lastIndex)
            runCatching { focus.requestFocus() }
        }
        Box(
            Modifier
                .weight(1f).fillMaxWidth()
                .background(Neon.Night, RoundedCornerShape(12.dp))
                .border(if (focused) 2.dp else 1.dp, if (focused) Neon.Cyan else Neon.Violet.copy(alpha = 0.3f), RoundedCornerShape(12.dp))
                .focusRequester(focus)
                .onPreviewKeyEvent { event ->
                    val step = when (event.key) {
                        Key.DirectionUp -> -1
                        Key.DirectionDown -> 1
                        else -> return@onPreviewKeyEvent false
                    }
                    val canMove = if (step < 0) list.canScrollBackward else list.canScrollForward
                    if (!canMove) return@onPreviewKeyEvent false
                    if (event.type == KeyEventType.KeyDown) scope.launch { list.animateScrollBy(step * 360f) }
                    true
                }
                .focusable(interactionSource = interaction)
                .padding(10.dp),
        ) {
            if (lines.isEmpty()) {
                Text(str(R.string.error_log_empty), color = Neon.TextDim, modifier = Modifier.align(Alignment.Center))
            } else {
                LazyColumn(state = list, modifier = Modifier.fillMaxSize()) {
                    items(lines.size) { index ->
                        val line = lines[index]
                        Text(line, color = lineColor(line), fontFamily = FontFamily.Monospace, fontSize = 11.sp, lineHeight = 15.sp)
                    }
                }
            }
        }
    }
}

private val LevelMark = Regex("""^\S+ ([IWE])/""")

private fun lineColor(line: String): Color = when {
    line.startsWith("====") -> Neon.Cyan
    else -> when (LevelMark.find(line)?.groupValues?.get(1)) {
        "E" -> Neon.Error
        "W" -> Color(0xFFFFC857)
        "I" -> Neon.Text
        else -> Neon.TextDim // stack traces and lines from older versions
    }
}
