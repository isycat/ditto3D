package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.ConstructionData
import com.isycat.ditto3d.core.ConstructionMath
import com.isycat.ditto3d.core.EditContext
import com.isycat.ditto3d.core.FeatureMeasureMath
import com.isycat.ditto3d.core.LengthUnit
import com.isycat.ditto3d.core.MeasuredFeature
import com.isycat.ditto3d.core.OrbitCamera
import com.isycat.ditto3d.core.PaintBrushState
import com.isycat.ditto3d.core.SceneDocumentState
import com.isycat.ditto3d.core.SceneObjectInfo
import com.isycat.ditto3d.core.SceneObjectKind
import com.isycat.ditto3d.core.ShadingMode
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.core.buildVisibleHierarchy
import com.isycat.ditto3d.core.isEffectivelyVisible
import com.isycat.ditto3d.core.skeletonBoundMeshIds
import com.isycat.ditto3d.core.withReparented
import com.isycat.ditto3d.core.withToggledCollapsed
import com.isycat.ditto3d.kernel.DittoScene
import com.isycat.ditto3d.kernel.MeshMode
import com.isycat.ditto3d.kernel.PlaneSpec
import com.isycat.ditto3d.kernel.SelectionDomain
import com.isycat.ditto3d.kernel.planarSplit
import com.isycat.ditto3d.viewport.BoneOverlaySegment
import com.isycat.ditto3d.viewport.ConstructionOverlayItem
import com.isycat.ditto3d.viewport.GpuViewportRenderer
import com.isycat.ditto3d.viewport.MeasureOverlayData
import com.isycat.ditto3d.viewport.RenderMeshInput
import com.isycat.ditto3d.viewport.ViewportRenderRequest
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class Ditto3dRound8ParityTest {

    @Test
    fun constructionGeometryFitsAndIntersectsAccurately() {
        val plane = ConstructionMath.fitPlaneFromPoints(
            listOf(Vec3(0f, 1f, 0f), Vec3(2f, 1f, 0f), Vec3(0f, 1f, 2f)),
        )
        assertNotNull(plane)
        assertTrue(abs(abs(plane.normal.y) - 1f) < 1e-4f)

        val xy = ConstructionData.Plane(Vec3.ZERO, Vec3.UNIT_Z)
        val xz = ConstructionData.Plane(Vec3.ZERO, Vec3.UNIT_Y)
        val interLine = ConstructionMath.intersectPlanes(xy, xz)
        assertNotNull(interLine)
        assertTrue(abs(abs(interLine.direction.x) - 1f) < 1e-4f)

        val yz = ConstructionData.Plane(Vec3(3f, 0f, 0f), Vec3.UNIT_X)
        val pt = ConstructionMath.intersectLinePlane(interLine, yz)
        assertNotNull(pt)
        assertTrue(abs(pt.position.x - 3f) < 1e-4f)
        assertTrue(abs(pt.position.y) < 1e-4f)
        assertTrue(abs(pt.position.z) < 1e-4f)
    }

    @Test
    fun hierarchyGroupsCollapseReparentAndBindMultiMeshSkeleton() {
        val group = SceneObjectInfo(id = 100L, name = "Pebble Monster", kind = SceneObjectKind.Group)
        val body = SceneObjectInfo(id = 1L, name = "Torso", kind = SceneObjectKind.Mesh, parentId = 100L)
        val head = SceneObjectInfo(id = 2L, name = "Head", kind = SceneObjectKind.Mesh, parentId = 100L)
        val skel = SceneObjectInfo(
            id = 101L,
            name = "Monster Rig",
            kind = SceneObjectKind.Skeleton,
            parentId = 100L,
            targetGroupId = 100L,
        )
        var state = SceneDocumentState()
            .withAddedObject(group)
            .withAddedObject(body)
            .withAddedObject(head)
            .withAddedObject(skel)

        val expanded = state.buildVisibleHierarchy()
        assertEquals(4, expanded.size)
        assertEquals(0, expanded[0].depth)
        assertTrue(expanded[0].hasChildren)
        assertEquals(1, expanded[1].depth)
        assertEquals(1, expanded[2].depth)
        assertEquals(1, expanded[3].depth)

        // Multi-mesh skeleton resolves all meshes inside the attached group.
        assertEquals(listOf(1L, 2L), state.skeletonBoundMeshIds(101L))

        // Collapsing hides children in tree, but search query auto-expands matching descendants.
        state = state.withToggledCollapsed(100L)
        assertEquals(1, state.buildVisibleHierarchy().size)
        assertEquals(listOf(100L, 2L), state.buildVisibleHierarchy("Head").map { it.obj.id })

        // Hiding parent group hides descendants effectively; cycles are rejected.
        val hiddenGroup = state.withUpdatedObject(100L) { it.copy(visible = false) }
        assertFalse(hiddenGroup.isEffectivelyVisible(1L))
        assertFalse(hiddenGroup.isEffectivelyVisible(2L))
        val cyc = state.withReparented(100L, 1L)
        assertNull(cyc.objectById(100L)?.parentId)
    }

    @Test
    fun featureMeasureMathReportsZeroNoiseExactMinMaxAndAngle() {
        val vA = MeasuredFeature.Vertex(1L, 0, Vec3(0f, 0f, 0f))
        val vB = MeasuredFeature.Vertex(1L, 1, Vec3(0f, 3f, 4f))
        val vv = FeatureMeasureMath.measure(vA, vB)
        assertNotNull(vv.exactDistance)
        assertEquals(5f, vv.exactDistance!!, 1e-4f)
        assertNull(vv.minDistance)
        assertNull(vv.maxDistance)
        assertNull(vv.angleDeg)
        val vvText = vv.formatSummary(LengthUnit.Meters)
        assertTrue(vvText.contains("Dist") && !vvText.contains("Min") && !vvText.contains("Angle"))

        val f1 = MeasuredFeature.Face(
            1L,
            0,
            Vec3(0f, 0f, 0f),
            Vec3.UNIT_Y,
            listOf(Vec3(-1f, 0f, -1f), Vec3(1f, 0f, -1f), Vec3(1f, 0f, 1f)),
        )
        val f2 = MeasuredFeature.Face(
            1L,
            1,
            Vec3(0f, 2f, 0f),
            Vec3.UNIT_Y,
            listOf(Vec3(-1f, 2f, -1f), Vec3(1f, 2f, -1f), Vec3(1f, 2f, 1f)),
        )
        val ff = FeatureMeasureMath.measure(f1, f2)
        assertNotNull(ff.exactDistance)
        assertEquals(2f, ff.exactDistance!!, 1e-4f)
        assertNotNull(ff.angleDeg)
        assertEquals(0f, ff.angleDeg!!, 0.1f)

        val e1 = MeasuredFeature.Edge(1L, 0, Vec3(0f, 0f, 0f), Vec3(2f, 0f, 0f))
        val e2 = MeasuredFeature.Edge(1L, 1, Vec3(0f, 1f, 0f), Vec3(0f, 1f, 2f))
        val ee = FeatureMeasureMath.measure(e1, e2)
        assertNull(ee.exactDistance)
        assertNotNull(ee.minDistance)
        assertNotNull(ee.maxDistance)
        assertTrue(ee.maxDistance!! > ee.minDistance!! + 1f)
        assertEquals(90f, ee.angleDeg!!, 0.2f)
    }

    @Test
    fun brushGestureAngularDeadzoneLocksCardinalAxesAndPreservesDiagonal() {
        val (hx, hy) = Ditto3dBrushGesture.applyAngularDeadzone(dxPx = 20f, dyPx = 4f)
        assertEquals(20f, hx)
        assertEquals(0f, hy)

        val (vx, vy) = Ditto3dBrushGesture.applyAngularDeadzone(dxPx = 3f, dyPx = -18f)
        assertEquals(0f, vx)
        assertEquals(-18f, vy)

        // Default 45-degree full gap locks strictly to the dominant cardinal axis (zero cross-bleed).
        val (fullX, fullY) = Ditto3dBrushGesture.applyAngularDeadzone(dxPx = 12f, dyPx = 12f)
        assertEquals(12f, fullX)
        assertEquals(0f, fullY)

        // Smaller user-configured deadzone preserves 45-degree diagonals while still locking near-cardinal drags.
        val (dx, dy) = Ditto3dBrushGesture.applyAngularDeadzone(dxPx = 12f, dyPx = 12f, deadzoneDeg = 25f)
        assertEquals(12f, dx)
        assertEquals(12f, dy)

        val brushWithOpacity = PaintBrushState(paintOpacity = true, opacity = 0.35f)
        assertTrue((brushWithOpacity.channelMask and (1 shl 7)) != 0)

        val vp = com.isycat.ditto3d.core.ViewportPreferencesState()
        assertEquals(
            ShadingMode.SolidSimple,
            vp.shadingFor(com.isycat.ditto3d.core.MacroMode.Model, com.isycat.ditto3d.core.ModelToolMode.MeshEdit),
        )
        assertEquals(
            ShadingMode.SculptClay,
            vp.shadingFor(com.isycat.ditto3d.core.MacroMode.Model, com.isycat.ditto3d.core.ModelToolMode.Sculpt),
        )
        assertEquals(
            ShadingMode.StudioPbr,
            vp.shadingFor(com.isycat.ditto3d.core.MacroMode.Model, com.isycat.ditto3d.core.ModelToolMode.Paint),
        )
        val paintClay = vp.withShadingFor(
            com.isycat.ditto3d.core.MacroMode.Model,
            com.isycat.ditto3d.core.ModelToolMode.Paint,
            ShadingMode.SculptClay,
        )
        assertEquals(
            ShadingMode.SculptClay,
            paintClay.shadingFor(com.isycat.ditto3d.core.MacroMode.Model, com.isycat.ditto3d.core.ModelToolMode.Paint),
        )
        assertEquals(
            ShadingMode.SolidSimple,
            paintClay.shadingFor(com.isycat.ditto3d.core.MacroMode.Model, com.isycat.ditto3d.core.ModelToolMode.MeshEdit),
        )
    }

    @Test
    fun gpuRendersBillboardVertexDotsSmoothXRayConstructionAndPlanarSplit() {
        DittoScene.open().use { scene ->
            val cubeId = scene.primitives.createCube(size = 2.0f)
            val split = scene.edit.planarSplit(cubeId, PlaneSpec(0f, 0f, 0f, 0f, 1f, 0f))
            assertNotNull(split, "Planar split on cube must produce two halves")
            assertTrue(scene.views.syncRenderView(split.first).triCount > 0)
            assertTrue(scene.views.syncRenderView(split.second).triCount > 0)

            scene.setMode(cubeId, MeshMode.Edit)
            scene.edit.selectAll(cubeId, SelectionDomain.Vertex)
            val srv = scene.surface.syncSurfaceRenderView(cubeId)
            val ov = scene.views.syncEditOverlay(cubeId)
            val rv = scene.views.syncRenderView(cubeId)

            GpuViewportRenderer().use { renderer ->
                val cam = OrbitCamera(target = Vec3.ZERO, distance = 4.5f, yawRad = 0.6f, pitchRad = 0.4f)
                val meshInput = RenderMeshInput(
                    id = cubeId,
                    surfaceView = srv,
                    overlayView = ov,
                    overlayRenderView = rv,
                    selected = true,
                )
                val vertexFrame = renderer.renderToImageBitmap(
                    ViewportRenderRequest(
                        width = 160,
                        height = 120,
                        camera = cam,
                        meshes = listOf(meshInput),
                        shading = ShadingMode.XRay,
                        editContext = EditContext.Vertex,
                        inSubEdit = true,
                        showWireframeOverlay = true,
                        constructionOverlays = listOf(
                            ConstructionOverlayItem(ConstructionData.Plane(Vec3.ZERO, Vec3.UNIT_Y), selected = true),
                        ),
                        boneSegments = listOf(BoneOverlaySegment(Vec3.ZERO, Vec3(0f, 1.2f, 0f), selected = true)),
                        measureOverlay = MeasureOverlayData(Vec3(-1f, 0f, 0f), Vec3(1f, 0f, 0f)),
                    ),
                )
                assertEquals(160, vertexFrame.width)
                assertEquals(120, vertexFrame.height)
            }
        }
    }

    @Test
    fun peltUnwrapSmartProjectAndOccludedEdgePickWorkEndToEnd() {
        DittoScene.open().use { scene ->
            val sphereId = scene.primitives.createIcosphere(radius = 1.0f, subdivisions = 2)
            scene.setMode(sphereId, MeshMode.Edit)
            val peltIslands = scene.uv.unwrapPelt(sphereId, iterations = 10, margin = 0.01f, stretcherTension = 0f)
            assertEquals(1, peltIslands, "Pelt unwrap should open closed sphere into 1 continuous pelt")
            val smartIslands = scene.uv.smartProject(sphereId, angleLimitRad = 0.96f, margin = 0.01f)
            assertTrue(smartIslands in 6..24, "Expected clean dominant-plane Smart Project charts, got $smartIslands")

            val cubeId = scene.primitives.createCube(size = 2.0f)
            scene.setMode(cubeId, MeshMode.Edit)
            val cam = OrbitCamera(target = Vec3.ZERO, distance = 5.0f, yawRad = 0.12f, pitchRad = 0.08f)
            val vp = cam.viewProjectionMatrix(aspect = 1.0f)
            val backNdc = projectPointToNdc(vp, Vec3(-1f, 0f, -1f))
            val pickedBack = scene.surface.pickElementNdc(cubeId, vp, backNdc.first, backNdc.second, 0.045f, edge = true)
            assertEquals(-1, pickedBack, "Edge mode must not click through front face to select obscured back edge")
            val frontNdc = projectPointToNdc(vp, Vec3(1f, 0f, 1f))
            val pickedFront = scene.surface.pickElementNdc(cubeId, vp, frontNdc.first, frontNdc.second, 0.045f, edge = true)
            assertTrue(pickedFront >= 0, "Visible front edge must be picked")
        }
    }
}

private fun projectPointToNdc(vp: FloatArray, p: Vec3): Pair<Float, Float> {
    val x = vp[0] * p.x + vp[4] * p.y + vp[8] * p.z + vp[12]
    val y = vp[1] * p.x + vp[5] * p.y + vp[9] * p.z + vp[13]
    val w = vp[3] * p.x + vp[7] * p.y + vp[11] * p.z + vp[15]
    return (x / w) to (y / w)
}
