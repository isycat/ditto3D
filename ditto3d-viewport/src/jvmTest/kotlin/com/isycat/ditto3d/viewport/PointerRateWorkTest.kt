package com.isycat.ditto3d.viewport

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Verifies pointer-rate invariance (500 Hz == 40,000 Hz) and enforces that raw Compose
 * pointerInput APIs stay confined to `PointerSteps.kt`.
 */
class PointerRateWorkTest {
    @Test
    fun motionAt500HzAnd40kHzProducesIdenticalFrameWorkAndDelta() {
        val (frames500, totalDx500) = simulateMotion(reportsPerSecond = 500, frames = 60, totalPixels = 600f)
        val (frames40k, totalDx40k) = simulateMotion(reportsPerSecond = 40_000, frames = 60, totalPixels = 600f)

        assertEquals(60, frames500)
        assertEquals(frames500, frames40k)
        assertTrue(kotlin.math.abs(totalDx500 - 600f) < 0.05f)
        assertTrue(kotlin.math.abs(totalDx40k - 600f) < 0.5f)
    }

    @Test
    fun pointerInputRuleConfinesRawPointerApisToPointerSteps() {
        val root = findRepoRoot()
        val forbidden = listOf("pointerInput(", "onPointerEvent(", "awaitPointerEvent(")
        val offenders = mutableListOf<String>()

        root.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .filter { "src" in it.path && "test" !in it.path.lowercase() }
            .filter { it.name != "PointerSteps.kt" }
            .forEach { file ->
                val text = file.readText()
                forbidden.forEach { token ->
                    if (token in text) offenders += "${file.relativeTo(root)}: contains $token"
                }
            }

        assertTrue(offenders.isEmpty(), "Raw pointer APIs found outside PointerSteps.kt:\n${offenders.joinToString("\n")}")
    }

    private fun simulateMotion(reportsPerSecond: Int, frames: Int, totalPixels: Float): Pair<Int, Float> {
        val coalescer = PerFrameCoalescer()
        val reportsPerFrame = (reportsPerSecond / frames).coerceAtLeast(1)
        val dxPerReport = totalPixels / (frames * reportsPerFrame)
        var deliveredFrames = 0
        var sumDx = 0f
        var x = 0f

        repeat(frames) {
            repeat(reportsPerFrame) {
                x += dxPerReport
                coalescer.recordMove(x = x, y = 100f, dx = dxPerReport, dy = 0f, buttons = PointerSteps.MIDDLE)
            }
            val step = coalescer.flushFrame()
            if (step != null) {
                deliveredFrames += 1
                sumDx += step.deltaX
            }
        }
        return deliveredFrames to sumDx
    }

    private fun findRepoRoot(): File {
        var dir = File(System.getProperty("user.dir")).absoluteFile
        while (dir.parentFile != null && !File(dir, "settings.gradle.kts").isFile) {
            dir = dir.parentFile
        }
        return dir
    }
}
