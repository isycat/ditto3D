package com.isycat.ditto3d.viewport

import com.isycat.ditto3d.core.OrbitCamera
import com.isycat.ditto3d.core.ProjectionMode
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.core.squareFacing
import com.isycat.ditto3d.core.turnedTo
import com.isycat.ditto3d.core.zoomToward
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Enforces dittoCAD's pointer-input gateway rule across all modules and verifies
 * `PerspectiveWithOrthoFaces`, `orbitAbout`, and `zoomToward` camera behavior.
 */
class PointerInputRuleTest {
    private val forbidden = listOf("pointerInput(", "onPointerEvent(", "awaitPointerEvent(")
    private val allowedFiles = setOf("PointerSteps.kt")

    @Test
    fun noRawPointerInputOutsideInputGateway() {
        val root = findRepoRoot()
        val modules = listOf("ditto3d-viewport", "ditto3d-editor", "dittomat-editor", "ditto3d-program")
        val violations = modules.flatMap { scanModule(root, it) }
        assertTrue(violations.isEmpty(), "Raw pointer handlers found outside PointerSteps.kt:\n${violations.joinToString("\n")}")
    }

    private fun scanModule(root: File, module: String): List<String> {
        val srcDir = File(root, "$module/src")
        if (!srcDir.isDirectory) return emptyList()
        return srcDir.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .filter { "Test" !in it.name && it.name !in allowedFiles }
            .flatMap { file ->
                val text = file.readText()
                forbidden.filter { it in text }.map { token -> "${file.relativeTo(root)} contains $token" }
            }
            .toList()
    }

    @Test
    fun perspectiveWithOrthoFacesSwitchesToOrthoOnlyWhenFaceOn() {
        val iso = OrbitCamera(projection = ProjectionMode.PerspectiveWithOrthoFaces)
        assertFalse(iso.isOrthographic)

        val front = iso.turnedTo(Vec3.UNIT_Z, right = Vec3.UNIT_X)
        assertTrue(front.isOrthographic)

        val orbited = front.orbit(0.25f, 0.1f)
        assertFalse(orbited.isOrthographic)

        val corner = iso.turnedTo(Vec3(1f, 1f, 1f), right = Vec3(1f, 0f, -1f))
        assertFalse(corner.isOrthographic)

        val top = iso.turnedTo(Vec3.UNIT_Y, right = Vec3.UNIT_Z)
        assertTrue(top.isOrthographic)
        assertEquals(Vec3.UNIT_Y, top.squareFacing())
        assertTrue((top.right() - Vec3.UNIT_Z).length() < 1e-5f)
    }

    @Test
    fun zoomTowardMovesTargetTowardPointerRay() {
        val cam = OrbitCamera(target = Vec3.ZERO, distance = 6f, projection = ProjectionMode.Perspective)
        val zoomed = cam.zoomToward(factor = 0.5f, normX = 0.75f, normY = 0.5f, aspect = 1.6f)
        assertTrue(zoomed.distance < cam.distance)
        assertTrue((zoomed.target - cam.target).length() > 0.1f)
    }

    private fun findRepoRoot(): File {
        var dir = File(System.getProperty("user.dir")).absoluteFile
        while (dir.parentFile != null && !File(dir, "settings.gradle.kts").isFile) {
            dir = dir.parentFile
        }
        return dir
    }
}
