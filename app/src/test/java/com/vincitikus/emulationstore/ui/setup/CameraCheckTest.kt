package com.vincitikus.emulationstore.ui.setup

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CameraCheckTest {
    @Test fun aDeclaredAndListedCameraIsUsable() = assertTrue(cameraUsable(true, listOf("0")))

    @Test fun aDeclaredCameraThatIsNotListedIsNotUsable() {
        assertFalse(cameraUsable(true, emptyList()))
        assertFalse(cameraUsable(true, null))
        assertFalse(cameraUsable(true, listOf("", " ")))
    }

    @Test fun aListedCameraOnADeviceThatDeclaresNoneIsNotUsable() = assertFalse(cameraUsable(false, listOf("0", "1")))

    @Test fun noCameraAtAllIsNotUsable() = assertFalse(cameraUsable(false, null))
}
