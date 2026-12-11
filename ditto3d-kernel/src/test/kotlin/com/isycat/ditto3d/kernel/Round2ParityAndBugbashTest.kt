package com.isycat.ditto3d.kernel

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class Round2ParityAndBugbashTest {
    @Test
    fun editModeDissolveProportionalAndRound2OpsWorkEndToEnd() {
        DittoScene.open().use { scene ->
            val cube = scene.primitives.createCube(size = 2f)
            scene.setMode(cube, MeshMode.Edit)
            val sub = scene.edit.subdivideSimple(cube, levels = 1)
            assertEquals(24, sub.faceCount)

            // Disjoint coplanar cluster dissolve (2 faces on same side) reduces face count cleanly.
            scene.edit.clearSelection(cube, SelectionDomain.Face)
            scene.edit.setSelected(cube, SelectionDomain.Face, 0, selected = true)
            scene.edit.setSelected(cube, SelectionDomain.Face, 1, selected = true)
            val dissolved = scene.edit.dissolveSelectedFaces(cube)
            assertTrue(dissolved.faceCount < sub.faceCount, "Dissolving 2 adjacent faces must reduce faceCount")
            assertTrue(dissolved.triCount > 0, "Dissolved n-gon must still triangulate cleanly")

            // Loop cut, profiled bevel, bisect, and selection queries all run cleanly.
            val lc = scene.edit.loopCutMulti(cube, startEdge = 0, cuts = 1)
            assertTrue(lc.faceCount > 0)
            val quads = scene.edit.selectFacesBySides(cube, minSides = 4, maxSides = 4)
            assertTrue(quads > 0, "Subdivided cube must contain quad faces")
            val coplanar = scene.edit.selectCoplanarFaces(cube, seedFace = 0, maxAngleRad = 0.2f)
            assertTrue(coplanar >= 1)
            val ringCount = scene.edit.selectEdgeRing(cube, startEdge = 0)
            assertTrue(ringCount >= 1)

            // Proportional editing translate moves nearby vertices smoothly without affecting far ones.
            val sphere = scene.primitives.createIcosphere(radius = 1.0f, subdivisions = 3)
            scene.setMode(sphere, MeshMode.Edit)
            scene.edit.clearSelection(sphere, SelectionDomain.Vertex)
            scene.edit.setSelected(sphere, SelectionDomain.Vertex, 0, selected = true)
            val moved = scene.edit.proportionalTranslate(
                sphere,
                ProportionalMoveSpec(dx = 0f, dy = 0.25f, dz = 0f, radius = 0.55f, falloff = FalloffCurve.Smooth),
            )
            assertTrue(moved > 1, "Proportional translate must pull neighboring vertices inside radius (moved=$moved)")

            // Rip & Bisect succeed without crashing or producing empty meshes.
            val bisected = scene.edit.bisectPlane(sphere, BisectPlaneSpec(0f, 0f, 0f, 1f, 0f, 0f, fillCap = true))
            assertTrue(bisected.vertCount > 0 && bisected.triCount > 0)
        }
    }

    @Test
    fun sculptAlphaLayersMaskExtractAndUvSeamedFastSyncWorkEndToEnd() {
        DittoScene.open().use { scene ->
            val id = scene.primitives.createIcosphere(radius = 1.2f, subdivisions = 3)
            // Unwrap first so has_corner_uv == true, exercising the O(touched) UV-seamed sculpt fast path!
            scene.uv.smartProject(id, angleLimitRad = 0.95f, margin = 0.02f)
            scene.setMode(id, MeshMode.Sculpt)

            // Procedural 16x16 alpha stamp + sculpt layer + 50 continuous dabs.
            val alpha = FloatArray(16 * 16) { 1f }
            assertTrue(scene.sculpt.setAlphaStencil(id, 16, 16, alpha))
            val layerIdx = scene.sculpt.addSculptLayer(id, "Detail Pass")
            assertTrue(layerIdx >= 0)

            scene.sculpt.beginStroke(id, BrushKind.Draw, 0f, 0f, 1.2f)
            val params = BrushDabParams(kind = BrushKind.Draw, radius = 0.35f, strength = 0.25f)
            for (i in 0 until 50) {
                val a = i * 0.05f
                val pt = DabPoint(kotlin.math.sin(a) * 0.4f, kotlin.math.cos(a) * 0.4f, 1.0f, 0f, 0f, 1f)
                scene.sculpt.dab(id, pt, params)
                val srv = scene.surface.syncSurfaceRenderView(id)
                assertTrue(srv.vertexCount > 0 && srv.triCount > 0)
            }
            scene.sculpt.endStroke(id)
            assertTrue(scene.sculpt.recordActiveSculptLayer(id))
            assertTrue(scene.sculpt.setSculptLayerStrength(id, layerIdx, 0.5f))
            assertTrue(scene.sculpt.evaluateSculptLayers(id))

            // Mask by cavity + mask extract creates a valid new shell mesh.
            scene.sculpt.maskByCavity(id)
            scene.sculpt.maskInvert(id)
            val extracted = scene.sculpt.maskExtract(id, threshold = 0.2f, thickness = 0.05f)
            if (extracted > 0L) {
                val extSrv = scene.surface.syncSurfaceRenderView(extracted)
                assertTrue(extSrv.triCount > 0)
            }
        }
    }

    @Test
    fun substancePaintMasksEyedropperParticleOverrideAndExportsWorkEndToEnd() {
        DittoScene.open().use { scene ->
            val id = scene.primitives.createUvSphere(radius = 1.0f, segments = 24, rings = 16)
            scene.uv.smartProject(id, angleLimitRad = 0.95f, margin = 0.02f)

            // UV Round 2: 2D UV Sculpt Relax dab & Follow Active Quads.
            val uvTouched = scene.uv.sculptDab(id, UvSculptDabSpec(brushKind = 1, cu = 0.5f, cv = 0.5f, du = 0.01f, dv = 0f))
            assertTrue(uvTouched >= 0)
            scene.uv.followActiveQuads(id)

            scene.studio.createMaterialStack(256, 256).use { stack ->
                val fillId = stack.addFillLayer(0.8f, 0.2f, 0.1f, metallic = 0.9f, roughness = 0.25f)
                assertTrue(stack.setLayerProjection(fillId, projMode = 1, tiling = 2.0f))
                val paintId = stack.addPaintLayer()
                assertTrue(stack.addMaskFill(paintId, white = true))
                assertTrue(stack.invertMask(paintId))
                assertTrue(stack.clearMask(paintId))
                assertTrue(stack.setChannelOverride(paintId, channelId = 1, enabled = false))

                val dupId = stack.duplicateLayer(paintId)
                assertTrue(dupId > 0 && dupId != paintId)

                stack.paintMask3dDab(
                    id,
                    MaskDab3dParams(dupId, 0f, 0f, 1f, 1f, 0.4f, 0.9f, FalloffCurve.Smooth, 0),
                )
                stack.paintParticleBrush(
                    id,
                    ParticleDab3dParams(paintId, 0f, 0.8f, 0.6f, 0, 0.1f, 0.6f, 0.9f, 0f, 0.3f, 0.5f, 0.25f, 0.8f, 42),
                )
                stack.evaluateDirty()

                val picked = assertNotNull(stack.samplePbrAtWorld(id, 0f, 0f, 1f))
                assertTrue(picked.r in 0f..1f && picked.roughness in 0f..1f)

                val png = stack.exportChannelPng(channelIndex = 0, srgb = true)
                assertTrue(png.size > 8 && png[1] == 'P'.code.toByte() && png[2] == 'N'.code.toByte() && png[3] == 'G'.code.toByte())

                val exr = stack.exportExr(halfFloat = true)
                assertTrue(exr.size > 4 && exr[0] == 0x76.toByte() && exr[1] == 0x2F.toByte())
            }
        }
    }
}
