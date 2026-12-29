package com.isycat.ditto3d.kernel

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class DittoSceneKernelTest {
    @Test
    fun createsCubeSyncsZeroCopyViewAndRaycasts() {
        DittoScene.open().use { scene ->
            assertEquals(1, scene.abiVersion())
            val cubeId = scene.primitives.createCube(2f)
            assertTrue(cubeId > 0L)
            assertEquals(1, scene.meshCount())

            val view = scene.views.syncRenderView(cubeId)
            assertTrue(view.vertexCount >= 8)
            assertTrue(view.triCount >= 12)
            assertEquals(view.vertexCount.toLong() * DittoMeshNative.MOONSHINE_VERTEX_BYTES, view.moonshineVertices.byteSize())

            val hit = scene.views.raycastScene(RayQuery(0f, 0f, 5f, 0f, 0f, -1f))
            assertNotNull(hit)
            assertEquals(cubeId, hit.meshId)
            assertTrue(hit.hit.t in 3.9f..4.1f)

            val overlay = scene.views.syncEditOverlay(cubeId)
            assertTrue(overlay.edgeCount >= 12)
            assertEquals(view.vertexCount, overlay.vertexCount)
        }
    }

    @Test
    fun sculptDabPublishesDirtyRangesAndRoundTripsGlb() {
        DittoScene.open().use { scene ->
            val gridId = scene.primitives.createSculptGrid(4f, 4f, 16, 16)
            scene.setMode(gridId, MeshMode.Sculpt)
            scene.views.syncRenderView(gridId)
            scene.views.clearGpuDirtyRanges(gridId)

            scene.sculpt.beginStroke(gridId, BrushKind.Draw, 0f, 0f, 0f)
            val dab = scene.sculpt.dab(
                meshId = gridId,
                point = DabPoint(cx = 0f, cy = 0f, cz = 0f, nx = 0f, ny = 1f, nz = 0f),
                params = BrushDabParams(kind = BrushKind.Draw, radius = 0.8f, strength = 0.4f),
            )
            scene.sculpt.endStroke(gridId)
            assertTrue(dab.modifiedVertices > 0)

            val afterDab = scene.views.syncRenderView(gridId)
            var dirtySliceBytes = 0L
            afterDab.forEachDirtyVertexSlice { _, seg -> dirtySliceBytes += seg.byteSize() }
            assertTrue(dirtySliceBytes > 0L)
            assertTrue(scene.history.seek(gridId, scene.history.position(gridId) - 1))

            val glb = scene.interchange.exportGlb(gridId)
            assertTrue(glb.size > 128)
            val reimportedId = scene.interchange.importBytes("glb", glb)
            assertTrue(reimportedId > 0L)
            val reView = scene.views.syncRenderView(reimportedId)
            assertEquals(afterDab.triCount, reView.triCount)
        }
    }

    @Test
    fun surfaceViewUvOverlayAuditAndD3dRoundTrip() {
        DittoScene.open().use { scene ->
            val cubeId = scene.primitives.createCube(2f)
            assertTrue(scene.surface.setMeshName(cubeId, "HeroCube"))
            assertEquals("HeroCube", scene.surface.meshName(cubeId))

            val srv = scene.surface.syncSurfaceRenderView(cubeId)
            assertTrue(srv.vertexCount >= 8)
            assertTrue(srv.triCount >= 12)
            assertTrue(srv.boundsMin[0] < 0f && srv.boundsMax[0] > 0f)

            scene.uv.smartProject(cubeId)
            val uv = scene.surface.syncUvOverlay(cubeId)
            assertTrue(uv.edgeCount >= 12)

            val stats = scene.surface.auditStats(cubeId)
            assertTrue(stats.isWatertight)
            assertTrue(stats.surfaceArea > 20f)

            val d3dBytes = scene.interchange.exportProject(longArrayOf(cubeId))
            assertTrue(d3dBytes.size > 64)

            DittoScene.open().use { reloaded ->
                val result = reloaded.interchange.importProject(d3dBytes)
                assertEquals(1, result.meshIds.size)
                assertEquals("HeroCube", reloaded.surface.meshName(result.meshIds[0]))
            }
        }
    }

    @Test
    fun sculptDragWithDyntopoRefinesAndDeformsCube() {
        DittoScene.open().use { scene ->
            val cubeId = scene.primitives.createCube(2f)
            val before = scene.surface.syncSurfaceRenderView(cubeId)
            scene.setMode(cubeId, MeshMode.Sculpt)
            val hit = DabPoint(0f, 1f, 0f, 0f, 1f, 0f)
            val initialSplits = scene.sculpt.dyntopoRefine(cubeId, hit, radius = 2.0f, detailSize = 0.14f)
            assertTrue(initialSplits > 0, "Expected initial dyntopo pass to split coarse cube edges")
            repeat(3) {
                scene.sculpt.dyntopoRefine(cubeId, hit, radius = 0.75f, detailSize = 0.14f)
            }

            val params = BrushDabParams(kind = BrushKind.Draw, radius = 0.5f, strength = 0.7f)
            scene.sculpt.beginStroke(cubeId, BrushKind.Draw, -0.2f, 1f, 0f)
            scene.sculpt.dab(cubeId, DabPoint(-0.2f, 1f, 0f, 0f, 1f, 0f), params)
            val stroke = scene.sculpt.strokeTo(cubeId, DabPoint(0.25f, 1f, 0.1f, 0f, 1f, 0f), params, spacingRatio = 0.15f)
            scene.sculpt.endStroke(cubeId)
            assertTrue(stroke.modifiedVertices > 0, "Expected strokeTo to displace vertices")

            val after = scene.surface.syncSurfaceRenderView(cubeId)
            assertTrue(after.vertexCount > before.vertexCount)
            assertTrue(after.boundsMax[1] > before.boundsMax[1] + 0.01f, "Expected visible raised bump on cube top face")
            assertTrue(after.boundsMax[1] < before.boundsMax[1] + 0.6f, "Expected smooth bounded bump without spikes")
            val auditAfter = scene.surface.auditStats(cubeId)
            assertEquals(0, auditAfter.nonManifoldEdges, "Dyntopo sculpt must preserve manifold topology")
            assertTrue(auditAfter.isWatertight, "Dyntopo sculpt must remain watertight")

            assertTrue(scene.history.seek(cubeId, scene.history.position(cubeId) - 1), "Ctrl+Z undo must restore pre-stroke mesh")
            val restored = scene.surface.syncSurfaceRenderView(cubeId)
            assertEquals(before.triCount, restored.triCount, "Undo must restore exact pre-stroke triangle count")
            assertTrue(kotlin.math.abs(restored.boundsMax[1] - before.boundsMax[1]) < 1e-4f)
        }
    }

    @Test
    fun subdivideSimplePreservesExactCubeShapeVolumeAndBounds() {
        DittoScene.open().use { scene ->
            val cubeId = scene.primitives.createCube(2f)
            val before = scene.surface.auditStats(cubeId)
            scene.edit.subdivideSimple(cubeId, 1)
            val after = scene.surface.auditStats(cubeId)
            val srv = scene.surface.syncSurfaceRenderView(cubeId)

            assertTrue(after.triCount > before.triCount, "Subdivide must add triangles")
            assertTrue(kotlin.math.abs(after.signedVolume - 8f) < 1e-3f, "Simple subdivide must preserve exact volume 8.0")
            assertTrue(kotlin.math.abs(after.surfaceArea - 24f) < 1e-3f, "Simple subdivide must preserve exact area 24.0")
            assertTrue(kotlin.math.abs(srv.boundsMin[0] + 1f) < 1e-4f && kotlin.math.abs(srv.boundsMax[0] - 1f) < 1e-4f)
        }
    }

    @Test
    fun createsPoleFreeQuadSphereViaFfm() {
        DittoScene.open().use { scene ->
            val id = scene.primitives.createQuadSphere(radius = 1.15f, subdivisions = 16)
            assertTrue(id > 0L)
            val stats = scene.surface.auditStats(id)
            assertTrue(stats.isWatertight, "Quad sphere must be watertight")
            assertEquals(0, stats.nonManifoldEdges, "Quad sphere must be manifold")
            assertEquals(3072, stats.triCount, "16x16x6 quad sphere must have 3072 triangles")
            val srv = scene.surface.syncSurfaceRenderView(id)
            assertTrue(kotlin.math.abs(srv.boundsMax[1] - 1.15f) < 1e-3f)
            assertTrue(kotlin.math.abs(srv.boundsMin[1] + 1.15f) < 1e-3f)
        }
    }
}
