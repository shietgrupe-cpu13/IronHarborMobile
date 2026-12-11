package org.vera20k

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SurfaceTouchTransformTest {

    @Test
    fun nativeResolutionIsUnscaled() {
        val size = SurfaceTouchTransform.resolveTargetSize(
            viewWidth = 2400,
            viewHeight = 1080,
            scalePercent = 100,
            customWidth = 0,
            customHeight = 0,
        )
        assertNotNull(size)
        assertEquals(2400, size!!.width)
        assertEquals(1080, size.height)
        assertFalse(size.isScaled)
    }

    @Test
    fun presetPercentScalesEvenlyAndRespectsMinimums() {
        val size = SurfaceTouchTransform.resolveTargetSize(
            viewWidth = 2400,
            viewHeight = 1080,
            scalePercent = 75,
            customWidth = 0,
            customHeight = 0,
        )
        assertNotNull(size)
        assertEquals(1800, size!!.width)
        assertEquals(810, size.height)
        assertTrue(size.isScaled)
    }

    @Test
    fun customResolutionClampsToViewAndAlignsEven() {
        val size = SurfaceTouchTransform.resolveTargetSize(
            viewWidth = 2400,
            viewHeight = 1080,
            scalePercent = 0,
            customWidth = 1281,
            customHeight = 721,
        )
        assertNotNull(size)
        assertEquals(1280, size!!.width)
        assertEquals(720, size.height)
        assertTrue(size.isScaled)
    }

    @Test
    fun coordinateMappingHandlesInsetsAndAspectScale() {
        val mappedX = SurfaceTouchTransform.mapCoordinateX(
            x = 1280f,
            viewLeft = 80f,
            viewWidth = 2400,
            targetWidth = 1200,
        )
        val mappedY = SurfaceTouchTransform.mapCoordinateY(
            y = 540f,
            viewTop = 0f,
            viewHeight = 1080,
            targetHeight = 540,
        )
        assertEquals(600f, mappedX, 0.01f)
        assertEquals(270f, mappedY, 0.01f)
    }
}
