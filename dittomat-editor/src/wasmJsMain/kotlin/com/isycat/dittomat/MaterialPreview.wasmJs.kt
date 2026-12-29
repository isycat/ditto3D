@file:OptIn(ExperimentalWasmJsInterop::class)

package com.isycat.dittomat

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.isycat.ditto3d.core.WasmSceneActor
import com.isycat.ditto3d.core.await
import com.isycat.ditto3d.core.toInts
import com.isycat.ditto3d.kernel.MatGraphCancel
import com.isycat.ditto3d.viewport.NoWebGpu
import com.isycat.ditto3d.viewport.PbrTextureSet
import com.isycat.ditto3d.viewport.Texture2D
import com.isycat.ditto3d.viewport.ViewportPresentation
import com.isycat.ditto3d.viewport.WebViewport

internal actual fun materialPreview(): MaterialPreview = BrowserMaterialPreview()

private class BrowserMaterialPreview : MaterialPreview {
    private val scene = WasmSceneActor()
    private val evaluator = MaterialWorker()
    override var presentation: ViewportPresentation? by mutableStateOf(null)
        private set
    override val hasRenderedFrame get() = (presentation as? WebViewport)?.hasFrame == true
    private var mesh: Long? = null
    private var material: PbrTextureSet? = null
    private var closed = false

    override suspend fun quadSphere(radius: Float, subdivisions: Int) =
        scene.primitive("quad_sphere", radius.toDouble(), subdivisions.toDouble())

    override suspend fun torus(major: Float, minor: Float, segments: Int, rings: Int) =
        scene.primitive("torus", major.toDouble(), minor.toDouble(), segments.toDouble(), rings.toDouble())

    override suspend fun evaluate(data: DittoMatData, customChannel: String?, cancel: MatGraphCancel): PbrTextureSet {
        val size = DittoMatEvaluator.DEFAULT_PREVIEW_SIZE
        val channels = evaluator.evaluate(data.toJson(), customChannel, size).await<JsArray<JsAny?>>()
        fun texture(index: Int) = channels[index]?.let { pixels ->
            Texture2D(size, size, pixels.toInts(size * size))
        }
        return PbrTextureSet(
            baseColor = texture(0),
            aorm = texture(1),
            emissive = texture(2),
            normal = texture(3),
            openPbr = texture(OPENPBR_CHANNEL_INDEX),
        )
    }

    override suspend fun render(meshId: Long, textures: PbrTextureSet, view: MaterialView) {
        if (presentation == null) {
            val viewport = WebViewport.open()
            if (closed) {
                viewport?.dispose()
                return
            }
            presentation = viewport ?: NoWebGpu
        }
        val viewport = presentation as? WebViewport ?: return
        val changedMesh = mesh != meshId
        if (changedMesh) {
            viewport.add(scene.snapshot(meshId))
            mesh = meshId
        }
        if (changedMesh || textures !== material) {
            viewport.setMaterialTextures(listOf(textures))
            material = textures
        }
        viewport.showMaterialChannel(view.solo)
    }

    override fun close() {
        closed = true
        (presentation as? WebViewport)?.dispose()
        evaluator.close()
        scene.close()
    }
}

private const val OPENPBR_CHANNEL_INDEX = 4
