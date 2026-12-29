package com.isycat.dittomat

import com.isycat.ditto3d.core.JvmSceneActor
import com.isycat.ditto3d.core.ShadingMode
import com.isycat.ditto3d.kernel.MatGraphCancel
import com.isycat.ditto3d.viewport.DirectViewportBridge
import com.isycat.ditto3d.viewport.GpuViewportThread
import com.isycat.ditto3d.viewport.PbrTextureSet
import com.isycat.ditto3d.viewport.RenderMeshInput
import com.isycat.ditto3d.viewport.ViewportRenderRequest

internal actual fun materialPreview(): MaterialPreview = DesktopMaterialPreview()

private class DesktopMaterialPreview : MaterialPreview {
    private val actor = JvmSceneActor()
    override val presentation = DirectViewportBridge()
    override val hasRenderedFrame get() = presentation.currentFrame != null
    private val gpu = GpuViewportThread(actor.nativeLock, presentation, actor::activeScene)
    private var mesh: RenderMeshInput? = null
    private var lastView: MaterialView? = null

    override suspend fun quadSphere(radius: Float, subdivisions: Int) =
        actor.runOnKernel { it.primitives.createQuadSphere(radius, subdivisions) }

    override suspend fun torus(major: Float, minor: Float, segments: Int, rings: Int) =
        actor.runOnKernel { it.primitives.createTorus(major, minor, segments, rings) }

    override suspend fun evaluate(data: DittoMatData, customChannel: String?, cancel: MatGraphCancel) =
        actor.runOnKernel { DittoMatEvaluator.evaluate(data, soloCustomChannel = customChannel, cancel = cancel) }

    override suspend fun render(meshId: Long, textures: PbrTextureSet, view: MaterialView) {
        val cached = mesh
        val reuse = cached != null && cached.id == meshId && cached.materialTextures.firstOrNull() === textures
        val input = if (cached != null && reuse) {
            cached
        } else {
            actor.runOnKernel { scene ->
                RenderMeshInput(meshId, scene.surface.syncSurfaceRenderView(meshId), selected = false, materialTextures = listOf(textures))
            }
        }
        mesh = input
        val previous = lastView
        lastView = view
        gpu.submit(asyncReadback = reuse && view.width == previous?.width && view.height == previous.height) {
            ViewportRenderRequest(
                width = view.width,
                height = view.height,
                camera = view.camera,
                meshes = listOf(input),
                shading = ShadingMode.StudioPbr,
                showGrid = false,
                channelSolo = view.solo,
            )
        }
    }

    override fun close() {
        try {
            gpu.close()
        } finally {
            actor.close()
        }
    }
}
