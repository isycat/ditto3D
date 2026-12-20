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
    fun meshVersion(id: String): Int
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
    var displacementScale: Float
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
    private var activeMeshKey: String? = null
    private val slotCache = mutableMapOf<String, Array<Any?>>()
    private val slotRevisions = mutableMapOf<String, LongArray>()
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

    fun select(id: Long?) {
        val key = id?.toString()
        activeMeshKey = key
        surface.select(key)
    }

    fun remove(id: Long) {
        val key = id.toString()
        slotCache.remove(key)
        slotRevisions.remove(key)
        if (activeMeshKey == key) activeMeshKey = null
        surface.remove(key)
    }

    fun setVisible(id: Long, visible: Boolean) = surface.visible(id.toString(), visible)

    fun add(mesh: JsAny) {
        activeMeshKey = meshIdString(mesh)
        surface.add(mesh)
    }
    fun meshVersion(id: Long) = surface.meshVersion(id.toString())

    fun showMaterialChannel(channel: PbrChannelSolo) {
        surface.singleMesh = true
        surface.solo = channel.ordinal
        invalidateScene()
    }

    fun setMaterialTextures(textures: PbrTextureSet?) {
        val key = activeMeshKey
        val cache = key?.let { slotCache.getOrPut(it) { arrayOfNulls(MATERIAL_SLOT_COUNT) } }
        val revs = key?.let { slotRevisions.getOrPut(it) { LongArray(MATERIAL_SLOT_COUNT) { NO_REVISION } } }
        syncMaterialSlot(SLOT_BASE, textures?.baseColor, cache, revs)
        syncMaterialSlot(SLOT_AORM, textures?.aorm, cache, revs)
        syncMaterialSlot(SLOT_EMISSIVE, textures?.emissive, cache, revs)
        syncMaterialSlot(SLOT_NORMAL, textures?.normal, cache, revs)
        syncMaterialSlot(SLOT_OPENPBR, textures?.openPbr, cache, revs)
    }

    private fun syncMaterialSlot(slot: Int, texture: Texture2D?, cache: Array<Any?>?, revs: LongArray?) {
        val source = texture?.pixelSource
        when {
            texture == null -> if (cache == null || cache[slot] != null) {
                surface.texture(slot, 0, 0, null)
                cache?.set(slot, null)
                revs?.set(slot, NO_REVISION)
            }
            source is PackedPaintPixels -> {
                val rgba = source.rgba
                if (cache == null || cache[slot] !== rgba) {
                    surface.texture(slot, texture.width, texture.height, rgba)
                    cache?.set(slot, rgba)
                    revs?.set(slot, NO_REVISION)
                }
            }
            else -> {
                val rev = texture.revision
                val textureChanged = cache == null || cache[slot] !== texture
                val revChanged = revs == null || revs[slot] != rev
                if (textureChanged || revChanged) {
                    val bytes = viewport.rgbaView(texture.pixels.size * Int.SIZE_BYTES)
                    texture.pixels.forEachIndexed { index, color ->
                        bytes.setInt32(index * Int.SIZE_BYTES, color.rotateLeft(Byte.SIZE_BITS), false)
                    }
                    surface.texture(slot, texture.width, texture.height, bytes)
                    cache?.set(slot, texture)
                    revs?.set(slot, rev)
                }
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

    fun showScene(shading: ShadingMode, solo: PbrChannelSolo, grid: Boolean, vertices: Boolean, displacementScale: Float = 0f) {
        surface.singleMesh = false
        surface.shading = shading.ordinal
        surface.solo = solo.ordinal
        surface.displacementScale = displacementScale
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

private class PackedPaintPixels(val rgba: JsAny) : TexturePixelSource {
    override fun argbAt(index: Int): Int = argb(rgba, index)
}

@JsFun("(rgba, index) => rgba.argbAt(index)")
private external fun argb(rgba: JsAny, index: Int): Int

@JsFun("(mesh) => String(mesh.id)")
private external fun meshIdString(mesh: JsAny): String

private const val SLOT_BASE = 0
private const val SLOT_AORM = 1
private const val SLOT_EMISSIVE = 2
private const val SLOT_NORMAL = 3
private const val SLOT_OPENPBR = 4
private const val MATERIAL_SLOT_COUNT = 5
private const val NO_REVISION = -1L

private external interface RgbaView : JsAny {
    fun setInt32(index: Int, rgba: Int, littleEndian: Boolean)
}

private fun FloatArray.jsNumbers() = JsArray<JsNumber>().also { result ->
    forEachIndexed { index, value -> result[index] = value.toDouble().toJsNumber() }
}
