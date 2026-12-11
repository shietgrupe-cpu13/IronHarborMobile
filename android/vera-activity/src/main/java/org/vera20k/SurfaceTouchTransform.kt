package org.vera20k

import android.view.MotionEvent

data class TargetSurfaceSize(
    val width: Int,
    val height: Int,
    val isScaled: Boolean,
)

/**
 * Single authoritative transform between Android window/view touch coordinates
 * and fixed-size surface buffer coordinates (`holder.setFixedSize`).
 */
object SurfaceTouchTransform {
    const val MIN_CUSTOM_WIDTH = 640
    const val MIN_CUSTOM_HEIGHT = 360

    @JvmStatic
    fun resolveTargetSize(
        viewWidth: Int,
        viewHeight: Int,
        scalePercent: Int,
        customWidth: Int,
        customHeight: Int,
    ): TargetSurfaceSize? {
        if (viewWidth <= 0 || viewHeight <= 0) return null
        val useCustom = scalePercent == 0 &&
            customWidth >= MIN_CUSTOM_WIDTH &&
            customHeight >= MIN_CUSTOM_HEIGHT
        val usePercent = scalePercent in 40..99
        if (!useCustom && !usePercent) {
            return TargetSurfaceSize(viewWidth, viewHeight, isScaled = false)
        }
        val rawW: Int
        val rawH: Int
        if (useCustom) {
            rawW = (customWidth.coerceIn(MIN_CUSTOM_WIDTH, viewWidth.coerceAtLeast(MIN_CUSTOM_WIDTH)) and 1.inv())
                .coerceAtLeast(MIN_CUSTOM_WIDTH)
            rawH = (customHeight.coerceIn(MIN_CUSTOM_HEIGHT, viewHeight.coerceAtLeast(MIN_CUSTOM_HEIGHT)) and 1.inv())
                .coerceAtLeast(MIN_CUSTOM_HEIGHT)
        } else {
            rawW = ((viewWidth * scalePercent / 100.0).toInt() and 1.inv())
                .coerceAtLeast(MIN_CUSTOM_WIDTH)
                .coerceAtMost(viewWidth)
            rawH = ((viewHeight * scalePercent / 100.0).toInt() and 1.inv())
                .coerceAtLeast(MIN_CUSTOM_HEIGHT)
                .coerceAtMost(viewHeight)
        }
        val targetW = rawW.coerceAtMost(viewWidth)
        val targetH = rawH.coerceAtMost(viewHeight)
        return TargetSurfaceSize(
            width = targetW,
            height = targetH,
            isScaled = targetW != viewWidth || targetH != viewHeight,
        )
    }

    @JvmStatic
    fun mapCoordinateX(
        x: Float,
        viewLeft: Float,
        viewWidth: Int,
        targetWidth: Int,
    ): Float {
        if (viewWidth <= 0 || targetWidth <= 0) return x
        if (targetWidth == viewWidth && viewLeft == 0f) return x
        return (x - viewLeft) * (targetWidth.toFloat() / viewWidth.toFloat())
    }

    @JvmStatic
    fun mapCoordinateY(
        y: Float,
        viewTop: Float,
        viewHeight: Int,
        targetHeight: Int,
    ): Float {
        if (viewHeight <= 0 || targetHeight <= 0) return y
        if (targetHeight == viewHeight && viewTop == 0f) return y
        return (y - viewTop) * (targetHeight.toFloat() / viewHeight.toFloat())
    }

    @JvmStatic
    fun scaleMotionEvent(
        event: MotionEvent,
        viewLeft: Float,
        viewTop: Float,
        viewWidth: Int,
        viewHeight: Int,
        targetWidth: Int,
        targetHeight: Int,
    ): MotionEvent? {
        if (viewWidth <= 0 || viewHeight <= 0 || targetWidth <= 0 || targetHeight <= 0) {
            return null
        }
        if (targetWidth == viewWidth && targetHeight == viewHeight && viewLeft == 0f && viewTop == 0f) {
            return null
        }
        val sx = targetWidth.toFloat() / viewWidth.toFloat()
        val sy = targetHeight.toFloat() / viewHeight.toFloat()
        val count = event.pointerCount
        val props = Array(count) { i ->
            MotionEvent.PointerProperties().also { event.getPointerProperties(i, it) }
        }
        val coords = Array(count) { i ->
            MotionEvent.PointerCoords().also {
                event.getPointerCoords(i, it)
                it.x = (it.x - viewLeft) * sx
                it.y = (it.y - viewTop) * sy
            }
        }
        return MotionEvent.obtain(
            event.downTime,
            event.eventTime,
            event.action,
            count,
            props,
            coords,
            event.metaState,
            event.buttonState,
            event.xPrecision * sx,
            event.yPrecision * sy,
            event.deviceId,
            event.edgeFlags,
            event.source,
            event.flags,
        )
    }
}
