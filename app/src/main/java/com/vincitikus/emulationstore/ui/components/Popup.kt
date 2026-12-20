package com.vincitikus.emulationstore.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.vincitikus.emulationstore.R
import com.vincitikus.emulationstore.data.util.AppLog
import com.vincitikus.emulationstore.ui.str
import com.vincitikus.emulationstore.ui.theme.Neon

/**
 * One choice at the bottom of a popup: the picture of [button] and what it does. One press of the
 * button, or a tap on the label, runs [onClick]. With [onClick] null it is only a reminder of
 * what the button does to the item that has focus, like "(A) Select" under a list.
 */
class PopupChoice(
    val button: PadButton,
    val label: String,
    val tint: Color = Color.Unspecified,
    val onClick: (() -> Unit)? = null,
)

/**
 * The frame every popup of the app uses: a rounded dark panel with the title centred at the top
 * and the choices pinned along the bottom, Back in the left corner and [confirm] in the right one,
 * each drawn with its button. The choices never take focus, so one press is enough.
 *
 * Back (B) always calls [onDismiss]. A [confirm] on A is picked by the confirm button when nothing
 * inside the popup used the press; choices on any other button ([extras], or a [confirm] on Start
 * for popups in which A belongs to a text field) are picked by that button. Only a press that
 * started in this popup counts, so the press that opened it can never also answer it.
 *
 * [content] sits between the title and the choices and may scroll and hold focus; without any,
 * the popup itself holds the focus. [fillScreen] is for long content such as a log.
 */
@Composable
fun NeonPopup(
    title: String,
    onDismiss: () -> Unit,
    confirm: PopupChoice? = null,
    extras: List<PopupChoice> = emptyList(),
    backLabel: String = str(R.string.action_back),
    text: String? = null,
    maxWidth: Dp = 460.dp,
    fillScreen: Boolean = false,
    content: (@Composable ColumnScope.() -> Unit)? = null,
) {
    val style = LocalControllerStyle.current
    val keys = remember { FocusRequester() }
    var confirmDown by remember { mutableStateOf(false) }
    var focusInside by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(26.dp)

    DisposableEffect(title) {
        AppLog.info(LogTag, "Opened: \"$title\"")
        onDispose { AppLog.info(LogTag, "Closed: \"$title\"") }
    }
    fun dismiss() {
        AppLog.info(LogTag, "\"$title\": $backLabel")
        onDismiss()
    }
    fun choose(choice: PopupChoice) {
        val action = choice.onClick ?: return
        AppLog.info(LogTag, "\"$title\": ${choice.label}")
        action()
    }
    val pressConfirm = confirm?.takeIf { it.button == PadButton.A && it.onClick != null }
    val byButton = (listOfNotNull(confirm) + extras).filter { it.button != PadButton.A && it.button != PadButton.B }

    // The popup sets its own width; the platform's default one is too narrow for some of them.
    PadDialog(onDismissRequest = ::dismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        PadHandler { button -> byButton.firstOrNull { it.button == button }?.let(::choose) }
        // The panel takes the focus unless something inside it already has.
        LaunchedEffect(Unit) {
            repeat(10) {
                if (focusInside || runCatching { keys.requestFocus() }.getOrDefault(false)) return@LaunchedEffect
                withFrameNanos { }
            }
        }
        Column(
            (if (fillScreen) Modifier.fillMaxWidth(0.94f).fillMaxHeight(0.92f) else Modifier.padding(vertical = 16.dp).widthIn(min = 380.dp, max = maxWidth))
                .onFocusChanged { focusInside = it.hasFocus }
                .focusRequester(keys)
                .onKeyEvent { event ->
                    when (event.key) {
                        Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                            if (pressConfirm == null) return@onKeyEvent false
                            if (event.type == KeyEventType.KeyDown) {
                                if (event.nativeKeyEvent.repeatCount == 0) confirmDown = true
                            } else if (event.type == KeyEventType.KeyUp && confirmDown) {
                                confirmDown = false
                                choose(pressConfirm)
                            }
                            true
                        }
                        else -> false
                    }
                }
                .focusable()
                .clip(shape)
                .background(Neon.Panel)
                .border(1.dp, Neon.Violet.copy(alpha = 0.45f), shape)
                .padding(horizontal = 26.dp, vertical = 22.dp),
        ) {
            val bare = text == null && content == null
            Text(
                title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(top = if (fillScreen) 0.dp else 10.dp, bottom = if (bare) 34.dp else 14.dp),
            )
            if (text != null) Text(
                text, color = Neon.TextDim, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
            if (content != null) {
                if (text != null) Spacer(Modifier.height(14.dp))
                Column(Modifier.weight(1f, fill = fillScreen).fillMaxWidth(), content = content)
            }
            if (!bare) Spacer(Modifier.height(22.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                PopupChoiceLabel(PopupChoice(PadButton.B, backLabel, onClick = ::dismiss), style) { dismiss() }
                Box(Modifier.weight(1f))
                extras.forEach { choice -> PopupChoiceLabel(choice, style) { choose(choice) } }
                if (confirm != null) PopupChoiceLabel(confirm, style) { choose(confirm) }
            }
        }
    }
}

private const val LogTag = "Popup"

/**
 * Gives the focus to [requester] when a popup opens. A popup's window is not laid out yet when
 * its content is first composed, so the request is repeated for a few frames until it is taken.
 * On a group, the first item inside it that can take the focus gets it.
 */
@Composable
fun PopupFocus(requester: FocusRequester, key: Any? = Unit) {
    // A preview has no keys to send, and a focused text field would blink its cursor in it for ever.
    if (LocalInspectionMode.current) return
    LaunchedEffect(key) {
        repeat(10) {
            if (runCatching { requester.requestFocus() }.getOrDefault(false)) return@LaunchedEffect
            withFrameNanos { }
        }
    }
}

/** The button's picture and its label. Tappable when the choice does something, never focused. */
@Composable
private fun PopupChoiceLabel(choice: PopupChoice, style: com.vincitikus.emulationstore.data.settings.ControllerStyle, onClick: () -> Unit) {
    Row(
        Modifier.clip(RoundedCornerShape(50))
            .then(if (choice.onClick != null) Modifier.pointerInput(Unit) { detectTapGestures { onClick() } } else Modifier)
            .padding(horizontal = 6.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        FaceButton(choice.button, style, size = 34.dp)
        Text(choice.label, color = choice.tint, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** A row of a pick-one list inside a popup. */
@Composable
fun PopupOption(label: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    Text(
        label,
        color = if (selected) Neon.Cyan else Neon.Text,
        modifier = modifier.fillMaxWidth()
            .neonClickable(shape, zoom = 1.01f, onClick = onClick)
            .background(if (selected) Neon.Cyan.copy(alpha = 0.14f) else Neon.PanelHigh, shape)
            .padding(14.dp),
    )
}
