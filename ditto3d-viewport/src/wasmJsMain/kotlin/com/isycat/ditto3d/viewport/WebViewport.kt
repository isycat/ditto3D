@file:OptIn(ExperimentalWasmJsInterop::class, UnsafeWasmMemoryApi::class)

package com.isycat.ditto3d.viewport

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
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
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.core.ViewportFrameMetrics
import com.isycat.ditto3d.core.ViewportGpuBackend
import com.isycat.ditto3d.core.ViewportSurfaceBridge
import com.isycat.ditto3d.core.await
import com.isycat.ditto3d.core.copyFromWasmWords
import com.isycat.ditto3d.core.toJsFloats
import kotlinx.coroutines.channels.Channel
import kotlin.js.Promise
import kotlin.wasm.unsafe.Pointer
import kotlin.wasm.unsafe.UnsafeWasmMemoryApi
import kotlin.wasm.unsafe.wasmMemory
import kotlin.wasm.unsafe.withScopedMemoryAllocator

@JsModule("./viewport.mjs")
private external val viewport: BrowserViewportModule

private external interface BrowserViewportModule : JsAny {
    fun openSurface(red: Float, green: Float, blue: Float): Promise<Surface?>
    fun rgbaInts(pixelCount: Int): JsAny
}

private external interface SceneSurface : JsAny {
    fun camera(matrix: JsAny, x: Float, y: Float, z: Float)
    fun grid(values: JsAny, orthographic: Boolean)
    fun select(id: String?)
    fun remove(id: String)
    fun visible(id: String, visible: Boolean)
    fun add(mesh: JsAny)
    fun meshVersion(id: String): Int
    fun cursor(vertices: JsAny)
    fun overlays(symmetry: JsAny, foreground: JsAny)
    fun litFaces(vertices: JsAny?)
}

private external interface MaterialSurface : JsAny {
    fun materials(uses: JsArray<JsNumber>)
    fun hiddenBacks(id: String, slots: JsArray<JsNumber>)
    fun texture(material: Int, slot: Int, width: Int, height: Int, rgba: JsAny?)
}

private external interface Surface :
    SceneSurface,
    MaterialSurface {
    val name: String
    val hasFrame: Boolean
    val fps: Int
    val drawMs: Float
    var shading: Int
    var solo: Int
    var displacementScale: Float
    var singleMesh: Boolean
    var showPaint: Boolean
    var showGrid: Boolean
    var dots: Boolean
    fun gridSpots(circles: JsAny)
    fun setOutlined(ids: JsArray<JsString>, red: Float, green: Float, blue: Float)
    fun setBackground(red: Float, green: Float, blue: Float, glow: JsAny?)
    fun attach(report: (Int, Float) -> Unit, starting: () -> Unit, arrived: () -> Unit)
    fun show()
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
    private var lastGrid: GridStyle? = null

    /** How the grid on the ground is drawn. */
    var gridStyle: GridStyle = ViewportPalette.grid
        set(value) {
            field = value
            lastCamera?.let { updateCamera(it, lastWidth, lastHeight) }
        }

    private class DrawnWith(val camera: OrbitCamera?, val handles: Vec3?)

    /** What the picture is drawn with that is on its way, or waits for the page's next frame. Only one is on its way at a time. */
    private var drawnWith = DrawnWith(null, null)
    private val arrivals = Channel<DrawnWith>(Channel.CONFLATED)
    override var shownCamera: OrbitCamera? by mutableStateOf(null)
        private set
    override var shownHandles: Vec3? by mutableStateOf(null)
        private set

    /** Where the handles belong on the meshes as they were last given. */
    var handles: Vec3? = null

    /** The circles on the ground that the grid shows in, as x, z and radius, or null for a grid all around the camera. */
    var gridSpots: FloatArray? = null
        set(value) {
            if (value === field) return
            field = value
            surface.gridSpots((value ?: FloatArray(0)).toJsFloats())
        }

    /** Whether meshes show their textures. */
    var showsPaint: Boolean by surface::showPaint

    /** Whether a soft light shows behind the model. */
    var showsBackground: Boolean = false
        set(value) {
            if (value == field) return
            field = value
            val ground = if (value) ViewportPalette.glowGround else Ditto3dTheme.colors.window
            val light = ViewportPalette.glow
            val glow = floatArrayOf(
                light.red,
                light.green,
                light.blue,
                ViewportPalette.GLOW_CENTER_X,
                ViewportPalette.GLOW_CENTER_Y,
                ViewportPalette.GLOW_REACH,
            )
            surface.setBackground(ground.red, ground.green, ground.blue, glow.takeIf { value }?.toJsFloats())
        }

    /** The ids of the meshes that a line goes around. */
    var outlined: List<Long> = emptyList()
        set(value) {
            field = value
            val color = Ditto3dTheme.colors.accent
            surface.setOutlined(value.map { it.toString().toJsString() }.toJsArray(), color.red, color.green, color.blue)
        }
    private var activeMeshKey: String? = null
    private val shownMaterials = mutableMapOf<String, ShownMaterials>()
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
            surface.attach(
                report = { fps, millis -> hudText = "$fps FPS · ${formatFixed(millis, 1)} ms · $backendName" },
                starting = { drawnWith = DrawnWith(lastCamera, handles) },
                arrived = { arrivals.trySend(drawnWith) },
            )
            onDispose { surface.detach() }
        }
        LaunchedEffect(this) {
            for (next in arrivals) withFrameNanos { show(next) }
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

    /** Changes the picture and all that Compose draws over it in one frame of the page. */
    private fun show(picture: DrawnWith) {
        surface.show()
        hasFrame = true
        shownCamera = picture.camera
        shownHandles = picture.handles
    }

    private fun updateCamera(camera: OrbitCamera, width: Int, height: Int) {
        val sameSize = width == lastWidth && height == lastHeight
        if (sameSize && camera == lastCamera && gridStyle == lastGrid) return
        lastCamera = camera
        lastGrid = gridStyle
        lastWidth = width
        lastHeight = height
        val matrix = camera.viewProjectionMatrix(width.toFloat() / height)
        val forward = camera.forward()
        surface.camera(matrix.toJsFloats(), -forward.x, -forward.y, -forward.z)
        val grid = GroundGrid(camera, width, height, gridStyle.pixelsPerDp)
        val line = gridStyle.line
        val axisX = gridStyle.axisX
        val axisZ = gridStyle.axisZ
        // WGSL vec3 uniforms have a four-float stride.
        val parameters = floatArrayOf(
            grid.eye.x, grid.eye.y, grid.eye.z, 0f,
            forward.x, forward.y, forward.z, 0f,
            grid.right.x, grid.right.y, grid.right.z, 0f,
            grid.up.x, grid.up.y, grid.up.z, 0f,
            grid.halfW, grid.halfH, 0f, camera.distance,
            grid.minorStep, grid.reach, 0f, 0f,
        ) + matrix + floatArrayOf(
            line.red, line.green, line.blue, line.alpha,
            axisX.red, axisX.green, axisX.blue, axisX.alpha,
            axisZ.red, axisZ.green, axisZ.blue, axisZ.alpha,
        )
        surface.grid(parameters.toJsFloats(), camera.isOrthographic)
    }

    fun select(id: Long?) {
        val key = id?.toString()
        activeMeshKey = key
        surface.select(key)
    }

    fun remove(id: Long) {
        val key = id.toString()
        shownMaterials.remove(key)
        if (activeMeshKey == key) activeMeshKey = null
        surface.remove(key)
    }

    /** The faces of the material slots in [hiddenBacks] don't show from behind. */
    fun setShown(id: Long, visible: Boolean, hiddenBacks: List<Int>) {
        surface.visible(id.toString(), visible)
        surface.hiddenBacks(id.toString(), hiddenBacks.map { it.toJsNumber() }.toJsArray())
    }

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

    /** Shows one set of textures for each material slot of the active mesh, or the same one on all of them. */
    fun setMaterialTextures(slots: List<PbrTextureSet>) {
        val shown = activeMeshKey?.let { shownMaterials.getOrPut(it) { ShownMaterials() } } ?: ShownMaterials()
        val materials = slots.distinct()
        materials.forEachIndexed { index, textures ->
            val cache = shown.materials.getOrElse(index) { ShownMaterial().also(shown.materials::add) }
            syncChannel(index, CHANNEL_BASE, textures.baseColor, cache)
            syncChannel(index, CHANNEL_AORM, textures.aorm, cache)
            // The renderer takes the alpha of a glow for its strength.
            syncChannel(index, CHANNEL_EMISSIVE, textures.emissive, cache, solid = if (textures.hasGlowStrength) 0 else OPAQUE)
            syncChannel(index, CHANNEL_NORMAL, textures.normal, cache)
            syncChannel(index, CHANNEL_OPENPBR, textures.openPbr, cache)
        }
        while (shown.materials.size > materials.size) shown.materials.removeAt(shown.materials.lastIndex)
        // With no textures at all, the first and only material is a plain one that has none.
        val uses = if (materials.size > 1) slots.map(materials::indexOf) else listOf(if (materials.isEmpty()) NO_MATERIAL else 0)
        if (uses == shown.uses) return
        shown.uses = uses
        surface.materials(uses.map { it.toJsNumber() }.toJsArray())
    }

    /** The bits of [solid] are added to every pixel of a texture that isn't painted. */
    private fun syncChannel(material: Int, channel: Int, texture: Texture2D?, shown: ShownMaterial, solid: Int = 0) {
        val source = texture?.pixelSource
        when {
            texture == null -> if (shown.sources[channel] != null) {
                surface.texture(material, channel, 0, 0, null)
                shown.note(channel, null, NO_REVISION)
            }
            source is PackedPaintPixels -> {
                val rgba = source.rgba
                if (shown.sources[channel] !== rgba) {
                    surface.texture(material, channel, texture.width, texture.height, rgba)
                    shown.note(channel, rgba, NO_REVISION)
                }
            }
            else -> {
                val revision = texture.revision
                if (shown.sources[channel] !== texture || shown.revisions[channel] != revision) {
                    val pixels = texture.pixels
                    val rgba = viewport.rgbaInts(pixels.size)
                    writeRgbaPixels(rgba, pixels, solid)
                    surface.texture(material, channel, texture.width, texture.height, rgba)
                    shown.note(channel, texture, revision)
                }
            }
        }
    }

    fun setBrushCursor(cursor: SculptCursorState?) = surface.cursor(brushCursorVertices(cursor).toJsFloats())

    fun setOverlays(symmetry: SymmetryPlaneOverlay?, construction: List<ConstructionOverlayItem>) = surface.overlays(
        GpuSymmetryPlaneBatch.buildTriangles(symmetry).toJsFloats(),
        GpuSceneExtrasOverlayBatch.build(construction).toJsFloats(),
    )

    /** The faces that are lit, a `Float32Array` with a position and a color for each corner, or null for none. */
    var litFaces: JsAny? = null
        set(value) {
            field = value
            surface.litFaces(value)
        }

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

/** What the worker has for a mesh, so that only what is new goes there. */
private class ShownMaterials {
    val materials = ArrayList<ShownMaterial>()

    /** The material of each material slot. */
    var uses = listOf(0)
}

private class ShownMaterial {
    val sources = arrayOfNulls<Any>(CHANNEL_COUNT)
    val revisions = LongArray(CHANNEL_COUNT) { NO_REVISION }

    fun note(channel: Int, source: Any?, revision: Long) {
        sources[channel] = source
        revisions[channel] = revision
    }
}

private const val CHANNEL_BASE = 0
private const val CHANNEL_AORM = 1
private const val CHANNEL_EMISSIVE = 2
private const val CHANNEL_NORMAL = 3
private const val CHANNEL_OPENPBR = 4
private const val CHANNEL_COUNT = 5
private const val NO_MATERIAL = -1
private const val NO_REVISION = -1L
private const val OPAQUE = 0xFF shl 24
private const val KEEP_AG_MASK = 0xFF00FF00.toInt()
private const val BYTE_MASK = 0xFF
private const val RED_BLUE_SHIFT = 16
private const val PIXEL_CHUNK = 16_384
private const val WORD_SHIFT = 2

private fun argbToRgbaLe(argb: Int): Int =
    (argb and KEEP_AG_MASK) or ((argb and BYTE_MASK) shl RED_BLUE_SHIFT) or ((argb ushr RED_BLUE_SHIFT) and BYTE_MASK)

private fun writeRgbaPixels(target: JsAny, pixels: IntArray, solid: Int) {
    if (pixels.isEmpty()) return
    val chunkCap = minOf(pixels.size, PIXEL_CHUNK)
    withScopedMemoryAllocator { memory ->
        val base = memory.allocate(chunkCap shl WORD_SHIFT).address
        var offset = 0
        while (offset < pixels.size) {
            val chunk = minOf(chunkCap, pixels.size - offset)
            for (i in 0 until chunk) {
                Pointer(base + (i shl WORD_SHIFT).toUInt()).storeInt(argbToRgbaLe(pixels[offset + i] or solid))
            }
            copyFromWasmWords(wasmMemory, base.toInt(), target, offset, chunk)
            offset += chunk
        }
    }
}
