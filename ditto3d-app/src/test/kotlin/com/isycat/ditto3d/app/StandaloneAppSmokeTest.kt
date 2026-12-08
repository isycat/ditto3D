package com.isycat.ditto3d.app

import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class StandaloneAppSmokeTest {
    @Test
    fun programConfigAndHeadlessSmokePass() {
        val program = buildDitto3dProgram()
        assertEquals("ditto3d", program.id)
        assertEquals("ditto3D", program.name)

        val smokeOut = HeadlessCli.runSmoke()
        assertTrue(smokeOut.startsWith("DITTO3D SMOKE OK"))
    }

    @Test
    fun headlessCaptureProducesValidPng() {
        val tmpPng = Files.createTempFile("ditto3d-app-capture-", ".png")
        try {
            val report = HeadlessCli.runCapture(
                HeadlessCliOptions(
                    captureFile = tmpPng,
                    width = 320,
                    height = 240,
                ),
            )
            assertTrue(report.vertexCount >= 8)
            assertTrue(report.triangleCount >= 12)
            assertTrue(Files.size(tmpPng) > 512L)
        } finally {
            Files.deleteIfExists(tmpPng)
        }
    }
}
