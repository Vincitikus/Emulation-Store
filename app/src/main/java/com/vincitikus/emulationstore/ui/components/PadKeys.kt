package com.vincitikus.emulationstore.ui.components

import androidx.compose.foundation.layout.imePadding
import androidx.compose.ui.Modifier
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.SearchEvent
import android.view.Window
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.vincitikus.emulationstore.data.settings.ControllerStyle
import com.vincitikus.emulationstore.feedback.Tones.Effect

/** What a key press means to the app once the controller layout has been taken into account. */
sealed interface PadAction {
    /** A button the screens react to themselves, see [PadHandler]. */
    data class Press(val button: PadButton) : PadAction

    /** A key for the focused view. [keyCode] is the one to deliver, which may differ from the one pressed. */
    data class Key(val keyCode: Int) : PadAction
}

/**
 * Turns gamepad keys into what the app understands, the same way in every window.
 *
 * Gamepads send BUTTON_A/BUTTON_B, which Android views don't treat as select/back, so those become
 * DPAD_CENTER and BACK and every screen works with a controller without special handling. The other
 * buttons are passed to the screens as [PadButton] presses through [emit].
 *
 * The activity owns the one instance and feeds it its own keys; popups are separate windows whose
 * keys never reach the activity, so they feed the same instance through [DialogPadKeys].
 */
class PadKeys(
    private val style: () -> ControllerStyle,
    private val play: (Effect) -> Unit,
    private val emit: (PadButton) -> Unit,
    /** True when the device itself already sends A and B by their Nintendo positions, see [DeviceButtons]. */
    private val deviceSwapped: () -> Boolean = { false },
    private val log: (String) -> Unit = {},
) {
    /** A trigger can be held as a key, as an axis, or as both at once, depending on the pad. */
    private class TriggerState(val button: PadButton) {
        var key = false
        var axis = false
        val held get() = key || axis
    }

    private val leftTrigger = TriggerState(PadButton.L2)
    private val rightTrigger = TriggerState(PadButton.R2)
    private val lastPress = HashMap<PadButton, Long>()

    /** What each key that is down right now was taken to mean, so its release means the same. */
    private val held = HashMap<Long, PadAction>()

    /**
     * Handles one key event of a window. [deliver] hands an event to that window's own handling
     * and must not come back here. Returns true when the event is used up.
     */
    fun onKey(event: KeyEvent, deliver: (KeyEvent) -> Boolean): Boolean {
        val firstDown = event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0
        val id = event.deviceId.toLong() shl 32 or event.keyCode.toLong()
        // A layout change between press and release must not turn the release into another key.
        val action = if (firstDown) {
            actionFor(event.keyCode, style(), deviceSwapped()).also {
                held[id] = it
                if (KeyEvent.isGamepadButton(event.keyCode)) {
                    log("${KeyEvent.keyCodeToString(event.keyCode)} scan=${event.scanCode} device=${event.deviceId} layout=${style()} deviceSwapped=${deviceSwapped()} -> $it")
                }
            }
        } else {
            (if (event.action == KeyEvent.ACTION_UP) held.remove(id) else held[id]) ?: actionFor(event.keyCode, style(), deviceSwapped())
        }
        return when (action) {
            is PadAction.Press -> {
                when (action.button) {
                    PadButton.L2, PadButton.R2 -> {
                        val state = if (action.button == PadButton.L2) leftTrigger else rightTrigger
                        if (firstDown) trigger(state, event.eventTime, key = true)
                        else if (event.action == KeyEvent.ACTION_UP) trigger(state, event.eventTime, key = false)
                    }
                    else -> if (firstDown) press(action.button, event.eventTime)
                }
                true
            }
            is PadAction.Key -> {
                if (firstDown) {
                    when (action.keyCode) {
                        KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT ->
                            play(Effect.Move)
                        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> play(Effect.Select)
                        KeyEvent.KEYCODE_BACK -> play(Effect.Back)
                    }
                }
                if (action.keyCode == event.keyCode) return deliver(event)
                deliver(
                    KeyEvent(event.downTime, event.eventTime, event.action, action.keyCode, event.repeatCount, event.metaState,
                        event.deviceId, event.scanCode, event.flags, event.source),
                )
                // Always used up: left unhandled, Android would send its own idea of this button
                // (A is select, B is back, by position) as a second key.
                true
            }
        }
    }

    /** Analogue triggers arrive as axis movement rather than key presses on many pads. */
    fun onMotion(event: MotionEvent) {
        if (event.source and InputDevice.SOURCE_JOYSTICK != InputDevice.SOURCE_JOYSTICK || event.action != MotionEvent.ACTION_MOVE) return
        val left = maxOf(event.getAxisValue(MotionEvent.AXIS_LTRIGGER), event.getAxisValue(MotionEvent.AXIS_BRAKE))
        val right = maxOf(event.getAxisValue(MotionEvent.AXIS_RTRIGGER), event.getAxisValue(MotionEvent.AXIS_GAS))
        trigger(leftTrigger, event.eventTime, axis = pulled(left, leftTrigger.axis))
        trigger(rightTrigger, event.eventTime, axis = pulled(right, rightTrigger.axis))
    }

    /** Forgets everything held. A release that happens while another app is in front never arrives. */
    fun reset() {
        for (state in listOf(leftTrigger, rightTrigger)) { state.key = false; state.axis = false }
        held.clear()
    }

    /** One pull of a trigger is one press, whether the pad reports it as a key, an axis or both. */
    private fun trigger(state: TriggerState, time: Long, key: Boolean = state.key, axis: Boolean = state.axis) {
        val wasHeld = state.held
        state.key = key
        state.axis = axis
        if (state.held && !wasHeld) press(state.button, time)
    }

    /** Pulled past half way counts as held, and it has to come most of the way back to let go. */
    private fun pulled(value: Float, wasHeld: Boolean): Boolean = value > if (wasHeld) TriggerRelease else TriggerPress

    private fun press(button: PadButton, time: Long) {
        val last = lastPress[button]
        if (last != null && time - last in 0 until Debounce) return
        lastPress[button] = time
        if (button == PadButton.Start) play(Effect.Open)
        emit(button)
    }

    companion object {
        private const val TriggerPress = 0.5f
        private const val TriggerRelease = 0.3f
        private const val Debounce = 120L

        /**
         * The key as Android would report it on a pad that names its buttons by position (A at the
         * bottom). The Nintendo layout has A and B, and X and Y, the other way round, so they are
         * swapped when the chosen layout and what the device already sends disagree: the chosen
         * layout then decides which physical button confirms, whatever mode the device is in.
         */
        fun printed(keyCode: Int, style: ControllerStyle, deviceSwapped: Boolean = false): Int {
            if ((style == ControllerStyle.Nintendo) == deviceSwapped) return keyCode
            return when (keyCode) {
                KeyEvent.KEYCODE_BUTTON_A -> KeyEvent.KEYCODE_BUTTON_B
                KeyEvent.KEYCODE_BUTTON_B -> KeyEvent.KEYCODE_BUTTON_A
                KeyEvent.KEYCODE_BUTTON_X -> KeyEvent.KEYCODE_BUTTON_Y
                KeyEvent.KEYCODE_BUTTON_Y -> KeyEvent.KEYCODE_BUTTON_X
                else -> keyCode
            }
        }

        /** What the key Android reports as [keyCode] does with the given layout. */
        fun actionFor(keyCode: Int, style: ControllerStyle, deviceSwapped: Boolean = false): PadAction = when (printed(keyCode, style, deviceSwapped)) {
            KeyEvent.KEYCODE_BUTTON_A -> PadAction.Key(KeyEvent.KEYCODE_DPAD_CENTER)
            KeyEvent.KEYCODE_BUTTON_B -> PadAction.Key(KeyEvent.KEYCODE_BACK)
            KeyEvent.KEYCODE_BUTTON_X -> PadAction.Press(PadButton.X)
            KeyEvent.KEYCODE_BUTTON_Y -> PadAction.Press(PadButton.Y)
            KeyEvent.KEYCODE_BUTTON_L1 -> PadAction.Press(PadButton.L1)
            KeyEvent.KEYCODE_BUTTON_R1 -> PadAction.Press(PadButton.R1)
            KeyEvent.KEYCODE_BUTTON_L2 -> PadAction.Press(PadButton.L2)
            KeyEvent.KEYCODE_BUTTON_R2 -> PadAction.Press(PadButton.R2)
            KeyEvent.KEYCODE_BUTTON_START, KeyEvent.KEYCODE_MENU -> PadAction.Press(PadButton.Start)
            KeyEvent.KEYCODE_BUTTON_SELECT -> PadAction.Press(PadButton.Select)
            else -> PadAction.Key(keyCode)
        }
    }
}

/** The activity's key handling, for popups to share. Null where there is no activity behind, as in previews. */
val LocalPadKeys = staticCompositionLocalOf<PadKeys?> { null }

/**
 * The popups that are open, oldest first. Pad buttons belong to the one on top: a [PadHandler]
 * inside another popup, or on the screen behind, hears nothing until that one has closed.
 * Only touched on the main thread.
 */
object OpenPopups {
    private val stack = ArrayList<Any>()

    internal fun opened(popup: Any) { stack += popup }

    internal fun closed(popup: Any) { stack.remove(popup) }

    /** Whether a handler living in [popup] (null for a normal screen) gets the pad buttons right now. */
    fun accepts(popup: Any?): Boolean = if (popup == null) stack.isEmpty() else stack.lastOrNull() === popup
}

/** The popup this part of the screen is inside of, null on a normal screen. See [OpenPopups]. */
val LocalPopup = staticCompositionLocalOf<Any?> { null }

/**
 * Sends a popup window's keys through [PadKeys] before the popup sees them, and closes the popup on
 * Back itself: whether the system turns a Back key into "dismiss" depends on the Android version,
 * and a Back made from a gamepad button is not one it always honours.
 */
private class PadWindowCallback(
    val original: Window.Callback,
    private val keys: PadKeys?,
    private val onBack: () -> (() -> Unit)?,
) : Window.Callback by original {
    private var backDown = false

    override fun dispatchKeyEvent(event: KeyEvent): Boolean = keys?.onKey(event, ::deliver) ?: deliver(event)

    private fun deliver(event: KeyEvent): Boolean {
        val back = onBack()
        if (back == null || (event.keyCode != KeyEvent.KEYCODE_BACK && event.keyCode != KeyEvent.KEYCODE_ESCAPE)) {
            return original.dispatchKeyEvent(event)
        }
        // Only a press that started in this popup closes it, not the release of the one that opened it.
        if (event.action == KeyEvent.ACTION_DOWN) {
            if (event.repeatCount == 0) backDown = true
        } else if (event.action == KeyEvent.ACTION_UP && backDown) {
            backDown = false
            if (!event.isCanceled) back()
        }
        return true
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        keys?.onMotion(event)
        return original.dispatchGenericMotionEvent(event)
    }

    // Methods the interface gives a default body are not passed on by `by`, so these are spelled out.
    override fun onSearchRequested(searchEvent: SearchEvent?): Boolean = original.onSearchRequested(searchEvent)
    override fun onWindowStartingActionMode(callback: android.view.ActionMode.Callback?, type: Int): android.view.ActionMode? =
        original.onWindowStartingActionMode(callback, type)
    override fun onProvideKeyboardShortcuts(data: MutableList<android.view.KeyboardShortcutGroup>?, menu: android.view.Menu?, deviceId: Int) =
        original.onProvideKeyboardShortcuts(data, menu, deviceId)
    override fun onPointerCaptureChanged(hasCapture: Boolean) = original.onPointerCaptureChanged(hasCapture)
}

/**
 * Makes the gamepad work inside a popup exactly as on a normal screen. Call it anywhere in the
 * content of a `Dialog`; [PadDialog] already does. With [onBack], one press of Back (B on a
 * gamepad) calls it without relying on the system to dismiss the popup.
 */
@Composable
fun DialogPadKeys(onBack: (() -> Unit)? = null) {
    val keys = LocalPadKeys.current
    val view = LocalView.current
    val back by rememberUpdatedState(onBack)
    DisposableEffect(keys, view) {
        val window = generateSequence(view.parent) { it.parent }.filterIsInstance<DialogWindowProvider>().firstOrNull()?.window
        val original = window?.callback
        if (window == null || original == null || original is PadWindowCallback) {
            onDispose { }
        } else {
            val wrapped = PadWindowCallback(original, keys) { back }
            window.callback = wrapped
            onDispose { if (window.callback === wrapped) window.callback = original }
        }
    }
}

/**
 * A `Dialog` in which the gamepad works as on a normal screen. While it is the top popup, pad
 * buttons go only to the [PadHandler]s inside it.
 */
@Composable
fun PadDialog(onDismissRequest: () -> Unit, properties: DialogProperties = DialogProperties(), content: @Composable () -> Unit) {
    val popup = remember { Any() }
    DisposableEffect(popup) {
        OpenPopups.opened(popup)
        onDispose { OpenPopups.closed(popup) }
    }
    Dialog(onDismissRequest, properties) {
        DialogPadKeys(onBack = onDismissRequest.takeIf { properties.dismissOnBackPress })
        // The keyboard pushes a popup up too, so what is typed and the popup's buttons stay in view.
        androidx.compose.foundation.layout.Box(Modifier.imePadding()) {
            CompositionLocalProvider(LocalPopup provides popup, content = content)
        }
    }
}
