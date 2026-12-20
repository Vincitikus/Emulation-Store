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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.flow.MutableSharedFlow
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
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
        // The button printed A on a Nintendo pad is the one Android reports as BUTTON_B.
        assertTrue(tap(KeyEvent.KEYCODE_BUTTON_B))
        assertEquals(1, confirmed)
        assertEquals(0, dismissed)
        assertEquals(listOf(Effect.Select), sounds)
    }

    @Test fun nintendoPrintedBClosesAPopup() {
        open()
        assertTrue(tap(KeyEvent.KEYCODE_BUTTON_A))
        assertEquals(0, confirmed)
        assertEquals(1, dismissed)
        assertEquals(listOf(Effect.Back), sounds)
    }

    @Test fun xboxAConfirmsAndBClosesInsideAPopup() {
        style = ControllerStyle.Xbox
        open()
        assertTrue(tap(KeyEvent.KEYCODE_BUTTON_A))
        assertEquals(1 to 0, confirmed to dismissed)
        assertTrue(tap(KeyEvent.KEYCODE_BUTTON_B))
        assertEquals(1 to 1, confirmed to dismissed)
    }

    /** One press each, with nothing focused: the choices in the corners are not buttons to move between. */
    @Test fun oneConfirmPressConfirmsAndOneBackPressDismisses() {
        style = ControllerStyle.Xbox
        open()
        assertTrue(tap(KeyEvent.KEYCODE_BUTTON_A))
        assertEquals(1 to 0, confirmed to dismissed)
        assertTrue(tap(KeyEvent.KEYCODE_BUTTON_B))
        assertEquals(1 to 1, confirmed to dismissed)
        // The keyboard's own keys do the same.
        assertTrue(tap(KeyEvent.KEYCODE_ENTER))
        assertTrue(tap(KeyEvent.KEYCODE_ESCAPE))
        assertTrue(tap(KeyEvent.KEYCODE_BACK))
        assertEquals(2 to 3, confirmed to dismissed)
    }

    /** After a tap on the screen nothing is focusable by key, and the popup must still hear its buttons. */
    @Test fun oneConfirmPressConfirmsInTouchMode() {
        style = ControllerStyle.Xbox
        open(touchMode = true)
        assertTrue(tap(KeyEvent.KEYCODE_BUTTON_A))
        assertEquals(1 to 0, confirmed to dismissed)
        assertTrue(tap(KeyEvent.KEYCODE_BUTTON_B))
        assertEquals(1 to 1, confirmed to dismissed)
    }

    /** The release of the press that opened a popup, and a button held down, must not answer it. */
    @Test fun onlyAPressThatStartedInThePopupCounts() {
        style = ControllerStyle.Xbox
        open()
        key(KeyEvent.KEYCODE_BUTTON_A, KeyEvent.ACTION_UP)
        key(KeyEvent.KEYCODE_BUTTON_B, KeyEvent.ACTION_UP)
        assertEquals(0 to 0, confirmed to dismissed)
        key(KeyEvent.KEYCODE_BUTTON_A, KeyEvent.ACTION_DOWN, repeat = 3)
        key(KeyEvent.KEYCODE_BUTTON_A, KeyEvent.ACTION_UP)
        key(KeyEvent.KEYCODE_BUTTON_B, KeyEvent.ACTION_DOWN, repeat = 3)
        key(KeyEvent.KEYCODE_BUTTON_B, KeyEvent.ACTION_UP)
        assertEquals(0 to 0, confirmed to dismissed)
    }

    /** Reset App asks twice: the press that answers the first popup leaves the second one unanswered. */
    @Test fun aSecondPopupNeedsItsOwnPress() {
        style = ControllerStyle.Xbox
        var step by mutableStateOf(1)
        var erased = 0
        open {
            when (step) {
                1 -> ConfirmDialog("Reset App", "First", "Reset App", { step = 2 }, { step = 0 }, destructive = true)
                2 -> ConfirmDialog("Are You Sure?", "Second", "Erase Everything", { step = 0; erased++ }, { step = 0 }, destructive = true)
            }
        }
        key(KeyEvent.KEYCODE_BUTTON_A, KeyEvent.ACTION_DOWN)
        key(KeyEvent.KEYCODE_BUTTON_A, KeyEvent.ACTION_DOWN, repeat = 1)
        key(KeyEvent.KEYCODE_BUTTON_A, KeyEvent.ACTION_UP)
        assertEquals(2, step)
        compose.onNodeWithText("Are You Sure?").assertExists()
        // Still held or bouncing: repeats and a stray release in the new popup do nothing.
        key(KeyEvent.KEYCODE_BUTTON_A, KeyEvent.ACTION_DOWN, repeat = 2)
        key(KeyEvent.KEYCODE_BUTTON_A, KeyEvent.ACTION_UP)
        assertEquals(2 to 0, step to erased)
        assertTrue(tap(KeyEvent.KEYCODE_BUTTON_A))
        assertEquals(0 to 1, step to erased)
    }

    /** A button used inside a popup is the popup's alone: the screen behind does not hear it. */
    @Test fun padButtonsGoOnlyToThePopupOnTop() {
        style = ControllerStyle.Xbox
        val pad = MutableSharedFlow<PadButton>(extraBufferCapacity = 8)
        val keys = PadKeys({ style }, {}, { pad.tryEmit(it) })
        val outside = ArrayList<PadButton>()
        val inside = ArrayList<PadButton>()
        var created = 0
        var saved = ""
        var popup by mutableStateOf(0)
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        compose.setContent {
            CompositionLocalProvider(LocalPadKeys provides keys, LocalPad provides pad) {
                PadHandler { outside += it }
                when (popup) {
                    1 -> NeonPopup("Shelves", { popup = 0 }, extras = listOf(PopupChoice(PadButton.X, "Create Shelf") { created++ })) {
                        PadHandler { inside += it }
                        Text("Favorites")
                    }
                    // Without the focus: a blinking cursor would keep the test from ever settling.
                    2 -> CompositionLocalProvider(LocalInspectionMode provides true) {
                        TextInputDialog("New Shelf", "RPGs", "Name", { saved = it; popup = 0 }, { popup = 0 })
                    }
                }
            }
        }
        compose.waitForIdle()
        pad.tryEmit(PadButton.X)
        compose.waitForIdle()
        assertEquals(listOf(PadButton.X), outside)

        popup = 1
        compose.waitForIdle()
        assertTrue(tap(KeyEvent.KEYCODE_BUTTON_X))
        assertTrue(tap(KeyEvent.KEYCODE_BUTTON_START))
        assertEquals(1, created)
        assertEquals(listOf(PadButton.X, PadButton.Start), inside)
        assertEquals(listOf(PadButton.X), outside)

        // Start saves a text popup and does not reach the screen, where it opens the quick menu.
        popup = 2
        compose.waitForIdle()
        tap(KeyEvent.KEYCODE_BUTTON_START)
        assertEquals("RPGs", saved)
        assertEquals(0, popup)
        assertEquals(listOf(PadButton.X), outside)

        // With every popup closed the screen hears the buttons again.
        compose.waitForIdle()
        pad.tryEmit(PadButton.Y)
        compose.waitForIdle()
        assertEquals(listOf(PadButton.X, PadButton.Y), outside)
    }

    /** In a list the D-pad moves between the options and the confirm button picks the focused one. */
    @Test fun aChoiceListOpensOnTheSelectedOptionAndConfirmPicksTheFocusedOne() {
        style = ControllerStyle.Xbox
        var picked = ""
        open { ChoiceDialog("Sort", listOf("a" to "Title", "b" to "Newest", "c" to "Size"), "b", { picked = it }, { dismissed++ }) }
        tap(KeyEvent.KEYCODE_DPAD_DOWN)
        assertTrue(tap(KeyEvent.KEYCODE_BUTTON_A))
        assertEquals("c", picked)
        tap(KeyEvent.KEYCODE_DPAD_UP)
        tap(KeyEvent.KEYCODE_DPAD_UP)
        tap(KeyEvent.KEYCODE_DPAD_UP)
        assertTrue(tap(KeyEvent.KEYCODE_BUTTON_A))
        assertEquals("a", picked)
        assertTrue(tap(KeyEvent.KEYCODE_BUTTON_B))
        assertEquals(1, dismissed)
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
