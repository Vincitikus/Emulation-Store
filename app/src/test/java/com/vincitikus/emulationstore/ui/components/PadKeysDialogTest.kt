package com.vincitikus.emulationstore.ui.components

import android.view.InputDevice
import android.view.KeyEvent
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.requestFocus
import androidx.test.platform.app.InstrumentationRegistry
import com.vincitikus.emulationstore.data.settings.ControllerStyle
import com.vincitikus.emulationstore.feedback.Tones.Effect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/** Popups are windows of their own: their keys must be translated like the activity's. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-xhdpi", application = android.app.Application::class)
class PadKeysDialogTest {
    @get:Rule val compose = createComposeRule()

    private var style = ControllerStyle.Nintendo
    private val sounds = ArrayList<Effect>()
    private val presses = ArrayList<PadButton>()
    private val keys = PadKeys({ style }, { sounds += it }, { presses += it })
    private var confirmed = 0
    private var dismissed = 0
    private var time = 1000L

    private fun open(touchMode: Boolean = false, content: @androidx.compose.runtime.Composable () -> Unit = {
        ConfirmDialog("Delete This?", "It will be gone.", "Delete", { confirmed++ }, { dismissed++ })
    }) {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(touchMode)
        compose.setContent { CompositionLocalProvider(LocalPadKeys provides keys) { content() } }
        compose.waitForIdle()
    }

    /** Sends a key the way the system does: to the top view of the popup's window. */
    private fun key(code: Int, action: Int, repeat: Int = 0): Boolean {
        val decor = ShadowDialog.getLatestDialog().window!!.decorView
        val used = compose.runOnUiThread {
            decor.dispatchKeyEvent(KeyEvent(time, time, action, code, repeat, 0, 7, 0, 0, InputDevice.SOURCE_GAMEPAD))
        }
        compose.waitForIdle()
        return used
    }

    private fun tap(code: Int): Boolean {
        time += 500
        val down = key(code, KeyEvent.ACTION_DOWN)
        val up = key(code, KeyEvent.ACTION_UP)
        return down && up
    }

    @Test fun nintendoPrintedAConfirmsInsideAPopup() {
        open()
        compose.onNodeWithText("Delete").requestFocus()
        // The button printed A on a Nintendo pad is the one Android reports as BUTTON_B.
        assertTrue(tap(KeyEvent.KEYCODE_BUTTON_B))
        assertEquals(1, confirmed)
        assertEquals(0, dismissed)
        assertEquals(listOf(Effect.Select), sounds)
    }

    @Test fun nintendoPrintedBClosesAPopup() {
        open()
        compose.onNodeWithText("Delete").requestFocus()
        assertTrue(tap(KeyEvent.KEYCODE_BUTTON_A))
        assertEquals(0, confirmed)
        assertEquals(1, dismissed)
        assertEquals(listOf(Effect.Back), sounds)
    }

    @Test fun xboxAConfirmsAndBClosesInsideAPopup() {
        style = ControllerStyle.Xbox
        open()
        compose.onNodeWithText("Delete").requestFocus()
        assertTrue(tap(KeyEvent.KEYCODE_BUTTON_A))
        assertEquals(1 to 0, confirmed to dismissed)
        assertTrue(tap(KeyEvent.KEYCODE_BUTTON_B))
        assertEquals(1 to 1, confirmed to dismissed)
    }

    @Test fun confirmWithNothingToPressIsNotLeftForTheSystemToTurnIntoBack() {
        var closed = 0
        open { PadDialog(onDismissRequest = { closed++ }) { Text("Scanner") } }
        // A key reported as unused goes back to Android, which then sends this position's default: back.
        assertTrue(tap(KeyEvent.KEYCODE_BUTTON_B))
        assertEquals(0, closed)
        assertTrue(tap(KeyEvent.KEYCODE_BUTTON_A))
        assertEquals(1, closed)
    }

    @Test fun otherButtonsReachTheScreensFromAPopup() {
        open()
        assertTrue(tap(KeyEvent.KEYCODE_BUTTON_START))
        assertTrue(tap(KeyEvent.KEYCODE_BUTTON_X))
        assertTrue(tap(KeyEvent.KEYCODE_BUTTON_R2))
        assertEquals(listOf(PadButton.Start, PadButton.Y, PadButton.R2), presses)
        assertEquals(listOf(Effect.Open), sounds)
        assertEquals(0 to 0, confirmed to dismissed)
    }

    @Test fun aLayoutChangeWhileAButtonIsHeldKeepsPressAndReleaseTogether() {
        open()
        compose.onNodeWithText("Delete").requestFocus()
        key(KeyEvent.KEYCODE_BUTTON_B, KeyEvent.ACTION_DOWN)
        style = ControllerStyle.Xbox
        key(KeyEvent.KEYCODE_BUTTON_B, KeyEvent.ACTION_UP)
        assertEquals(1 to 0, confirmed to dismissed)
    }

    @Test fun keyboardKeysReachThePopupUnchanged() {
        val seen = ArrayList<Int>()
        val focus = FocusRequester()
        open {
            PadDialog(onDismissRequest = { dismissed++ }) {
                Box(
                    Modifier.size(40.dp).focusRequester(focus)
                        .onPreviewKeyEvent { if (it.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) seen += it.nativeKeyEvent.keyCode; false }
                        .focusable(),
                )
            }
        }
        compose.runOnUiThread { focus.requestFocus() }
        // Letters and Enter from a keyboard are not gamepad buttons; printed A arrives as select.
        for (code in listOf(KeyEvent.KEYCODE_X, KeyEvent.KEYCODE_A, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_DEL, KeyEvent.KEYCODE_BUTTON_B)) {
            key(code, KeyEvent.ACTION_DOWN)
            key(code, KeyEvent.ACTION_UP)
        }
        assertEquals(
            listOf(KeyEvent.KEYCODE_X, KeyEvent.KEYCODE_A, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_DEL, KeyEvent.KEYCODE_DPAD_CENTER),
            seen,
        )
        assertEquals(emptyList<PadButton>(), presses)
        assertEquals(0, dismissed)
    }
}
