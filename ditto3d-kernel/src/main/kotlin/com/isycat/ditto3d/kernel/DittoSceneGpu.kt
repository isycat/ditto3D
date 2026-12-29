package com.isycat.ditto3d.kernel

import java.lang.foreign.Arena
import java.lang.foreign.MemorySegment
import java.lang.foreign.ValueLayout

class DittoSceneGpu internal constructor(private val scene: DittoScene) {
    val isAvailable: Boolean get() = scene.native.gpu.isAvailable

    fun createViewport(): DittoSceneGpuViewport? {
        val ptr = scene.native.gpu.createContext() ?: return null
        return DittoSceneGpuViewport(scene, ptr)
    }
}

/**
 * Hardware Vulkan (Windows/Linux) + Metal (macOS) offscreen 3D viewport backed by `dittomesh-gpu`
 * (`wgpu`), sharing zero-copy `DmScene` geometry directly inside Rust.
 */
class DittoSceneGpuViewport internal constructor(private val scene: DittoScene, internal var gpuPtr: MemorySegment) : AutoCloseable {
    internal val gpu = scene.native.gpu
    private var readbackArena: Arena? = null
    private var readbackSeg: MemorySegment = MemorySegment.NULL
    private var readbackCap: Int = 0
    private val fixedArena: Arena = Arena.ofShared()
    private val genSeg: MemorySegment = fixedArena.allocate(DittoMeshGpuNative.OVERLAY_GEN_LAYOUT)
    private val frameSeg: MemorySegment = fixedArena.allocate(DittoMeshGpuNative.FRAME_DESC_LAYOUT)
    private val ovSeg: MemorySegment = fixedArena.allocate(DittoMeshGpuNative.OVERLAY_DESC_LAYOUT)
    private var drawArena: Arena? = null
    private var drawSeg: MemorySegment = MemorySegment.NULL
    private var drawCap: Int = 0
    private var slotArena: Arena? = null
    private var slotSeg: MemorySegment = MemorySegment.NULL
    private var slotCap: Int = 0
    private val depthLinesStage = NativeFloatStage()
    private val overlayLinesStage = NativeFloatStage()
    private val depthPointsStage = NativeFloatStage()
    private val overlayPointsStage = NativeFloatStage()
    private val symPlanesStage = NativeFloatStage()
    private val depthTrisStage = NativeFloatStage()
    internal val rectStage = NativeIntStage()
    internal val texPixelStage = NativeIntStage()

    val backendName: String by lazy {
        if (gpuPtr == MemorySegment.NULL) "Unavailable" else gpu.backendName(gpuPtr)
    }

    fun syncMesh(meshId: Long): Boolean {
        val fn = gpu.dmGpuSyncMesh ?: return false
        if (gpuPtr == MemorySegment.NULL) return false
        return (fn.invokeExact(gpuPtr, scene.scenePtr, meshId) as Int) != 0
    }

    fun removeMesh(meshId: Long) {
        if (gpuPtr != MemorySegment.NULL) {
            gpu.dmGpuRemoveMesh?.invokeExact(gpuPtr, meshId)
        }
    }

    /** Says that a texture holds sRGB colour and not plain numbers. Call it before the first upload. */
    fun markColourTexture(texKey: Long) {
        if (gpuPtr != MemorySegment.NULL) {
            gpu.dmGpuMarkColourTexture?.invokeExact(gpuPtr, texKey)
        }
    }

    fun uploadTextureBgra(texKey: Long, width: Int, height: Int, pixelsArgb: IntArray, revision: Long): Boolean {
        val fn = gpu.dmGpuUploadTextureBgra ?: return false
        if (!canUploadTexture(texKey, width, height, pixelsArgb.size)) return false
        val count = width * height
        val seg = texPixelStage.stage(pixelsArgb, count)
        return (fn.invokeExact(gpuPtr, texKey, width, height, seg, revision) as Int) != 0
    }

    /** Zero-copy off-heap texture upload directly from a native ARGB `MemorySegment`. */
    fun uploadTextureBgraSegment(texKey: Long, width: Int, height: Int, pixelsSeg: MemorySegment, revision: Long): Boolean {
        val fn = gpu.dmGpuUploadTextureBgra ?: return false
        if (!canUploadSegment(texKey, width, height, pixelsSeg)) return false
        return (fn.invokeExact(gpuPtr, texKey, width, height, pixelsSeg, revision) as Int) != 0
    }

    fun uploadTextureRectBgra(texKey: Long, rect: GpuTextureRect, fullPixelsArgb: IntArray, revision: Long): Boolean {
        val fn = gpu.dmGpuUploadTextureRectBgra ?: return false
        if (!canUploadTexture(texKey, rect.fullWidth, rect.fullHeight, fullPixelsArgb.size)) return false
        val count = rect.fullWidth * rect.fullHeight
        val seg = texPixelStage.stage(fullPixelsArgb, count)
        val ok = fn.invokeExact(
            gpuPtr,
            texKey,
            rect.fullWidth,
            rect.fullHeight,
            rect.x,
            rect.y,
            rect.rw,
            rect.rh,
            seg,
            revision,
        ) as Int
        return ok != 0
    }

    /** Zero-copy off-heap sub-rect texture upload directly from a native ARGB `MemorySegment`. */
    fun uploadTextureRectBgraSegment(texKey: Long, rect: GpuTextureRect, fullPixelsSeg: MemorySegment, revision: Long): Boolean {
        val fn = gpu.dmGpuUploadTextureRectBgra ?: return false
        if (!canUploadSegment(texKey, rect.fullWidth, rect.fullHeight, fullPixelsSeg)) return false
        val ok = fn.invokeExact(
            gpuPtr,
            texKey,
            rect.fullWidth,
            rect.fullHeight,
            rect.x,
            rect.y,
            rect.rw,
            rect.rh,
            fullPixelsSeg,
            revision,
        ) as Int
        return ok != 0
    }

    fun removeTexture(texKey: Long) {
        if (gpuPtr != MemorySegment.NULL) {
            gpu.dmGpuRemoveTexture?.invokeExact(gpuPtr, texKey)
        }
    }

    fun renderFrame(spec: GpuFrameSpec, draws: List<GpuMeshDrawSpec>, overlays: GpuOverlayVerts, outBgra: ByteArray): Int {
        val needed = spec.width.coerceAtLeast(1) * spec.height.coerceAtLeast(1) * BYTES_PER_PIXEL
        if (outBgra.size < needed) return -1
        ensureReadbackBuffer(needed)
        val written = renderFrameToSegment(spec, draws, overlays, readbackSeg, readbackCap)
        if (written > 0) {
            MemorySegment.copy(readbackSeg, ValueLayout.JAVA_BYTE, 0L, outBgra, 0, written)
        }
        return written
    }

    /** Zero-allocation render straight into a native pixel buffer address (e.g., Skia Bitmap ring slot). */
    fun renderFrameToAddress(
        spec: GpuFrameSpec,
        draws: List<GpuMeshDrawSpec>,
        overlays: GpuOverlayVerts,
        dstAddress: Long,
        dstCap: Int,
        pipelined: Boolean = false,
    ): Int {
        if (dstAddress == 0L || dstCap <= 0) return -1
        val dstSeg = MemorySegment.ofAddress(dstAddress).reinterpret(dstCap.toLong())
        return renderFrameToSegment(spec, draws, overlays, dstSeg, dstCap, pipelined)
    }

    private fun renderFrameToSegment(
        spec: GpuFrameSpec,
        draws: List<GpuMeshDrawSpec>,
        overlays: GpuOverlayVerts,
        dstSeg: MemorySegment,
        dstCap: Int,
        pipelined: Boolean = false,
    ): Int {
        val fn = (if (pipelined) gpu.dmGpuRenderFramePipelined else null) ?: gpu.dmGpuRenderFrame ?: return -1
        if (gpuPtr == MemorySegment.NULL) return -1
        val needed = spec.width.coerceAtLeast(1) * spec.height.coerceAtLeast(1) * BYTES_PER_PIXEL
        if (dstCap < needed) return -1
        val setGens = gpu.dmGpuSetOverlayGenerations
        if (setGens != null) {
            val g = overlays.generations
            genSeg.set(ValueLayout.JAVA_LONG, GEN_OFF_DEPTH_LINES, g.depthLines)
            genSeg.set(ValueLayout.JAVA_LONG, GEN_OFF_OVERLAY_LINES, g.overlayLines)
            genSeg.set(ValueLayout.JAVA_LONG, GEN_OFF_DEPTH_POINTS, g.depthPoints)
            genSeg.set(ValueLayout.JAVA_LONG, GEN_OFF_OVERLAY_POINTS, g.overlayPoints)
            genSeg.set(ValueLayout.JAVA_LONG, GEN_OFF_SYM_PLANES, g.symPlanes)
            genSeg.set(ValueLayout.JAVA_LONG, GEN_OFF_DEPTH_TRIS, g.depthTris)
            setGens.invokeExact(gpuPtr, genSeg)
        }
        writeFrameDesc(frameSeg, spec)
        val drawsPtr = writeMeshDraws(draws)
        writeOverlays(overlays)
        return fn.invokeExact(
            gpuPtr,
            scene.scenePtr,
            frameSeg,
            drawsPtr,
            draws.size,
            ovSeg,
            dstSeg,
            dstCap,
        ) as Int
    }

    private fun ensureReadbackBuffer(neededBytes: Int) {
        if (neededBytes <= readbackCap && readbackSeg != MemorySegment.NULL) return
        readbackArena?.close()
        val arena = Arena.ofShared()
        readbackArena = arena
        readbackSeg = arena.allocate(neededBytes.toLong())
        readbackCap = neededBytes
    }

    private fun writeFrameDesc(seg: MemorySegment, spec: GpuFrameSpec) {
        val cam = spec.camera
        val grid = spec.grid
        val palette = spec.palette
        val flags = spec.flags
        var off = 0L
        seg.set(ValueLayout.JAVA_INT, off, spec.width.coerceAtLeast(1))
        off += INT_BYTES
        seg.set(ValueLayout.JAVA_INT, off, spec.height.coerceAtLeast(1))
        off += INT_BYTES
        off = putFloats(seg, off, cam.viewProj, MAT4_LEN)
        off = putFloats(seg, off, cam.pos, VEC3_LEN)
        seg.set(ValueLayout.JAVA_INT, off, if (cam.ortho) 1 else 0)
        off += INT_BYTES
        off = putFloats(seg, off, cam.basis.viewDir, VEC3_LEN)
        seg.set(ValueLayout.JAVA_FLOAT, off, cam.distance)
        off += FLOAT_BYTES
        off = putFloats(seg, off, cam.basis.right, VEC3_LEN)
        seg.set(ValueLayout.JAVA_FLOAT, off, grid.minorStep)
        off += FLOAT_BYTES
        off = putFloats(seg, off, cam.basis.up, VEC3_LEN)
        seg.set(ValueLayout.JAVA_FLOAT, off, grid.fadeRadius)
        off += FLOAT_BYTES
        off = putFloats(seg, off, grid.halfSize, VEC2_LEN)
        off = putFloats(seg, off, grid.centerXz, VEC2_LEN)
        seg.set(ValueLayout.JAVA_INT, off, flags.shadingMode)
        off += INT_BYTES
        seg.set(ValueLayout.JAVA_INT, off, flags.channelSolo)
        off += INT_BYTES
        seg.set(ValueLayout.JAVA_INT, off, if (flags.showGrid) 1 else 0)
        off += INT_BYTES
        seg.set(ValueLayout.JAVA_INT, off, if (flags.bloom) 1 else 0)
        off += INT_BYTES
        off = putFloats(seg, off, palette.topColor, VEC4_LEN)
        off = putFloats(seg, off, palette.bottomColor, VEC4_LEN)
        off = putFloats(seg, off, palette.outlineColor, VEC4_LEN)
        off = putFloats(seg, off, palette.gridLineColor, VEC4_LEN)
        off = putFloats(seg, off, palette.gridAxisXColor, VEC4_LEN)
        putFloats(seg, off, palette.gridAxisZColor, VEC4_LEN)
    }

    private fun ensureDrawBuffers(drawCount: Int, totalSlots: Int) {
        if (drawCount > drawCap || drawSeg == MemorySegment.NULL) {
            drawArena?.close()
            val nextCap = maxOf(drawCount, (drawCap * 2).coerceAtLeast(MIN_DRAW_CAP))
            val arena = Arena.ofShared()
            drawArena = arena
            drawSeg = arena.allocate(DittoMeshGpuNative.MESH_DRAW_LAYOUT, nextCap.toLong())
            drawCap = nextCap
        }
        if (totalSlots > slotCap || (totalSlots > 0 && slotSeg == MemorySegment.NULL)) {
            slotArena?.close()
            val nextCap = maxOf(totalSlots, (slotCap * 2).coerceAtLeast(MIN_DRAW_CAP))
            val arena = Arena.ofShared()
            slotArena = arena
            slotSeg = arena.allocate(DittoMeshGpuNative.MATERIAL_SLOT_LAYOUT, nextCap.toLong())
            slotCap = nextCap
        }
    }

    private fun writeMeshDraws(draws: List<GpuMeshDrawSpec>): MemorySegment {
        if (draws.isEmpty()) return MemorySegment.NULL
        val totalSlots = draws.sumOf { it.slots.size }
        ensureDrawBuffers(draws.size, totalSlots)
        val drawStride = DittoMeshGpuNative.MESH_DRAW_LAYOUT.byteSize()
        val slotStride = DittoMeshGpuNative.MATERIAL_SLOT_LAYOUT.byteSize()
        var slotCursor = 0L
        for (i in draws.indices) {
            val d = draws[i]
            val base = i.toLong() * drawStride
            val slotsPtr = if (d.slots.isNotEmpty()) {
                val startByte = slotCursor * slotStride
                for (s in d.slots.indices) {
                    val slot = d.slots[s]
                    val sb = (slotCursor + s.toLong()) * slotStride
                    slotSeg.set(ValueLayout.JAVA_LONG, sb + SLOT_OFF_BASE, slot.baseTexKey)
                    slotSeg.set(ValueLayout.JAVA_LONG, sb + SLOT_OFF_AORM, slot.aormTexKey)
                    slotSeg.set(ValueLayout.JAVA_LONG, sb + SLOT_OFF_EMISSIVE, slot.emissiveTexKey)
                    slotSeg.set(ValueLayout.JAVA_LONG, sb + SLOT_OFF_NORMAL, slot.normalTexKey)
                    slotSeg.set(ValueLayout.JAVA_LONG, sb + SLOT_OFF_OPENPBR, slot.openPbrTexKey)
                    slotSeg.set(ValueLayout.JAVA_INT, sb + SLOT_OFF_UDIM_COLS, slot.udimCols)
                    slotSeg.set(ValueLayout.JAVA_INT, sb + SLOT_OFF_UDIM_ROWS, slot.udimRows)
                }
                slotCursor += d.slots.size.toLong()
                slotSeg.asSlice(startByte, d.slots.size.toLong() * slotStride)
            } else {
                MemorySegment.NULL
            }
            drawSeg.set(ValueLayout.JAVA_LONG, base + DRAW_OFF_MESH_ID, d.meshId)
            drawSeg.set(ValueLayout.JAVA_INT, base + DRAW_OFF_SELECTED, if (d.selected) 1 else 0)
            drawSeg.set(ValueLayout.JAVA_FLOAT, base + DRAW_OFF_OPACITY, d.opacity)
            drawSeg.set(ValueLayout.ADDRESS, base + DRAW_OFF_SLOTS_PTR, slotsPtr)
            drawSeg.set(ValueLayout.JAVA_INT, base + DRAW_OFF_SLOT_COUNT, d.slots.size)
            drawSeg.set(ValueLayout.JAVA_INT, base + DRAW_OFF_PAD, 0)
        }
        return drawSeg
    }

    private fun writeOverlays(overlays: GpuOverlayVerts) {
        val g = overlays.generations
        ovSeg.set(ValueLayout.ADDRESS, OV_OFF_DEPTH_LINES, depthLinesStage.stage(overlays.depthLineVerts, g.depthLines))
        ovSeg.set(ValueLayout.ADDRESS, OV_OFF_OVERLAY_LINES, overlayLinesStage.stage(overlays.overlayLineVerts, g.overlayLines))
        ovSeg.set(ValueLayout.ADDRESS, OV_OFF_DEPTH_POINTS, depthPointsStage.stage(overlays.depthPointVerts, g.depthPoints))
        ovSeg.set(ValueLayout.ADDRESS, OV_OFF_OVERLAY_POINTS, overlayPointsStage.stage(overlays.overlayPointVerts, g.overlayPoints))
        ovSeg.set(ValueLayout.ADDRESS, OV_OFF_SYM_PLANES, symPlanesStage.stage(overlays.symPlaneVerts, g.symPlanes))
        ovSeg.set(ValueLayout.ADDRESS, OV_OFF_DEPTH_TRIS, depthTrisStage.stage(overlays.depthTriVerts, g.depthTris))
        ovSeg.set(ValueLayout.JAVA_INT, OV_OFF_DEPTH_LINE_CNT, overlays.depthLineVerts.size / FLOATS_PER_LINE_VERT)
        ovSeg.set(ValueLayout.JAVA_INT, OV_OFF_OVERLAY_LINE_CNT, overlays.overlayLineVerts.size / FLOATS_PER_LINE_VERT)
        ovSeg.set(ValueLayout.JAVA_INT, OV_OFF_DEPTH_POINT_CNT, overlays.depthPointVerts.size / FLOATS_PER_POINT_VERT)
        ovSeg.set(ValueLayout.JAVA_INT, OV_OFF_OVERLAY_POINT_CNT, overlays.overlayPointVerts.size / FLOATS_PER_POINT_VERT)
        ovSeg.set(ValueLayout.JAVA_INT, OV_OFF_SYM_PLANE_CNT, overlays.symPlaneVerts.size / FLOATS_PER_SYM_VERT)
        ovSeg.set(ValueLayout.JAVA_INT, OV_OFF_DEPTH_TRI_CNT, overlays.depthTriVerts.size / FLOATS_PER_LINE_VERT)
    }

    private fun putFloats(seg: MemorySegment, offset: Long, src: FloatArray, count: Int): Long {
        MemorySegment.copy(src, 0, seg, ValueLayout.JAVA_FLOAT, offset, count)
        return offset + count.toLong() * FLOAT_BYTES
    }

    override fun close() {
        val ptr = gpuPtr
        gpuPtr = MemorySegment.NULL
        if (ptr != MemorySegment.NULL) {
            gpu.destroyContext(ptr)
        }
        depthLinesStage.close()
        overlayLinesStage.close()
        depthPointsStage.close()
        overlayPointsStage.close()
        symPlanesStage.close()
        depthTrisStage.close()
        rectStage.close()
        texPixelStage.close()
        drawArena?.close()
        drawArena = null
        drawSeg = MemorySegment.NULL
        drawCap = 0
        slotArena?.close()
        slotArena = null
        slotSeg = MemorySegment.NULL
        slotCap = 0
        if (fixedArena.scope().isAlive) {
            fixedArena.close()
        }
        readbackArena?.close()
        readbackArena = null
        readbackSeg = MemorySegment.NULL
        readbackCap = 0
    }

    private companion object {
        const val MIN_DRAW_CAP = 16
        const val BYTES_PER_PIXEL = 4
        const val INT_BYTES = 4L
        const val FLOAT_BYTES = 4L
        const val MAT4_LEN = 16
        const val VEC2_LEN = 2
        const val VEC3_LEN = 3
        const val VEC4_LEN = 4
        const val FLOATS_PER_LINE_VERT = 7
        const val FLOATS_PER_POINT_VERT = 10
        const val FLOATS_PER_SYM_VERT = 12

        const val SLOT_OFF_BASE = 0L
        const val SLOT_OFF_AORM = 8L
        const val SLOT_OFF_EMISSIVE = 16L
        const val SLOT_OFF_NORMAL = 24L
        const val SLOT_OFF_OPENPBR = 32L
        const val SLOT_OFF_UDIM_COLS = 40L
        const val SLOT_OFF_UDIM_ROWS = 44L

        const val DRAW_OFF_MESH_ID = 0L
        const val DRAW_OFF_SELECTED = 8L
        const val DRAW_OFF_OPACITY = 12L
        const val DRAW_OFF_SLOTS_PTR = 16L
        const val DRAW_OFF_SLOT_COUNT = 24L
        const val DRAW_OFF_PAD = 28L

        const val OV_OFF_DEPTH_LINES = 0L
        const val OV_OFF_OVERLAY_LINES = 8L
        const val OV_OFF_DEPTH_POINTS = 16L
        const val OV_OFF_OVERLAY_POINTS = 24L
        const val OV_OFF_SYM_PLANES = 32L
        const val OV_OFF_DEPTH_TRIS = 40L
        const val OV_OFF_DEPTH_LINE_CNT = 48L
        const val OV_OFF_OVERLAY_LINE_CNT = 52L
        const val OV_OFF_DEPTH_POINT_CNT = 56L
        const val OV_OFF_OVERLAY_POINT_CNT = 60L
        const val OV_OFF_SYM_PLANE_CNT = 64L
        const val OV_OFF_DEPTH_TRI_CNT = 68L

        const val GEN_OFF_DEPTH_LINES = 0L
        const val GEN_OFF_OVERLAY_LINES = 8L
        const val GEN_OFF_DEPTH_POINTS = 16L
        const val GEN_OFF_OVERLAY_POINTS = 24L
        const val GEN_OFF_SYM_PLANES = 32L
        const val GEN_OFF_DEPTH_TRIS = 40L
    }
}

private const val STAT_OFF_FRAMES_SUBMITTED = 0L
private const val STAT_OFF_FRAMES_READ_BACK = 8L
private const val STAT_OFF_BLOCKING_WAITS = 16L
private const val STAT_OFF_VBO_BYTES = 24L
private const val STAT_OFF_VBO_PARTIAL = 32L
private const val STAT_OFF_VBO_FULL = 40L
private const val STAT_OFF_IBO_UPLOADS = 48L
private const val STAT_OFF_OV_HASH_BYTES = 56L
private const val STAT_OFF_OV_UPLOAD_BYTES = 64L
private const val STAT_OFF_OV_UPLOAD_COUNT = 72L
private const val STAT_OFF_MESH_BG_CREATES = 80L

/** Drains any in-flight pipelined staging slot straight into [dstAddress], returning bytes written. */
fun DittoSceneGpuViewport.flushReadbackToAddress(dstAddress: Long, dstCap: Int): Int {
    val fn = gpu.dmGpuFlushReadback ?: return 0
    if (gpuPtr == MemorySegment.NULL || dstAddress == 0L || dstCap <= 0) return 0
    val dstSeg = MemorySegment.ofAddress(dstAddress).reinterpret(dstCap.toLong())
    return fn.invokeExact(gpuPtr, dstSeg, dstCap) as Int
}

fun DittoSceneGpuViewport.stats(reset: Boolean = false): GpuViewportStats {
    val fn = gpu.dmGpuGetStats
    val res = if (fn == null || gpuPtr == MemorySegment.NULL) {
        GpuViewportStats()
    } else {
        Arena.ofConfined().use { arena ->
            val seg = arena.allocate(DittoMeshGpuNative.VIEWPORT_STATS_LAYOUT)
            val ok = (fn.invokeExact(gpuPtr, seg) as Int) != 0
            if (!ok) GpuViewportStats() else decodeGpuViewportStats(seg)
        }
    }
    if (reset && gpuPtr != MemorySegment.NULL) {
        val resetFn = gpu.dmGpuResetStats
        if (resetFn != null) {
            resetFn.invokeExact(gpuPtr)
        }
    }
    return res
}

private fun decodeGpuViewportStats(seg: MemorySegment): GpuViewportStats = GpuViewportStats(
    framesSubmitted = seg.get(ValueLayout.JAVA_LONG, STAT_OFF_FRAMES_SUBMITTED),
    framesReadBack = seg.get(ValueLayout.JAVA_LONG, STAT_OFF_FRAMES_READ_BACK),
    blockingWaitCount = seg.get(ValueLayout.JAVA_LONG, STAT_OFF_BLOCKING_WAITS),
    vboBytesUploaded = seg.get(ValueLayout.JAVA_LONG, STAT_OFF_VBO_BYTES),
    vboPartialUploads = seg.get(ValueLayout.JAVA_LONG, STAT_OFF_VBO_PARTIAL),
    vboFullUploads = seg.get(ValueLayout.JAVA_LONG, STAT_OFF_VBO_FULL),
    iboUploads = seg.get(ValueLayout.JAVA_LONG, STAT_OFF_IBO_UPLOADS),
    overlayHashBytes = seg.get(ValueLayout.JAVA_LONG, STAT_OFF_OV_HASH_BYTES),
    overlayUploadBytes = seg.get(ValueLayout.JAVA_LONG, STAT_OFF_OV_UPLOAD_BYTES),
    overlayUploadCount = seg.get(ValueLayout.JAVA_LONG, STAT_OFF_OV_UPLOAD_COUNT),
    meshBgCreates = seg.get(ValueLayout.JAVA_LONG, STAT_OFF_MESH_BG_CREATES),
)

internal fun DittoSceneGpuViewport.canUploadSegment(texKey: Long, width: Int, height: Int, seg: MemorySegment): Boolean {
    val ready = gpuPtr != MemorySegment.NULL && texKey != 0L
    val validDims = width > 0 && height > 0
    val neededBytes = width.toLong() * height.toLong() * Int.SIZE_BYTES
    val hasBytes = seg != MemorySegment.NULL && seg.byteSize() >= neededBytes
    return ready && validDims && hasBytes
}

internal fun DittoSceneGpuViewport.canUploadTexture(texKey: Long, width: Int, height: Int, pixelCount: Int): Boolean {
    val ready = gpuPtr != MemorySegment.NULL && texKey != 0L
    return ready && width > 0 && height > 0 && pixelCount >= width * height
}

private class NativeFloatStage {
    private var arena: Arena? = null
    private var seg: MemorySegment = MemorySegment.NULL
    private var capFloats: Int = 0
    private var lastGen: Long = 0L
    private var lastLen: Int = -1

    fun stage(arr: FloatArray, generation: Long): MemorySegment {
        val len = arr.size
        if (len == 0) {
            lastGen = 0L
            lastLen = 0
            return MemorySegment.NULL
        }
        val unchanged = generation != 0L && generation == lastGen && len == lastLen
        if (unchanged && seg != MemorySegment.NULL) {
            return seg
        }
        if (len > capFloats || seg == MemorySegment.NULL) {
            arena?.close()
            val nextCap = maxOf(len, (capFloats * 2).coerceAtLeast(MIN_STAGE_FLOATS))
            val newArena = Arena.ofShared()
            arena = newArena
            seg = newArena.allocate(ValueLayout.JAVA_FLOAT, nextCap.toLong())
            capFloats = nextCap
        }
        MemorySegment.copy(arr, 0, seg, ValueLayout.JAVA_FLOAT, 0L, len)
        lastGen = generation
        lastLen = len
        return seg
    }

    fun close() {
        arena?.close()
        arena = null
        seg = MemorySegment.NULL
        capFloats = 0
        lastGen = 0L
        lastLen = -1
    }

    private companion object {
        const val MIN_STAGE_FLOATS = 1024
    }
}

internal class NativeIntStage {
    private var arena: Arena? = null
    private var seg: MemorySegment = MemorySegment.NULL
    private var capInts: Int = 0

    fun stage(arr: IntArray, count: Int): MemorySegment {
        if (count <= 0) return MemorySegment.NULL
        if (count > capInts || seg == MemorySegment.NULL) {
            arena?.close()
            val nextCap = maxOf(count, (capInts * 2).coerceAtLeast(MIN_STAGE_INTS))
            val newArena = Arena.ofShared()
            arena = newArena
            seg = newArena.allocate(ValueLayout.JAVA_INT, nextCap.toLong())
            capInts = nextCap
        }
        MemorySegment.copy(arr, 0, seg, ValueLayout.JAVA_INT, 0L, count)
        return seg
    }

    fun close() {
        arena?.close()
        arena = null
        seg = MemorySegment.NULL
        capInts = 0
    }

    private companion object {
        const val MIN_STAGE_INTS = 256
    }
}
