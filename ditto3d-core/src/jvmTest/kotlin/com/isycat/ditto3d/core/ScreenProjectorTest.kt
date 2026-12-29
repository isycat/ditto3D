package com.isycat.ditto3d.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ScreenProjectorTest {
    @Test
    fun matchesProjectToPixelForFrontAndBehindPoints() {
        val camera = OrbitCamera(target = Vec3(0f, 0.5f, 0f), distance = 6f)
        val projector = assertNotNull(camera.projector(VIEW_W, VIEW_H))
        val samples = listOf(
            Vec3.ZERO,
            Vec3(1f, 0.5f, -0.5f),
            Vec3(-2f, 1.25f, 0.75f),
            camera.eye - camera.forward() * BEHIND_DIST,
        )
        for (pt in samples) {
            val expected = camera.projectToPixel(pt, VIEW_W, VIEW_H)
            val actual = projector.project(pt.x, pt.y, pt.z)
            if (expected == null) {
                assertFalse(actual.isValid)
            } else {
                assertTrue(actual.isValid)
                assertEquals(expected.first, actual.x)
                assertEquals(expected.second, actual.y)
            }
        }
        assertNull(camera.projector(0, VIEW_H))
        assertNull(camera.projector(VIEW_W, 0))
    }

    private companion object {
        const val VIEW_W = 1280
        const val VIEW_H = 720
        const val BEHIND_DIST = 4f
    }
}
