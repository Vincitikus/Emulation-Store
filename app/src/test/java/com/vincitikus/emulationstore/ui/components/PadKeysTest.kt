package com.vincitikus.emulationstore.ui.components

import android.view.KeyEvent
import com.vincitikus.emulationstore.data.settings.ControllerStyle
import org.junit.Assert.assertEquals
import org.junit.Test

/** Which key does what, for each controller layout. Android reports buttons by position. */
class PadKeysTest {
    private val confirm = PadAction.Key(KeyEvent.KEYCODE_DPAD_CENTER)
    private val back = PadAction.Key(KeyEvent.KEYCODE_BACK)

    @Test fun xboxAndPlayStationUseThePositionsAndroidReports() {
        for (style in listOf(ControllerStyle.Xbox, ControllerStyle.PlayStation)) {
            assertEquals(confirm, PadKeys.actionFor(KeyEvent.KEYCODE_BUTTON_A, style))
            assertEquals(back, PadKeys.actionFor(KeyEvent.KEYCODE_BUTTON_B, style))
            assertEquals(PadAction.Press(PadButton.X), PadKeys.actionFor(KeyEvent.KEYCODE_BUTTON_X, style))
            assertEquals(PadAction.Press(PadButton.Y), PadKeys.actionFor(KeyEvent.KEYCODE_BUTTON_Y, style))
        }
    }

    @Test fun nintendoFollowsThePrintedLetters() {
        val style = ControllerStyle.Nintendo
        // The button printed A sits where Android reports B, and the other way round.
        assertEquals(confirm, PadKeys.actionFor(KeyEvent.KEYCODE_BUTTON_B, style))
        assertEquals(back, PadKeys.actionFor(KeyEvent.KEYCODE_BUTTON_A, style))
        assertEquals(PadAction.Press(PadButton.X), PadKeys.actionFor(KeyEvent.KEYCODE_BUTTON_Y, style))
        assertEquals(PadAction.Press(PadButton.Y), PadKeys.actionFor(KeyEvent.KEYCODE_BUTTON_X, style))
    }

    @Test fun shouldersTriggersAndMenuButtonsAreTheSameInEveryLayout() {
        for (style in ControllerStyle.entries) {
            assertEquals(PadAction.Press(PadButton.L1), PadKeys.actionFor(KeyEvent.KEYCODE_BUTTON_L1, style))
            assertEquals(PadAction.Press(PadButton.R1), PadKeys.actionFor(KeyEvent.KEYCODE_BUTTON_R1, style))
            assertEquals(PadAction.Press(PadButton.L2), PadKeys.actionFor(KeyEvent.KEYCODE_BUTTON_L2, style))
            assertEquals(PadAction.Press(PadButton.R2), PadKeys.actionFor(KeyEvent.KEYCODE_BUTTON_R2, style))
            assertEquals(PadAction.Press(PadButton.Start), PadKeys.actionFor(KeyEvent.KEYCODE_BUTTON_START, style))
            assertEquals(PadAction.Press(PadButton.Start), PadKeys.actionFor(KeyEvent.KEYCODE_MENU, style))
            assertEquals(PadAction.Press(PadButton.Select), PadKeys.actionFor(KeyEvent.KEYCODE_BUTTON_SELECT, style))
        }
    }

    @Test fun otherKeysAreLeftAlone() {
        val plain = listOf(
            KeyEvent.KEYCODE_A, KeyEvent.KEYCODE_B, KeyEvent.KEYCODE_X, KeyEvent.KEYCODE_Y, KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_DEL, KeyEvent.KEYCODE_SPACE, KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ESCAPE, KeyEvent.KEYCODE_TAB,
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_DPAD_CENTER,
        )
        for (style in ControllerStyle.entries) for (key in plain) {
            assertEquals(PadAction.Key(key), PadKeys.actionFor(key, style))
        }
    }

    /** A handheld that already sends A and B by their Nintendo positions: the right button arrives as BUTTON_A. */
    @Test fun chosenLayoutDecidesWhichButtonConfirmsWhateverTheDeviceSends() {
        val confirm = PadAction.Key(KeyEvent.KEYCODE_DPAD_CENTER)
        val back = PadAction.Key(KeyEvent.KEYCODE_BACK)
        // Nintendo layout on such a device: the right button (sent as A) confirms, nothing is swapped twice.
        assertEquals(confirm, PadKeys.actionFor(KeyEvent.KEYCODE_BUTTON_A, ControllerStyle.Nintendo, deviceSwapped = true))
        assertEquals(back, PadKeys.actionFor(KeyEvent.KEYCODE_BUTTON_B, ControllerStyle.Nintendo, deviceSwapped = true))
        assertEquals(PadAction.Press(PadButton.X), PadKeys.actionFor(KeyEvent.KEYCODE_BUTTON_X, ControllerStyle.Nintendo, deviceSwapped = true))
        // Xbox and PlayStation layouts there: the bottom button (sent as B) confirms.
        for (style in listOf(ControllerStyle.Xbox, ControllerStyle.PlayStation)) {
            assertEquals(confirm, PadKeys.actionFor(KeyEvent.KEYCODE_BUTTON_B, style, deviceSwapped = true))
            assertEquals(back, PadKeys.actionFor(KeyEvent.KEYCODE_BUTTON_A, style, deviceSwapped = true))
            assertEquals(PadAction.Press(PadButton.X), PadKeys.actionFor(KeyEvent.KEYCODE_BUTTON_Y, style, deviceSwapped = true))
        }
    }

    @Test fun onlyTheOdinModeSeenOnTheDeviceCountsAsSwapped() {
        assertEquals(true, DeviceButtons.swapped(abxyMode = 1, flipLayout = 0))
        assertEquals(true, DeviceButtons.swapped(abxyMode = 1, flipLayout = null))
        assertEquals(false, DeviceButtons.swapped(abxyMode = 0, flipLayout = 0))
        assertEquals(false, DeviceButtons.swapped(abxyMode = 1, flipLayout = 1))
        assertEquals(false, DeviceButtons.swapped(abxyMode = null, flipLayout = null))
    }
}
