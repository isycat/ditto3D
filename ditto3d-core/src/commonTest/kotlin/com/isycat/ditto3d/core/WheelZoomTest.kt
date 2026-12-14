package com.isycat.ditto3d.core

import kotlin.test.Test
import kotlin.test.assertEquals

class WheelZoomTest {
    @Test
    fun mouseNotchKeepsDesktopCameraDistance() {
        val camera = OrbitCamera(distance = 10f)
        assertEquals(11.4f, camera.zoom(wheelZoomFactor(1f)).distance, TOLERANCE)
        assertEquals(8.8f, camera.zoom(wheelZoomFactor(-1f)).distance, TOLERANCE)
    }

    @Test
    fun trackpadDistanceIsIndependentOfFrameGrouping() {
        for (notch in listOf(-1f, 1f)) {
            val camera = OrbitCamera(distance = 10f)
            var gliding = camera
            repeat(20) { gliding = gliding.zoom(wheelZoomFactor(notch / 20)) }
            assertEquals(camera.zoom(wheelZoomFactor(notch)).distance, gliding.distance, TOLERANCE)
        }
    }

    private companion object {
        const val TOLERANCE = 0.0001f
    }
}
