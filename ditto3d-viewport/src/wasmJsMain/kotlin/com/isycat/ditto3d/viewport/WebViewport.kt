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
import com.isycat.ditto3d.core.OrbitCamera
import com.isycat.ditto3d.core.ShadingMode
import com.isycat.ditto3d.core.ViewportFrameMetrics
import com.isycat.ditto3d.core.ViewportGpuBackend
import com.isycat.ditto3d.core.ViewportSurfaceBridge
import kotlinx.coroutines.await
import kotlin.js.Promise

@JsModule("./viewport.mjs")
private external val viewport: BrowserViewportModule

private external interface BrowserViewportModule : JsAny {
    fun openSurface(red: Float, green: Float, blue: Float): Promise<Surface?>
    fun rgbaView(byteLength: Int): RgbaView
}

private external interface SceneSurface : JsAny {
    fun camera(matrix: JsArray<JsNumber>, x: Float, y: Float, z: Float)
    fun grid(values: JsArray<JsNumber>, orthographic: Boolean)
    fun select(id: String?)
    fun remove(id: String)
    fun visible(id: String, visible: Boolean)
    fun add(mesh: JsAny)
    fun cursor(vertices: JsArray<JsNumber>)
    fun overlays(symmetry: JsArray<JsNumber>, foreground: JsArray<JsNumber>)
    fun texture(slot: Int, width: Int, height: Int, rgba: JsAny?)
}

private external interface Surface : SceneSurface {
    val name: String
    val hasFrame: Boolean
    val fps: Int
    val drawMs: Float
    var shading: Int
    var solo: Int
    var singleMesh: Boolean
    var showGrid: Boolean
    var dots: Boolean
    fun attach(report: (Int, Float) -> Unit)
    fun detach()
    fun place(left: Float, top: Float, width: Float, height: Float)
    fun resize(w: Int, h: Int)
    fun invalidate()
    fun dispose()
}

class WebViewport private constructor(private val surface: Surface) :
    ViewportGpuBackend,
    ViewportSurfaceBridge,
    ViewportPresentation {
    override var hudText: String by mutableStateOf("")
        private set
    private var lastCamera: OrbitCamera? = null
    private var lastWidth = 0
    private var lastHeight = 0
    var showGrid: Boolean
        get() = surface.showGrid
        set(value) {
            if (value != surface.showGrid) {
                surface.showGrid = value
                surface.invalidate()
            }
        }
    override val backendName get() = surface.name
    override val metrics get() = ViewportFrameMetrics(surface.fps, surface.drawMs, gpuName = surface.name)
    override var hasFrame by mutableStateOf(false)
        private set
    override val supportsDirectGpu = true

    @Composable
    override fun Present(fallbackBitmap: ImageBitmap?, cameraProvider: () -> OrbitCamera, modifier: Modifier) {
        val density = LocalDensity.current.density
        DisposableEffect(this) {
            hasFrame = surface.hasFrame
            surface.attach { fps, millis ->
                hasFrame = surface.hasFrame
                hudText = "$fps FPS · ${formatFixed(millis, 1)} ms · $backendName"
            }
            onDispose { surface.detach() }
        }
        Box(
            modifier.onGloballyPositioned {
                val bounds = it.boundsInWindow()
                surface.place(bounds.left / density, bounds.top / density, bounds.width / density, bounds.height / density)
                resize(it.size.width, it.size.height)
            }.drawBehind {
                if (size.width > 0 && size.height > 0) updateCamera(cameraProvider(), size.width.toInt(), size.height.toInt())
                if (hasFrame) drawRect(Color.Transparent, blendMode = BlendMode.Clear) else drawRect(Ditto3dTheme.colors.window)
            },
        )
    }

    private fun updateCamera(camera: OrbitCamera, width: Int, height: Int) {
        if (camera == lastCamera && width == lastWidth && height == lastHeight) return
        lastCamera = camera
        lastWidth = width
        lastHeight = height
        val matrix = camera.viewProjectionMatrix(width.toFloat() / height)
        val forward = camera.forward()
        surface.camera(matrix.jsNumbers(), -forward.x, -forward.y, -forward.z)
        val grid = GroundGrid(camera, width, height)
        val colors = Ditto3dTheme.colors
        // WGSL vec3 uniforms have a four-float stride.
        val parameters = floatArrayOf(
            grid.eye.x, grid.eye.y, grid.eye.z, 0f,
            forward.x, forward.y, forward.z, 0f,
            grid.right.x, grid.right.y, grid.right.z, 0f,
            grid.up.x, grid.up.y, grid.up.z, 0f,
            grid.halfW, grid.halfH, 0f, camera.distance,
            grid.minorStep, grid.fadeRadius, grid.centerX, grid.centerZ,
        ) + matrix + floatArrayOf(
            colors.textSecondary.red, colors.textSecondary.green, colors.textSecondary.blue, 0f,
            colors.axisX.red, colors.axisX.green, colors.axisX.blue, 0f,
            colors.axisZ.red, colors.axisZ.green, colors.axisZ.blue, 0f,
        )
        surface.grid(parameters.jsNumbers(), camera.isOrthographic)
    }

    fun select(id: Long?) = surface.select(id?.toString())
    fun remove(id: Long) = surface.remove(id.toString())
    fun setVisible(id: Long, visible: Boolean) = surface.visible(id.toString(), visible)

    fun add(mesh: JsAny) = surface.add(mesh)

    fun showMaterialChannel(channel: PbrChannelSolo) {
        surface.singleMesh = true
        surface.solo = channel.ordinal
        invalidateScene()
    }

    fun setMaterialTextures(textures: PbrTextureSet?) {
        val slots = listOf(
            textures?.baseColor,
            textures?.aorm,
            textures?.emissive,
            textures?.normal,
            textures?.openPbr,
        )
        slots.forEachIndexed { slot, texture ->
            if (texture == null) {
                surface.texture(slot, 0, 0, null)
            } else if (texture.pixelSource is PackedPaintPixels) {
                surface.texture(slot, texture.width, texture.height, texture.pixelSource.copyForUpload())
            } else {
                val bytes = viewport.rgbaView(texture.pixels.size * Int.SIZE_BYTES)
                texture.pixels.forEachIndexed { index, color ->
                    bytes.setInt32(index * Int.SIZE_BYTES, color.rotateLeft(Byte.SIZE_BITS), false)
                }
                surface.texture(slot, texture.width, texture.height, bytes)
            }
        }
    }

    fun setBrushCursor(cursor: SculptCursorState?) = surface.cursor(brushCursorVertices(cursor).jsNumbers())

    fun setOverlays(
        symmetry: SymmetryPlaneOverlay?,
        construction: List<ConstructionOverlayItem>,
        bones: List<BoneOverlaySegment>,
        measure: MeasureOverlayData?,
    ) = surface.overlays(
        GpuSymmetryPlaneBatch.buildTriangles(symmetry).jsNumbers(),
        GpuSceneExtrasOverlayBatch.build(construction, bones, measure).jsNumbers(),
    )

    fun showScene(shading: ShadingMode, solo: PbrChannelSolo, grid: Boolean, vertices: Boolean) {
        surface.singleMesh = false
        surface.shading = shading.ordinal
        surface.solo = solo.ordinal
        surface.showGrid = grid
        surface.dots = vertices
        invalidateScene()
    }

    override fun resize(widthPx: Int, heightPx: Int) = surface.resize(widthPx, heightPx)
    override fun invalidateScene() = surface.invalidate()
    override fun bumpSceneVersion() = invalidateScene()
    override fun dispose() = surface.dispose()

    companion object {
        suspend fun open(): WebViewport? {
            val color = Ditto3dTheme.colors.window
            return viewport.openSurface(color.red, color.green, color.blue).await<Surface?>()?.let(::WebViewport)
        }
    }
}

/** The worker already packed RGBA. Only CPU consumers such as the UV editor need Kotlin ARGB pixels. */
fun paintTexture(width: Int, height: Int, rgba: JsAny) = Texture2D(width, height, pixelSource = PackedPaintPixels(rgba))

private class PackedPaintPixels(private val rgba: JsAny) : TexturePixelSource {
    override fun argbAt(index: Int): Int = argb(rgba, index)

    // Posting the original buffer would detach it from the CPU preview and subsequent GPU sessions.
    fun copyForUpload(): JsAny = copyBuffer(rgba)
}

@JsFun("(rgba) => rgba.slice()")
private external fun copyBuffer(rgba: JsAny): JsAny

@JsFun("(rgba, index) => (rgba[index] & 0xff00ff00) | ((rgba[index] & 0xff) << 16) | ((rgba[index] >>> 16) & 0xff)")
private external fun argb(rgba: JsAny, index: Int): Int

private external interface RgbaView : JsAny {
    fun setInt32(index: Int, rgba: Int, littleEndian: Boolean)
}

private fun FloatArray.jsNumbers() = JsArray<JsNumber>().also { result ->
    forEachIndexed { index, value -> result[index] = value.toDouble().toJsNumber() }
}
