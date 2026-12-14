@file:OptIn(ExperimentalWasmJsInterop::class)

package com.isycat.ditto3d.viewport

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import com.isycat.ditto3d.core.DecodedRgbaImage
import com.isycat.ditto3d.core.OrbitCamera
import com.isycat.ditto3d.core.ViewportFrameMetrics
import com.isycat.ditto3d.core.ViewportGpuBackend
import com.isycat.ditto3d.core.ViewportSurfaceBridge
import kotlinx.coroutines.await
import kotlin.js.Promise

@JsModule("./viewport.mjs")
private external val viewport: BrowserViewportModule

private external interface BrowserViewportModule : JsAny {
    fun openSurface(): Promise<Surface>
    fun rgbaView(byteLength: Int): RgbaView
}

private external interface Surface : JsAny {
    val name: String
    val hasFrame: Boolean
    val fps: Int
    val drawMs: Float
    var xray: Boolean
    var dots: Boolean
    var symmetry: Boolean
    fun attach(report: (Int, Float) -> Unit)
    fun detach()
    fun place(left: Float, top: Float, width: Float, height: Float)
    fun camera(matrix: JsArray<JsNumber>, x: Float, y: Float, z: Float)
    fun select(hit: JsAny)
    fun resize(w: Int, h: Int)
    fun invalidate()
    fun add(mesh: JsAny)
    fun texture(slot: Int, width: Int, height: Int, rgba: JsAny)
    fun dispose()
}

class WebViewport private constructor(private val surface: Surface) :
    ViewportGpuBackend,
    ViewportSurfaceBridge,
    ViewportPresentation {
    override var hudText: String by mutableStateOf("")
        private set
    private var lastCamera: OrbitCamera? = null
    private var lastAspect = 0f
    override val backendName get() = surface.name
    override val metrics get() = ViewportFrameMetrics(surface.fps, surface.drawMs, gpuName = surface.name)
    override val hasFrame get() = surface.hasFrame
    override val supportsDirectGpu = true

    @Composable
    override fun Present(fallbackBitmap: ImageBitmap?, cameraProvider: () -> OrbitCamera, modifier: Modifier) {
        val density = LocalDensity.current.density
        DisposableEffect(this) {
            surface.attach { fps, millis -> hudText = "$fps FPS · ${formatFixed(millis, 1)} ms · $backendName" }
            onDispose { surface.detach() }
        }
        Box(
            modifier.onGloballyPositioned {
                val bounds = it.boundsInWindow()
                surface.place(bounds.left / density, bounds.top / density, bounds.width / density, bounds.height / density)
                resize(it.size.width, it.size.height)
            }.drawBehind {
                if (size.width > 0 && size.height > 0) updateCamera(cameraProvider(), size.width / size.height)
                drawRect(Color.Transparent, blendMode = BlendMode.Clear)
            },
        )
    }

    private fun updateCamera(camera: OrbitCamera, aspect: Float) {
        if (camera == lastCamera && aspect == lastAspect) return
        lastCamera = camera
        lastAspect = aspect
        val matrix = JsArray<JsNumber>()
        camera.viewProjectionMatrix(aspect).forEachIndexed { index, value -> matrix[index] = value.toDouble().toJsNumber() }
        val forward = camera.forward()
        surface.camera(matrix, -forward.x, -forward.y, -forward.z)
    }

    fun select(hit: JsAny) = surface.select(hit)

    fun add(mesh: JsAny) = surface.add(mesh)
    fun setTexture(slot: Int, image: DecodedRgbaImage) {
        require(slot in 0..3)
        val bytes = viewport.rgbaView(image.argb.size * Int.SIZE_BYTES)
        image.argb.forEachIndexed { index, color -> bytes.setInt32(index * Int.SIZE_BYTES, color.rotateLeft(Byte.SIZE_BITS), false) }
        surface.texture(slot, image.width, image.height, bytes)
    }
    fun toggleXray() {
        surface.xray = !surface.xray
        invalidateScene()
    }

    fun toggleVertices() {
        surface.dots = !surface.dots
        invalidateScene()
    }

    fun toggleSymmetry() {
        surface.symmetry = !surface.symmetry
        invalidateScene()
    }

    override fun resize(widthPx: Int, heightPx: Int) = surface.resize(widthPx, heightPx)
    override fun invalidateScene() = surface.invalidate()
    override fun bumpSceneVersion() = invalidateScene()
    override fun dispose() = surface.dispose()

    companion object {
        suspend fun open(): WebViewport = WebViewport(viewport.openSurface().await())
    }
}

private external interface RgbaView : JsAny {
    fun setInt32(index: Int, rgba: Int, littleEndian: Boolean)
}
