package com.isycat.ditto3d.viewport

import com.isycat.ditto3d.core.EditContext
import com.isycat.ditto3d.core.OrbitCamera
import com.isycat.ditto3d.kernel.DittoScene
import com.isycat.ditto3d.kernel.MeshMode
import com.isycat.ditto3d.kernel.SelectionDomain
import com.isycat.ditto3d.kernel.subdivideSimple
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** A request to draw waits for the thread that draws, and an edit may come first. It frees the memory the request points to. */
class EditedWhileDrawingTest {
    @Test
    fun aMeshThatGrewSinceTheRequestIsDrawnAsItIsNow() = DittoScene.open().use { scene ->
        val meshId = scene.grid()
        val old = request(scene.input(meshId))
        val before = scene.picture(old)
        scene.edit.subdivideSimple(meshId)
        val now = scene.picture(request(scene.input(meshId)))
        assertFalse(now.contentEquals(before), "the finer grid shows")
        assertContentEquals(now, scene.picture(old))
    }

    @Test
    fun aMeshThatWasRemovedSinceTheRequestIsLeftOut() = DittoScene.open().use { scene ->
        val meshId = scene.grid()
        val old = request(scene.input(meshId))
        assertTrue(scene.removeMesh(meshId))
        assertContentEquals(scene.picture(request()), scene.picture(old))
    }

    private fun DittoScene.grid(): Long = primitives.createSculptGrid(2f, 2f, 6, 6).also {
        setMode(it, MeshMode.Edit)
        edit.setSelected(it, SelectionDomain.Face, 0, true)
    }

    private fun DittoScene.input(meshId: Long): RenderMeshInput {
        val faces = surface.triToFace(meshId)
        return RenderMeshInput(
            meshId,
            surfaceView = surface.syncSurfaceRenderView(meshId),
            overlayView = views.syncEditOverlay(meshId),
            overlayRenderView = views.syncRenderView(meshId),
            triToFace = faces.triToFace,
            triToFaceCount = faces.count,
            selected = true,
        )
    }

    private fun request(vararg meshes: RenderMeshInput) = ViewportRenderRequest(
        width = 160,
        height = 160,
        camera = OrbitCamera(yawRad = 0.3f, pitchRad = 1.2f, distance = 3f),
        meshes = meshes.toList(),
        showGrid = false,
        wireframe = 1f,
        editContext = EditContext.Vertex,
        inSubEdit = true,
    )

    /** Each picture has a renderer of its own, so that none keeps anything from the one before. */
    private fun DittoScene.picture(request: ViewportRenderRequest): IntArray = VulkanViewportRenderer(this).use { gpu ->
        val frame = assertNotNull(gpu.renderToImageBitmap(request))
        IntArray(frame.width * frame.height).also(frame::readPixels)
    }
}
