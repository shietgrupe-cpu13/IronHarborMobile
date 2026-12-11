package org.vera20k

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HudHardwarePointerCaptureTest {
    @Test
    fun hudPressKeepsMoveAndReleaseWithTheHud() {
        val capture = HudHardwarePointerCapture()
        capture.begin(deviceId = 3, pointerId = 7)

        assertTrue(capture.owns(3, 7))
        assertFalse(capture.owns(3, 8))
        assertFalse(capture.owns(4, 7))

        capture.finish(deviceId = 3)
        assertFalse(capture.ownsDevice(3))
    }

    @Test
    fun cancelAndLifecycleResetReleasePointerOwnership() {
        val capture = HudHardwarePointerCapture()
        capture.begin(deviceId = 3, pointerId = 7)
        capture.finish(deviceId = 3) // ACTION_CANCEL releases the complete Android event stream.
        assertFalse(capture.ownsDevice(3))

        capture.begin(deviceId = 3, pointerId = 9)
        capture.reset() // Activity pause/destroy.
        assertFalse(capture.ownsDevice(3))
    }
}
