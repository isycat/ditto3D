package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.BoundingBox
import com.isycat.ditto3d.core.BrushPreferencesState
import com.isycat.ditto3d.core.JvmSceneActor
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.kernel.BrushDabParams
import com.isycat.ditto3d.kernel.BrushKind
import com.isycat.ditto3d.kernel.DabPoint
import com.isycat.ditto3d.kernel.FalloffCurve
import com.isycat.ditto3d.kernel.MeshMode
import kotlinx.coroutines.runBlocking
import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SculptUxTest {

    @Test
    fun brushPreferencesStateDefaultsAndRetainsSculptDynamics() {
        val defaults = BrushPreferencesState()
        assertEquals(0f, defaults.sizeJitter)
        assertEquals(0f, defaults.strengthJitter)
        assertEquals(0f, defaults.scatter)

        val configured = defaults.copy(sizeJitter = 0.45f, strengthJitter = 0.35f, scatter = 0.6f)
        assertEquals(0.45f, configured.sizeJitter)
        assertEquals(0.35f, configured.strengthJitter)
        assertEquals(0.6f, configured.scatter)
    }

    @Test
    fun sculptDynamicsIdentityWhenAllDynamicsZero() {
        val pos = Vec3(1.25f, -0.5f, 0.75f)
        val normal = Vec3(0.2f, 0.9f, -0.3f).normalized()
        val prefs = BrushPreferencesState(sizeJitter = 0f, strengthJitter = 0f, scatter = 0f)

        val result = applySculptBrushDynamics(
            SculptDabInput(pos = pos, normal = normal, radius = 0.8f, strength = 0.65f, dabIndex = 42L),
            prefs,
        )

        assertEquals(pos, result.pos)
        assertEquals(0.8f, result.radius)
        assertEquals(0.65f, result.strength)
    }

    @Test
    fun sculptDynamicsJitterAndTangentPlaneScatterAreDeterministicAndBounded() {
        val basePos = Vec3(2.0f, 1.5f, -3.0f)
        val normals = listOf(
            Vec3.UNIT_Y,
            Vec3.UNIT_X,
            Vec3(1f, 2f, -1.5f).normalized(),
        )
        val radius = 1.2f
        val strength = 0.8f
        val prefs = BrushPreferencesState(sizeJitter = 0.7f, strengthJitter = 0.6f, scatter = 0.85f)

        for (normal in normals) {
            val first = applySculptBrushDynamics(SculptDabInput(basePos, normal, radius, strength, dabIndex = 7L), prefs)
            val repeat = applySculptBrushDynamics(SculptDabInput(basePos, normal, radius, strength, dabIndex = 7L), prefs)
            assertEquals(first, repeat, "Dynamics must be deterministic for identical inputs and dabIndex")

            val radii = mutableSetOf<Float>()
            val strengths = mutableSetOf<Float>()
            val positions = mutableSetOf<Vec3>()
            val maxScatterDist = radius * prefs.scatter + 1e-4f

            for (i in 0L until 32L) {
                val dyn = applySculptBrushDynamics(SculptDabInput(basePos, normal, radius, strength, dabIndex = i), prefs)
                assertTrue(dyn.radius in MIN_BRUSH_RADIUS..radius, "Jittered radius out of bounds: ${dyn.radius}")
                assertTrue(dyn.strength in MIN_BRUSH_STRENGTH..strength, "Jittered strength out of bounds: ${dyn.strength}")

                val offset = dyn.pos - basePos
                val normalComponent = abs(offset.dot(normal))
                assertTrue(normalComponent < 1e-4f, "Scatter must lie in surface tangent plane, got normal delta $normalComponent")
                assertTrue(offset.length() <= maxScatterDist, "Scatter exceeded radius*scatter: ${offset.length()} > $maxScatterDist")

                radii.add(dyn.radius)
                strengths.add(dyn.strength)
                positions.add(dyn.pos)
            }

            assertTrue(radii.size > 10, "Expected varied radii across dabs")
            assertTrue(strengths.size > 10, "Expected varied strengths across dabs")
            assertTrue(positions.size > 10, "Expected varied tangent scatter positions across dabs")
        }
    }

    @Test
    fun onlySmallBrushesRefineToTheFinestEdges() {
        assertEquals(MIN_DYNTOPO_EDGE_M, dynamicDetailEdge(MIN_DYNTOPO_EDGE_M, radius = 0.001f))
        assertEquals(0.0005f, dynamicDetailEdge(MIN_DYNTOPO_EDGE_M, radius = 0.35f), 1e-6f)
        assertEquals(0.08f, dynamicDetailEdge(0.08f, radius = 0.35f))
    }

    @Test
    fun dynamicMaxSculptRadiusScalesWithObjectBoundsDiameter() {
        assertEquals(DEFAULT_MAX_SCULPT_RADIUS, maxSculptRadiusForBounds(null))
        assertEquals(DEFAULT_MAX_SCULPT_RADIUS, maxSculptRadiusForBounds(BoundingBox(Vec3.ZERO, Vec3.ZERO)))

        val tinyMesh = BoundingBox(Vec3(-0.2f, -0.2f, -0.2f), Vec3(0.2f, 0.2f, 0.2f))
        assertEquals(DEFAULT_MAX_SCULPT_RADIUS, maxSculptRadiusForBounds(tinyMesh))

        val unitBounds = BoundingBox.UNIT
        val unitExpected = sqrt(12.0).toFloat() * SCULPT_RADIUS_DIAMETER_SCALE
        assertTrue(abs(maxSculptRadiusForBounds(unitBounds) - unitExpected) < 1e-3f)

        // Large imported mesh (e.g. an anglerfish scaled in millimeters/centimeters).
        val largeMesh = BoundingBox(Vec3(-120f, -60f, -80f), Vec3(120f, 60f, 80f))
        val largeDiameter = largeMesh.size.length()
        val largeMax = maxSculptRadiusForBounds(largeMesh)
        assertTrue(largeMax > 500f, "Expected large model max sculpt radius > 500, got $largeMax")
        assertTrue(abs(largeMax - largeDiameter * SCULPT_RADIUS_DIAMETER_SCALE) < 1e-2f)
    }

    @Test
    fun sculptDabWithDynamicsDeformsLiveMeshCleanly() = runBlocking {
        val actor = JvmSceneActor()
        try {
            val meshId = actor.icosphere(radius = 1.0f, subdivisions = 2)
            actor.runOnKernel { scene -> scene.setMode(meshId, MeshMode.Sculpt) }
            val beforeMaxY = actor.objectInfo(meshId, "Sphere").bounds.max.y

            val prefs = BrushPreferencesState(
                radius = 0.65f,
                strength = 0.6f,
                sizeJitter = 0.35f,
                strengthJitter = 0.25f,
                scatter = 0.4f,
            )
            val dyn = applySculptBrushDynamics(
                SculptDabInput(
                    pos = Vec3(0f, beforeMaxY, 0f),
                    normal = Vec3.UNIT_Y,
                    radius = prefs.radius,
                    strength = prefs.strength,
                    dabIndex = 1L,
                ),
                prefs,
            )
            val dabPoint = DabPoint(dyn.pos.x, dyn.pos.y, dyn.pos.z, 0f, 1f, 0f)
            val params = BrushDabParams(
                kind = BrushKind.Draw,
                falloff = FalloffCurve.Smooth,
                radius = dyn.radius,
                strength = dyn.strength,
                invert = false,
                symmetryMask = 0,
                secondary = 0f,
            )
            actor.runOnKernel { scene ->
                scene.sculpt.beginStroke(meshId, BrushKind.Draw, dabPoint.cx, dabPoint.cy, dabPoint.cz)
                scene.sculpt.dab(meshId, dabPoint, params)
                scene.sculpt.endStroke(meshId)
            }

            val afterMaxY = actor.objectInfo(meshId, "Cube").bounds.max.y
            assertTrue(
                afterMaxY > beforeMaxY + 1e-4f,
                "Expected sculpt dab with dynamics to raise top surface ($beforeMaxY -> $afterMaxY)",
            )
        } finally {
            actor.close()
        }
    }
}
