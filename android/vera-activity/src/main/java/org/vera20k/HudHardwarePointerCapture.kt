package org.vera20k

/** Keeps a hardware pointer's complete event stream with the HUD that accepted its down event. */
internal class HudHardwarePointerCapture {
    private var deviceId: Int? = null
    private var pointerId: Int? = null

    val activePointerId: Int?
        get() = pointerId

    fun begin(deviceId: Int, pointerId: Int) {
        this.deviceId = deviceId
        this.pointerId = pointerId
    }

    fun ownsDevice(deviceId: Int): Boolean = this.deviceId == deviceId && pointerId != null

    fun owns(deviceId: Int, pointerId: Int): Boolean =
        this.deviceId == deviceId && this.pointerId == pointerId

    fun finish(deviceId: Int) {
        if (ownsDevice(deviceId)) reset()
    }

    fun reset() {
        deviceId = null
        pointerId = null
    }
}
