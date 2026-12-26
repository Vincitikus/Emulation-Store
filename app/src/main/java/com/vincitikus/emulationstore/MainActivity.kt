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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import com.vincitikus.emulationstore.data.settings.ControllerStyle
import com.vincitikus.emulationstore.data.util.AppLog
import com.vincitikus.emulationstore.ui.components.DeviceButtons
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.vincitikus.emulationstore.ui.AppLocale
import com.vincitikus.emulationstore.ui.AppNavHost
import com.vincitikus.emulationstore.ui.LocalContainer
import com.vincitikus.emulationstore.ui.components.LocalControllerConnected
import com.vincitikus.emulationstore.ui.components.LocalControllerStyle
import com.vincitikus.emulationstore.ui.components.LocalPad
import com.vincitikus.emulationstore.ui.components.LocalPadKeys
import com.vincitikus.emulationstore.ui.components.PadButton
import com.vincitikus.emulationstore.ui.components.PadKeys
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

    /** The one place gamepad keys are translated, shared with the popups, which are windows of their own. */
    private val padKeys = PadKeys(
        style = { container.settings.current.prefs.controllerStyle },
        play = { container.feedback.play(it) },
        emit = { pad.tryEmit(it) },
        deviceSwapped = { deviceSwapped },
        log = { AppLog.info("Pad", it) },
    )

    /** Whether the device's own button mode already swaps A/B, read again every time the app comes to the front. */
    private var deviceSwapped = false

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
        // The app is always dark, so the system bars get light icons whatever the device theme is.
        val bars = androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)

        getSystemService(InputManager::class.java).registerInputDeviceListener(deviceListener, null)
        refreshController()
        askForNotifications()
        deviceSwapped = DeviceButtons.swapped(this)
        // Until setup is done, the layout follows the mode the device is in.
        if (savedInstanceState == null && !container.settings.current.prefs.onboarded && deviceSwapped) {
            lifecycleScope.launch { container.settings.updatePrefs { it.copy(controllerStyle = ControllerStyle.Nintendo) } }
        }

        // A new language needs the screens rebuilt with the new strings.
        lifecycleScope.launch {
            container.settings.settings.map { it.prefs.language }.distinctUntilChanged().drop(1).collect {
                AppLocale.apply(this@MainActivity, it)
                recreate()
            }
        }

        setContent {
            val settings by container.settings.settings.collectAsState()
            EmulationStoreTheme(settings.prefs.textPercent) {
                CompositionLocalProvider(
                    LocalContainer provides container,
                    LocalControllerConnected provides controllerConnected.value,
                    LocalControllerStyle provides settings.prefs.controllerStyle,
                    LocalPad provides pad,
                    LocalPadKeys provides padKeys,
                ) {
                    Box(Modifier.fillMaxSize().background(Neon.Night)
                            // The bottom is left to the screens: the button hints sit right above the system bar.
                            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top))
                            // The keyboard pushes the app up instead of covering it, and lets it down again when it closes.
                            .imePadding()) {
                        AppNavHost()
                        com.vincitikus.emulationstore.ui.settings.UpdatePrompt()
                    }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        deviceSwapped = DeviceButtons.swapped(this)
        AppLog.info("Pad", "Device buttons: ${DeviceButtons.describe(this)}, swapped=$deviceSwapped, layout=${container.settings.current.prefs.controllerStyle}")
        container.feedback.setForeground(true)
        container.installed.refresh()
        container.sync.startOnOpen()
        container.playTimes.returned()
        container.installer.cameBack()
    }

    override fun onStop() {
        // A release that happens while another app is in front never arrives here.
        padKeys.reset()
        container.feedback.setForeground(false)
        super.onStop()
    }

    override fun onDestroy() {
        getSystemService(InputManager::class.java).unregisterInputDeviceListener(deviceListener)
        super.onDestroy()
    }

    /** Gamepad buttons are translated by [PadKeys], so every screen works with a controller. */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean = padKeys.onKey(event) { super.dispatchKeyEvent(it) }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        padKeys.onMotion(event)
        return super.dispatchGenericMotionEvent(event)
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
