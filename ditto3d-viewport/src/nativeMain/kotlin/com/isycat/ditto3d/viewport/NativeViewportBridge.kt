@file:OptIn(androidx.compose.ui.InternalComposeUiApi::class, kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.ditto3d.viewport

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.registerSkikoComposeImplementation
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import cnames.structs.DmScene
import com.isycat.ditto3d.core.EditContext
import com.isycat.ditto3d.core.OrbitCamera
import com.isycat.ditto3d.core.RunNotes
import com.isycat.ditto3d.core.ShadingMode
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.core.facing
import com.isycat.ditto3d.kernel.GpuCameraBasis
import com.isycat.ditto3d.kernel.GpuCameraFrame
import com.isycat.ditto3d.kernel.GpuFrameSpec
import com.isycat.ditto3d.kernel.GpuGlowFrame
import com.isycat.ditto3d.kernel.GpuGridFrame
import com.isycat.ditto3d.kernel.GpuMaterialSlotSpec
import com.isycat.ditto3d.kernel.GpuMeshDrawSpec
import com.isycat.ditto3d.kernel.GpuOverlayVerts
import com.isycat.ditto3d.kernel.GpuPaletteFrame
import com.isycat.ditto3d.kernel.GpuRenderFlags
import com.isycat.ditto3d.kernel.GpuTextureRectBatch
import com.isycat.ditto3d.kernel.GpuViewportStats
import com.isycat.ditto3d.kernel.NativeGpuContext
import com.isycat.ditto3d.kernel.cinterop.dm_scene_show_vertex_colors
import kotlinx.cinterop.CPointer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.time.Duration.Companion.seconds
import kotlin.time.DurationUnit
import kotlin.time.TimeSource
import kotlin.time.measureTime

data class NativeMeshDrawRequest(
    val id: Long,
    val selected: Boolean = false,
    val opacity: Float = 1f,
    val materialTextures: List<PbrTextureSet> = emptyList(),
)

data class NativeViewportShading(
    val shading: ShadingMode = ShadingMode.StudioPbr,
    /** Whether meshes show their textures and the colours of their vertices. */
    val showPaint: Boolean = true,
    val showGrid: Boolean = true,
    val grid: GridStyle = ViewportPalette.grid,
    /** The circles on the ground that the grid shows in, as x, z and radius, or null for a grid all around the camera. */
    val gridSpots: FloatArray? = null,
    /** Whether a soft light shows behind the model. */
    val showBackground: Boolean = false,
    /** How strong the edges over the shaded model are. At 0 they are not made at all. */
    val wireframe: Float = 0f,
    val channelSolo: PbrChannelSolo = PbrChannelSolo.Lit,
    val showMaterialBumps: Boolean = true,
    val bloom: Boolean = true,
    val heightDisplacementScale: Float = 0f,
)

data class NativeViewportOverlays(
    val editContext: EditContext = EditContext.Scene,
    val inSubEdit: Boolean = false,
    val sculptCursor: SculptCursorState? = null,
    val symmetryOverlay: SymmetryPlaneOverlay? = null,
    val constructionOverlays: List<ConstructionOverlayItem> = emptyList(),
    val planeCuts: List<PlaneCut> = emptyList(),
    val litFaceGroup: LitFaceGroup? = null,
)

data class NativeViewportRenderRequest(
    val width: Int,
    val height: Int,
    val camera: OrbitCamera,
    val meshes: List<NativeMeshDrawRequest>,
    val style: NativeViewportShading = NativeViewportShading(),
    val sceneOverlays: NativeViewportOverlays = NativeViewportOverlays(),
    /** Where the handles belong on the model as it is drawn, whether or not they show. */
    val handles: Vec3? = null,
) {
    var explicitOverlays: GpuOverlayVerts? = null
}

/**
 * Hardware Vulkan (Windows/Linux) + Metal (macOS) [ViewportPresentation] for Kotlin/Native desktop.
 *
 * Uses `NativeGpuContext` (`dittomesh-gpu` via `wgpu`, statically linked in `libdittomesh.a`) with
 * a recycled 3-slot Skia `Bitmap` ring ([ShownPictures], zero per-frame allocation), generation-keyed
 * edit overlay caching, honest GPU frame timing HUD, and draw-phase-only 3D brush cursor rendering.
 */
class NativeViewportBridge(
    /** Told once when the view cannot be drawn, even after a new start of the graphics card's work. */
    private val onNotDrawn: () -> Unit = {},
    private val openGpu: () -> NativeGpuContext? = NativeGpuContext::create,
) : ViewportPresentation,
    AutoCloseable {
    private var gpu: NativeGpuContext? = null
    private var gpuInitialized: Boolean = false
    private var closed: Boolean = false

    /** When drawing failed even with a new start, until it works again. */
    private var gaveUp: TimeSource.Monotonic.ValueTimeMark? = null
    private val pictures = ShownPictures()
    private val overlayCache = NativeOverlayCache()
    private val cursorTick = mutableLongStateOf(0L)
    private val hudState = mutableStateOf("")
    private val resources = GpuResourceTracker()
    private var brushCursor: SculptCursorState? = null
    private val ringPath: Path by lazy { Path() }
    private var smoothedGpuMs: Double = 0.0
    private var smoothedReadMs: Double = 0.0

    /** Skia copies the bitmap when it is drawn. Its upload to the GPU comes later and isn't in here. */
    private var smoothedDrawMs: Double = 0.0

    /** When the graphics card was last given a picture to draw. */
    private var drawStart = TimeSource.Monotonic.markNow()
    private var fpsWindowStart = TimeSource.Monotonic.markNow()
    private var fpsFrameCount: Int = 0
    private var measuredFps: Int = 0
    private var hudInitialized: Boolean = false

    init {
        // Compose 1.13 requires Skia graphics registration before Path/ImageBitmap creation outside a window.
        registerSkikoComposeImplementation()
    }

    override val hudText: String get() = hudState.value
    override val shownCamera: OrbitCamera? get() = pictures.camera
    override val shownHandles: Vec3? get() = pictures.handles
    val hasFrame: Boolean get() = pictures.newest != null
    val backendName: String get() = ensureGpu()?.backendName ?: "Unavailable"
    val overlayRebuildCount: Long get() = overlayCache.rebuildCount
    var fullTextureUploads: Long = 0L
        private set
    var rectTextureUploads: Long = 0L
        private set

    fun stats(): GpuViewportStats = ensureGpu()?.stats() ?: GpuViewportStats()

    fun resetStats() {
        ensureGpu()?.resetStats()
        overlayCache.rebuildCount = 0L
        fullTextureUploads = 0L
        rectTextureUploads = 0L
    }

    private fun ensureGpu(): NativeGpuContext? {
        if (!gpuInitialized && !closed) {
            gpuInitialized = true
            gpu = try {
                openGpu()
            } catch (e: IllegalStateException) {
                RunNotes.keeper?.graphicsFailed("The 3D view could not start: ${e.message}")
                null
            }
            gpu?.let {
                hudState.value = it.backendName
                RunNotes.keeper?.drawsWith(it.backendName)
            }
        }
        return gpu
    }

    /** Whether the graphics card gave up on the picture that was on its way, so that it has to be drawn again. */
    val needsRedraw: Boolean get() = gaveUp == null && gpu?.refused != null

    /** Lets go of everything on the graphics card. The next picture starts anew and sends it all again. */
    private fun dropGpu() {
        RunNotes.keeper?.graphicsFailed("The graphics card failed to draw the 3D view: ${gpu?.refused}")
        gpu?.close()
        gpu = null
        gpuInitialized = false
        resources.clear()
        pictures.forgetStarted()
    }

    fun updateBrushCursor(cursor: SculptCursorState?) {
        if (brushCursor == cursor) return
        brushCursor = cursor
        cursorTick.longValue = cursorTick.longValue + 1L
    }

    /** Draws the scene. If the graphics card fails, as after a driver's restart, it starts anew once and draws again. */
    fun render(scene: CPointer<DmScene>, request: NativeViewportRenderRequest, asyncReadback: Boolean = false): ImageBitmap? {
        if (gaveUp?.let { it.elapsedNow() < PAUSE_AFTER_GIVING_UP } == true) return null
        val w = request.width.coerceAtLeast(1)
        val h = request.height.coerceAtLeast(1)
        val neededBytes = w * h * BYTES_PER_PIXEL
        repeat(ATTEMPTS) {
            val ctx = ensureGpu() ?: return giveUp()
            pictures.resize(w, h)
            val written = draw(ctx, scene, request, asyncReadback)
            if (written < 0) return@repeat dropGpu()
            gaveUp = null
            pictures.started(ctx.startedFrame, request.camera, request.handles)
            return when {
                written >= neededBytes -> publish(ctx, drawStart.elapsedNow().toDouble(DurationUnit.MILLISECONDS))
                asyncReadback && written == 0 -> pictures.newest
                else -> null
            }
        }
        return giveUp()
    }

    private fun giveUp(): ImageBitmap? {
        if (gaveUp == null) onNotDrawn()
        gaveUp = TimeSource.Monotonic.markNow()
        gpuInitialized = false
        return null
    }

    /** Returns how many bytes of a picture went into the free bitmap, or -1 if the graphics card failed. */
    private fun draw(ctx: NativeGpuContext, scene: CPointer<DmScene>, request: NativeViewportRenderRequest, asyncReadback: Boolean): Int {
        val showOutline = !request.sceneOverlays.inSubEdit && request.style.shading != ShadingMode.Wireframe
        resources.beginFrame()
        // Selected meshes come last, so they show where another mesh has the same surface.
        val draws = request.meshes.sortedBy { it.selected }.map { mesh ->
            resources.markMeshActive(mesh.id)
            val slots = mesh.materialTextures.map { pbr ->
                GpuMaterialSlotSpec(
                    baseTexKey = syncTexture(ctx, pbr.baseColor, colour = true),
                    aormTexKey = syncTexture(ctx, pbr.aorm),
                    emissiveTexKey = syncTexture(ctx, pbr.emissive, colour = true),
                    normalTexKey = if (request.style.showMaterialBumps) syncTexture(ctx, pbr.normal) else 0L,
                    openPbrTexKey = syncTexture(ctx, pbr.openPbr),
                    udimCols = pbr.udimCols.coerceAtLeast(1),
                    udimRows = pbr.udimRows.coerceAtLeast(1),
                    hasGlowStrength = pbr.hasGlowStrength,
                )
            }
            GpuMeshDrawSpec(
                meshId = mesh.id,
                selected = showOutline && mesh.selected,
                opacity = mesh.opacity,
                // Hidden textures stay on the graphics card, so they are back at once.
                slots = if (request.style.showPaint) slots else emptyList(),
            )
        }
        resources.evictUnused(onRemoveTexture = ctx::removeTexture, onRemoveMesh = ctx::removeMesh)

        dm_scene_show_vertex_colors(scene, if (request.style.showPaint) 1u else 0u)
        val spec = buildFrameSpec(request, pictures.width, pictures.height)
        val overlays = request.explicitOverlays ?: NativeOverlayBatch.build(scene, request, overlayCache)
        drawStart = TimeSource.Monotonic.markNow()
        return ctx.renderFrameToTarget(scene, spec, draws, overlays, pictures.free, pipelined = asyncReadback)
    }

    /** Drains any in-flight pipelined staging slot into the next free Skia ring slot. */
    fun flushPending(): ImageBitmap? {
        val ctx = gpu ?: return null
        if (pictures.isEmpty) return null
        val target = pictures.free
        return if (ctx.flushReadbackToTarget(target) >= target.capacityBytes) publish(ctx, gpuMs = null) else null
    }

    /**
     * Shows a pipelined frame that finished drawing since the last call, without waiting on the GPU.
     * A stroke calls this between the parts of a step, so the previous step is on screen while the
     * next one is still being computed. Returns `null` while no newer frame is ready.
     */
    fun presentReadyFrame(): ImageBitmap? {
        val ctx = gpu ?: return null
        if (pictures.isEmpty) return null
        val target = pictures.free
        return if (ctx.takeReadyFrameToTarget(target) >= target.capacityBytes) publish(ctx, gpuMs = null) else null
    }

    /** Hands the picture that is now in the free bitmap to the window, which shows it with its next frame. */
    private fun publish(ctx: NativeGpuContext, gpuMs: Double?): ImageBitmap {
        smoothedReadMs = smoothed(smoothedReadMs, ctx.copyTime.toDouble(DurationUnit.MILLISECONDS))
        if (gpuMs != null) recordFrameTiming(ctx.backendName, gpuMs)?.let { hudState.value = it }
        return pictures.delivered(ctx.deliveredFrame)
    }

    @Composable
    override fun Present(fallbackBitmap: ImageBitmap?, cameraProvider: () -> OrbitCamera, modifier: Modifier) {
        LaunchedEffect(pictures) { pictures.showEach() }
        Canvas(modifier) {
            cursorTick.longValue
            val dstW = size.width.toInt().coerceAtLeast(1)
            val dstH = size.height.toInt().coerceAtLeast(1)
            pictures.withShown { shown ->
                val bmp = shown ?: fallbackBitmap ?: return@withShown
                val drawTime = measureTime {
                    if (bmp.width == dstW && bmp.height == dstH) {
                        drawImage(bmp)
                    } else {
                        drawImage(bmp, dstOffset = IntOffset.Zero, dstSize = IntSize(dstW, dstH))
                    }
                }
                smoothedDrawMs = smoothed(smoothedDrawMs, drawTime.toDouble(DurationUnit.MILLISECONDS))
            }
            brushCursor?.let { drawBrushRing3d(it, shownCamera ?: cameraProvider(), dstW, dstH) }
        }
    }

    private fun smoothed(before: Double, now: Double): Double = if (before <= 0.0) now else before * EMA_KEEP + now * EMA_NEW

    private fun recordFrameTiming(backend: String, gpuMs: Double): String? {
        smoothedGpuMs = smoothed(smoothedGpuMs, gpuMs)
        fpsFrameCount++
        val elapsedMs = fpsWindowStart.elapsedNow().toDouble(DurationUnit.MILLISECONDS)
        val windowRolled = elapsedMs >= FPS_WINDOW_MS
        if (windowRolled) {
            measuredFps = ((fpsFrameCount * MS_PER_SEC) / elapsedMs).roundToInt()
            fpsFrameCount = 0
            fpsWindowStart = TimeSource.Monotonic.markNow()
        }
        if (!windowRolled && hudInitialized) return null
        hudInitialized = true
        val msLabel = "${tenths(smoothedGpuMs)} ms GPU · ${tenths(smoothedReadMs + smoothedDrawMs)} ms copy"
        return if (measuredFps > 0) "$measuredFps FPS · $msLabel · $backend" else "$msLabel · $backend"
    }

    private fun tenths(ms: Double): String {
        val tenths = (ms * TENTHS_SCALE).roundToInt()
        return "${tenths / TENTHS_DIV}.${tenths % TENTHS_DIV}"
    }

    /**
     * Uploads a newly packed or full-refreshed [next] texture set to the GPU immediately on the kernel
     * thread (evicting [previous] first to bound peak VRAM/CPU mip memory), so the first stroke step
     * after a resolution or fill change only uploads dirty sub-rects.
     */
    fun primePaintTextures(next: PbrTextureSet, previous: PbrTextureSet? = null) {
        val ctx = gpu ?: return
        if (previous != null && previous !== next) {
            evictReplaced(ctx, previous, next)
        }
        syncTexture(ctx, next.baseColor, colour = true, prime = true)
        syncTexture(ctx, next.aorm, prime = true)
        syncTexture(ctx, next.emissive, colour = true, prime = true)
        syncTexture(ctx, next.normal, prime = true)
        syncTexture(ctx, next.openPbr, prime = true)
    }

    /** Evicts every GPU texture held for [textures] right away (kernel thread only). */
    fun evictPaintTextures(textures: PbrTextureSet?) {
        val ctx = gpu ?: return
        if (textures != null) evictReplaced(ctx, textures, keep = null)
    }

    private fun evictReplaced(ctx: NativeGpuContext, old: PbrTextureSet, keep: PbrTextureSet?) {
        fun drop(tex: Texture2D?, kept: Texture2D?) {
            if (tex != null && tex !== kept) resources.evictTexture(tex)?.let(ctx::removeTexture)
        }
        drop(old.baseColor, keep?.baseColor)
        drop(old.aorm, keep?.aorm)
        drop(old.emissive, keep?.emissive)
        drop(old.normal, keep?.normal)
        drop(old.openPbr, keep?.openPbr)
    }

    private fun syncTexture(ctx: NativeGpuContext, tex: Texture2D?, colour: Boolean = false, prime: Boolean = false): Long {
        if (tex == null || tex.width <= 0 || tex.height <= 0) return 0L
        return resources.resolveTextureKey(tex, markSeen = !prime) { key, _, sameSize ->
            if (colour && !sameSize) ctx.markColourTexture(key)
            val (rev, dirtyRects) = tex.consumeRevisionAndDirtyRects()
            val uploaded = if (sameSize && dirtyRects != null && dirtyRects.size >= RECT_STRIDE) {
                val batch = GpuTextureRectBatch(tex.width, tex.height, dirtyRects, dirtyRects.size / RECT_STRIDE)
                ctx.uploadTextureRectsBgra(key, batch, tex.pixels, rev).also { ok -> if (ok) rectTextureUploads++ }
            } else {
                ctx.uploadTextureBgra(key, tex.width, tex.height, tex.pixels, rev).also { ok -> if (ok) fullTextureUploads++ }
            }
            rev.takeIf { uploaded }
        }
    }

    private fun buildFrameSpec(req: NativeViewportRenderRequest, w: Int, h: Int): GpuFrameSpec {
        val cam = req.camera
        val aspect = w.toFloat() / h.toFloat().coerceAtLeast(1f)
        val vp = cam.viewProjectionMatrix(aspect)
        val eye = cam.eye
        val facing = cam.facing()
        val right = cam.right()
        val up = cam.up()
        val grid = GroundGrid(cam, w, h, req.style.grid.pixelsPerDp)
        val colors = ViewportPalette
        val ground = (if (req.style.showBackground) ViewportPalette.glowGround else colors.window).let {
            floatArrayOf(it.red, it.green, it.blue, 1f)
        }
        val accent = colors.accent
        val line = req.style.grid.line
        val axisX = req.style.grid.axisX
        val axisZ = req.style.grid.axisZ
        return GpuFrameSpec(
            width = w,
            height = h,
            camera = GpuCameraFrame(
                viewProj = vp,
                pos = floatArrayOf(eye.x, eye.y, eye.z),
                basis = GpuCameraBasis(
                    viewDir = floatArrayOf(facing.x, facing.y, facing.z),
                    right = floatArrayOf(right.x, right.y, right.z),
                    up = floatArrayOf(up.x, up.y, up.z),
                ),
                distance = cam.distance,
                ortho = cam.isOrthographic,
            ),
            grid = GpuGridFrame(
                minorStep = grid.minorStep,
                fadeRadius = grid.reach,
                halfSize = floatArrayOf(grid.halfW, grid.halfH),
                centerXz = floatArrayOf(eye.x, eye.z),
                spots = req.style.gridSpots,
            ),
            palette = GpuPaletteFrame(
                topColor = ground,
                bottomColor = ground,
                outlineColor = floatArrayOf(accent.red, accent.green, accent.blue, 1f),
                gridLineColor = floatArrayOf(line.red, line.green, line.blue, line.alpha),
                gridAxisXColor = floatArrayOf(axisX.red, axisX.green, axisX.blue, axisX.alpha),
                gridAxisZColor = floatArrayOf(axisZ.red, axisZ.green, axisZ.blue, axisZ.alpha),
                glow = viewportGlow().takeIf { req.style.showBackground },
            ),
            flags = GpuRenderFlags(
                shadingMode = packShadingAndDisplacement(req.style.shading.ordinal, req.style.heightDisplacementScale),
                channelSolo = req.style.channelSolo.ordinal,
                showGrid = req.style.showGrid,
                bloom = req.style.bloom,
            ),
        )
    }

    private class RingBasis(val center: Vec3, val t: Vec3, val b: Vec3, val vp: FloatArray, val w: Float, val h: Float)

    private fun DrawScope.drawBrushRing3d(cursor: SculptCursorState, cam: OrbitCamera, w: Int, h: Int) {
        val n = cursor.normal.normalized().let { if (it.length() > NORM_EPS) it else Vec3.UNIT_Y }
        val ref = if (abs(n.y) < UP_LIMIT) Vec3.UNIT_Y else Vec3.UNIT_X
        val t = ref.cross(n).normalized()
        val b = n.cross(t).normalized()
        val ringColor = when {
            cursor.inverted -> INVERT_RING_COLOR
            cursor.stroking -> STROKE_RING_COLOR
            else -> IDLE_RING_COLOR
        }
        val vp = cam.viewProjectionMatrix(w.toFloat() / h.toFloat().coerceAtLeast(1f))
        val basis = RingBasis(cursor.center, t, b, vp, w.toFloat(), h.toFloat())
        drawProjectedCircle(basis, cursor.radius, ringColor, OUTER_STROKE_PX)
        val inner = cursor.innerRatio.coerceIn(0f, 1f)
        if (inner in INNER_MIN..INNER_MAX) {
            drawProjectedCircle(basis, cursor.radius * inner, ringColor.copy(alpha = INNER_ALPHA), INNER_STROKE_PX)
        }
    }

    private fun DrawScope.drawProjectedCircle(basis: RingBasis, radius: Float, color: Color, strokeWidth: Float) {
        ringPath.reset()
        var started = false
        val m = basis.vp
        for (i in 0..RING_SEGMENTS) {
            val ca = RING_COS[i] * radius
            val sa = RING_SIN[i] * radius
            val wx = basis.center.x + basis.t.x * ca + basis.b.x * sa
            val wy = basis.center.y + basis.t.y * ca + basis.b.y * sa
            val wz = basis.center.z + basis.t.z * ca + basis.b.z * sa
            val cw = m[3] * wx + m[7] * wy + m[11] * wz + m[15]
            if (cw <= CLIP_W_EPS) continue
            val invW = 1f / cw
            val px = ((m[0] * wx + m[4] * wy + m[8] * wz + m[12]) * invW * HALF + HALF) * basis.w
            val py = (HALF - (m[1] * wx + m[5] * wy + m[9] * wz + m[13]) * invW * HALF) * basis.h
            if (!started) {
                ringPath.moveTo(px, py)
                started = true
            } else {
                ringPath.lineTo(px, py)
            }
        }
        if (started) {
            drawPath(ringPath, color = color, style = Stroke(width = strokeWidth))
        }
    }

    override fun close() {
        closed = true
        pictures.close()
        overlayCache.invalidate()
        gpu?.close()
        gpu = null
        resources.clear()
    }

    private companion object {
        const val BYTES_PER_PIXEL = 4
        const val ATTEMPTS = 2

        /** So that a graphics card which stays broken doesn't hold up everything else at each movement. */
        val PAUSE_AFTER_GIVING_UP = 2.seconds
        const val RECT_STRIDE = 4
        const val EMA_KEEP = 0.85
        const val EMA_NEW = 0.15
        const val FPS_WINDOW_MS = 500.0
        const val MS_PER_SEC = 1000.0
        const val TENTHS_SCALE = 10.0
        const val TENTHS_DIV = 10
        const val RING_SEGMENTS = 40
        const val HALF = 0.5f
        const val CLIP_W_EPS = 1e-4f
        const val NORM_EPS = 1e-5f
        const val UP_LIMIT = 0.99f
        const val OUTER_STROKE_PX = 1.6f
        const val INNER_STROKE_PX = 1.1f
        const val INNER_MIN = 0.02f
        const val INNER_MAX = 0.98f
        const val INNER_ALPHA = 0.55f
        val IDLE_RING_COLOR = Color(0xCCBCB1F1)
        val STROKE_RING_COLOR = Color(0xFFE0D7FF)
        val INVERT_RING_COLOR = Color(0xCCF2B8B5)
        val RING_COS = FloatArray(RING_SEGMENTS + 1) { i -> cos((2.0 * PI * i) / RING_SEGMENTS).toFloat() }
        val RING_SIN = FloatArray(RING_SEGMENTS + 1) { i -> sin((2.0 * PI * i) / RING_SEGMENTS).toFloat() }
    }
}

private fun viewportGlow() = GpuGlowFrame(
    color = ViewportPalette.glow.let { floatArrayOf(it.red, it.green, it.blue, 1f) },
    center = floatArrayOf(ViewportPalette.GLOW_CENTER_X, ViewportPalette.GLOW_CENTER_Y),
    reach = ViewportPalette.GLOW_REACH,
)
