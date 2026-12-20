package com.vincitikus.emulationstore

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.input.InputManager
import android.os.Build
import android.os.Bundle
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.vincitikus.emulationstore.data.settings.ControllerStyle
import com.vincitikus.emulationstore.feedback.Tones.Effect
import com.vincitikus.emulationstore.ui.AppLocale
import com.vincitikus.emulationstore.ui.AppNavHost
import com.vincitikus.emulationstore.ui.LocalContainer
import com.vincitikus.emulationstore.ui.components.LocalControllerConnected
import com.vincitikus.emulationstore.ui.components.LocalControllerStyle
import com.vincitikus.emulationstore.ui.components.LocalPad
import com.vincitikus.emulationstore.ui.components.PadButton
import com.vincitikus.emulationstore.ui.theme.EmulationStoreTheme
import com.vincitikus.emulationstore.ui.theme.Neon
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val container get() = (application as EmulationStoreApp).container
    private val controllerConnected = mutableStateOf(false)
    private val pad = MutableSharedFlow<PadButton>(extraBufferCapacity = 8, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    private var leftTriggerHeld = false
    private var rightTriggerHeld = false

    private val lastPress = HashMap<PadButton, Long>()

    /** Triggers can report both a key and an axis for one pull; only the first counts. */
    private fun press(button: PadButton) {
        val now = android.os.SystemClock.uptimeMillis()
        if (now - (lastPress[button] ?: 0L) < 120) return
        lastPress[button] = now
        if (button == PadButton.Start) container.feedback.play(Effect.Open)
        pad.tryEmit(button)
    }

    private val deviceListener = object : InputManager.InputDeviceListener {
        override fun onInputDeviceAdded(deviceId: Int) = refreshController()
        override fun onInputDeviceRemoved(deviceId: Int) = refreshController()
        override fun onInputDeviceChanged(deviceId: Int) = refreshController()
    }

    override fun attachBaseContext(newBase: Context) {
        val language = (newBase.applicationContext as EmulationStoreApp).container.settings.current.prefs.language
        super.attachBaseContext(AppLocale.wrap(newBase, language))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        getSystemService(InputManager::class.java).registerInputDeviceListener(deviceListener, null)
        refreshController()
        askForNotifications()

        // A new language needs the screens rebuilt with the new strings.
        lifecycleScope.launch {
            container.settings.settings.map { it.prefs.language }.distinctUntilChanged().drop(1).collect {
                AppLocale.apply(this@MainActivity, it)
                recreate()
            }
        }

        setContent {
            val settings by container.settings.settings.collectAsState()
            EmulationStoreTheme {
                CompositionLocalProvider(
                    LocalContainer provides container,
                    LocalControllerConnected provides controllerConnected.value,
                    LocalControllerStyle provides settings.prefs.controllerStyle,
                    LocalPad provides pad,
                ) {
                    Box(Modifier.fillMaxSize().background(Neon.Night).safeDrawingPadding()) {
                        AppNavHost()
                    }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        container.feedback.setForeground(true)
        container.installed.refresh()
        container.sync.startIfDue()
    }

    override fun onStop() {
        container.feedback.setForeground(false)
        super.onStop()
    }

    override fun onDestroy() {
        getSystemService(InputManager::class.java).unregisterInputDeviceListener(deviceListener)
        super.onDestroy()
    }

    /**
     * Gamepads send BUTTON_A/BUTTON_B, which Android views don't treat as select/back, so those
     * are translated here and every screen works with a controller without special handling.
     * The other buttons are passed to the screens as [PadButton] presses.
     */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val code = physicalToPrinted(event.keyCode)
        val down = event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0
        val button = when (code) {
            KeyEvent.KEYCODE_BUTTON_X -> PadButton.X
            KeyEvent.KEYCODE_BUTTON_Y -> PadButton.Y
            KeyEvent.KEYCODE_BUTTON_L1 -> PadButton.L1
            KeyEvent.KEYCODE_BUTTON_R1 -> PadButton.R1
            KeyEvent.KEYCODE_BUTTON_L2 -> PadButton.L2
            KeyEvent.KEYCODE_BUTTON_R2 -> PadButton.R2
            KeyEvent.KEYCODE_BUTTON_START, KeyEvent.KEYCODE_MENU -> PadButton.Start
            KeyEvent.KEYCODE_BUTTON_SELECT -> PadButton.Select
            else -> null
        }
        if (button != null) {
            if (down) press(button)
            return true
        }
        val mapped = when (code) {
            KeyEvent.KEYCODE_BUTTON_A -> KeyEvent.KEYCODE_DPAD_CENTER
            KeyEvent.KEYCODE_BUTTON_B -> KeyEvent.KEYCODE_BACK
            else -> code
        }
        if (down) {
            when (mapped) {
                KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT ->
                    container.feedback.play(Effect.Move)
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> container.feedback.play(Effect.Select)
                KeyEvent.KEYCODE_BACK -> container.feedback.play(Effect.Back)
            }
        }
        if (mapped != event.keyCode) {
            return super.dispatchKeyEvent(
                KeyEvent(event.downTime, event.eventTime, event.action, mapped, event.repeatCount, event.metaState,
                    event.deviceId, event.scanCode, event.flags, event.source),
            )
        }
        return super.dispatchKeyEvent(event)
    }

    /** Analogue triggers arrive as axis movement rather than key presses on many pads. */
    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        if (event.source and InputDevice.SOURCE_JOYSTICK == InputDevice.SOURCE_JOYSTICK && event.action == MotionEvent.ACTION_MOVE) {
            val left = maxOf(event.getAxisValue(MotionEvent.AXIS_LTRIGGER), event.getAxisValue(MotionEvent.AXIS_BRAKE)) > 0.5f
            val right = maxOf(event.getAxisValue(MotionEvent.AXIS_RTRIGGER), event.getAxisValue(MotionEvent.AXIS_GAS)) > 0.5f
            if (left && !leftTriggerHeld) press(PadButton.L2)
            if (right && !rightTriggerHeld) press(PadButton.R2)
            leftTriggerHeld = left
            rightTriggerHeld = right
        }
        return super.dispatchGenericMotionEvent(event)
    }

    /** On Nintendo pads the printed A/B and X/Y sit where Android expects B/A and Y/X. */
    private fun physicalToPrinted(keyCode: Int): Int {
        if (container.settings.current.prefs.controllerStyle != ControllerStyle.Nintendo) return keyCode
        return when (keyCode) {
            KeyEvent.KEYCODE_BUTTON_A -> KeyEvent.KEYCODE_BUTTON_B
            KeyEvent.KEYCODE_BUTTON_B -> KeyEvent.KEYCODE_BUTTON_A
            KeyEvent.KEYCODE_BUTTON_X -> KeyEvent.KEYCODE_BUTTON_Y
            KeyEvent.KEYCODE_BUTTON_Y -> KeyEvent.KEYCODE_BUTTON_X
            else -> keyCode
        }
    }

    private fun refreshController() {
        controllerConnected.value = InputDevice.getDeviceIds().any { id ->
            val sources = InputDevice.getDevice(id)?.sources ?: 0
            sources and InputDevice.SOURCE_GAMEPAD == InputDevice.SOURCE_GAMEPAD ||
                sources and InputDevice.SOURCE_JOYSTICK == InputDevice.SOURCE_JOYSTICK
        }
    }

    private fun askForNotifications() {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
    }
}
