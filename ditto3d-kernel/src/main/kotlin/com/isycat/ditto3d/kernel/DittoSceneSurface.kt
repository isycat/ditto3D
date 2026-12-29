package com.isycat.ditto3d.kernel

import java.lang.foreign.Arena
import java.lang.foreign.MemorySegment
import java.lang.foreign.ValueLayout

data class SurfaceBounds(val min: FloatArray, val max: FloatArray)

class SurfaceRenderView(
    val moonshineVertices: MemorySegment,
    val triIndices: MemorySegment,
    val triMaterialSlots: MemorySegment,
    val counts: SurfaceCounts,
    val bounds: SurfaceBounds,
    val generations: RenderGenerations,
    val consumeDirtyRanges: (() -> IntArray?)? = null,
) {
    val vertexCount: Int get() = counts.vertexCount
    val triCount: Int get() = counts.triCount
    val materialCount: Int get() = counts.materialCount
    val boundsMin: FloatArray get() = bounds.min
    val boundsMax: FloatArray get() = bounds.max
}

data class SurfaceCounts(val vertexCount: Int, val triCount: Int, val materialCount: Int)

class UvOverlayView(val uvEdgePairs: MemorySegment, val uvEdgeFlags: MemorySegment, val edgeCount: Int)

class TriToFaceView(val triToFace: MemorySegment, val count: Int)

data class MeshAuditStats(
    val vertexCount: Int,
    val edgeCount: Int,
    val faceCount: Int,
    val triCount: Int,
    val boundaryEdges: Int,
    val nonManifoldEdges: Int,
    val isWatertight: Boolean,
    val surfaceArea: Float,
    val signedVolume: Float,
    val materialCount: Int,
)

data class NativeBoneInfo(val index: Int, val name: String, val parent: Int, val head: FloatArray, val tail: FloatArray, val roll: Float)

data class NativeModifierInfo(val index: Int, val kind: Int, val enabled: Boolean, val name: String)

data class NativeMaterialLayerInfo(
    val id: Int,
    val kind: Int,
    val visible: Boolean,
    val opacity: Float,
    val blendMode: Int,
    val name: String,
    val channelMask: Int = 0x7F,
    val hasMask: Boolean = false,
)

data class DecodedRgba8Image(val width: Int, val height: Int, val argbPixels: IntArray)

class D3dSceneImportResult(val meshIds: LongArray, val rigs: List<DittoSceneRig>)

fun DittoSceneSurface.isVisible(meshId: Long): Boolean =
    (scene.native.surface.dmMeshGetVisible.invokeExact(scene.scenePtr, meshId) as Int) != 0

/**
 * High-level Kotlin wrapper over `dittomesh` 8467ac4+ surface rendering, seam-clean UV overlay,
 * material names, diagnostics, audit stats, undo labels, NDC picking, and modifier stack.
 */
class DittoSceneSurface internal constructor(internal val scene: DittoScene) {
    private val surfaceStruct: MemorySegment = scene.scratchArena.allocate(DittoMeshSurfaceNative.SURFACE_RENDER_VIEW_LAYOUT)
    private val uvStruct: MemorySegment = scene.scratchArena.allocate(DittoMeshSurfaceNative.UV_OVERLAY_VIEW_LAYOUT)
    private val statsStruct: MemorySegment = scene.scratchArena.allocate(DittoMeshSurfaceNative.MESH_STATS_LAYOUT)
    private val dirtyRangeBuf: MemorySegment = scene.scratchArena.allocate(MAX_DIRTY_RANGES.toLong() * DIRTY_RANGE_BYTES)
    private val triCountBuf: MemorySegment = scene.scratchArena.allocate(ValueLayout.JAVA_INT)
    private val textBuf: MemorySegment = scene.scratchArena.allocate(TEXT_CAP.toLong())

    fun lastError(): String {
        val len = scene.native.surface.dmLastErrorLen.invokeExact() as Int
        if (len <= 0) return ""
        val cap = minOf(len + 1, TEXT_CAP)
        val copied = scene.native.surface.dmLastErrorCopy.invokeExact(textBuf, cap) as Int
        return readUtf8(textBuf, copied)
    }

    fun syncSurfaceRenderView(meshId: Long): SurfaceRenderView {
        val ok = scene.native.surface.dmMeshSyncSurfaceRenderView.invokeExact(scene.scenePtr, meshId, surfaceStruct) as Int
        check(ok == 1) { "Failed to sync surface render view for mesh $meshId: ${lastError()}" }

        val vCount = surfaceStruct.get(ValueLayout.JAVA_INT, SRV_VERTEX_COUNT)
        val tCount = surfaceStruct.get(ValueLayout.JAVA_INT, SRV_TRI_COUNT)
        val mCount = surfaceStruct.get(ValueLayout.JAVA_INT, SRV_MATERIAL_COUNT)

        val vertsPtr = surfaceStruct.get(ValueLayout.ADDRESS, SRV_VERTICES)
            .reinterpret(vCount.toLong() * DittoMeshNative.MOONSHINE_VERTEX_BYTES)
        val trisPtr = surfaceStruct.get(ValueLayout.ADDRESS, SRV_TRI_INDICES)
            .reinterpret(tCount.toLong() * TRI_INDEX_BYTES)
        val slotsPtr = surfaceStruct.get(ValueLayout.ADDRESS, SRV_TRI_SLOTS)
            .reinterpret(tCount.toLong() * DittoScene.INT_BYTES)

        val minArr = floatArrayOf(
            surfaceStruct.get(ValueLayout.JAVA_FLOAT, SRV_BOUNDS_MIN),
            surfaceStruct.get(ValueLayout.JAVA_FLOAT, SRV_BOUNDS_MIN + FLOAT_STEP),
            surfaceStruct.get(ValueLayout.JAVA_FLOAT, SRV_BOUNDS_MIN + FLOAT_STEP * 2L),
        )
        val maxArr = floatArrayOf(
            surfaceStruct.get(ValueLayout.JAVA_FLOAT, SRV_BOUNDS_MAX),
            surfaceStruct.get(ValueLayout.JAVA_FLOAT, SRV_BOUNDS_MAX + FLOAT_STEP),
            surfaceStruct.get(ValueLayout.JAVA_FLOAT, SRV_BOUNDS_MAX + FLOAT_STEP * 2L),
        )
        return SurfaceRenderView(
            moonshineVertices = vertsPtr,
            triIndices = trisPtr,
            triMaterialSlots = slotsPtr,
            counts = SurfaceCounts(vertexCount = vCount, triCount = tCount, materialCount = mCount),
            bounds = SurfaceBounds(min = minArr, max = maxArr),
            generations = RenderGenerations(
                geometry = surfaceStruct.get(ValueLayout.JAVA_LONG, SRV_GEOM_GEN),
                topology = surfaceStruct.get(ValueLayout.JAVA_LONG, SRV_TOPO_GEN),
                attribute = surfaceStruct.get(ValueLayout.JAVA_LONG, SRV_ATTR_GEN),
            ),
            consumeDirtyRanges = { consumeSurfaceDirtyRanges(scene, dirtyRangeBuf, meshId) },
        )
    }

    fun syncUvOverlay(meshId: Long): UvOverlayView {
        val ok = scene.native.surface.dmMeshSyncUvOverlay.invokeExact(scene.scenePtr, meshId, uvStruct) as Int
        check(ok == 1) { "Failed to sync UV overlay for mesh $meshId: ${lastError()}" }
        val edgeCount = uvStruct.get(ValueLayout.JAVA_INT, UV_EDGE_COUNT)
        val pairs = uvStruct.get(ValueLayout.ADDRESS, UV_EDGE_PAIRS).reinterpret(edgeCount.toLong() * UV_PAIR_BYTES)
        val flags = uvStruct.get(ValueLayout.ADDRESS, UV_EDGE_FLAGS).reinterpret(edgeCount.toLong())
        return UvOverlayView(pairs, flags, edgeCount)
    }

    fun triToFace(meshId: Long): TriToFaceView {
        val ptr = scene.native.surface.dmMeshTriToFace.invokeExact(scene.scenePtr, meshId, triCountBuf) as MemorySegment
        val count = triCountBuf.get(ValueLayout.JAVA_INT, 0L)
        val seg = if (ptr.address() == 0L || count <= 0) MemorySegment.NULL else ptr.reinterpret(count.toLong() * DittoScene.INT_BYTES)
        return TriToFaceView(seg, count.coerceAtLeast(0))
    }

    fun materialNames(meshId: Long): List<String> {
        val count = scene.native.surface.dmMeshMaterialCount.invokeExact(scene.scenePtr, meshId) as Int
        if (count <= 0) return emptyList()
        return List(count) { slot ->
            val len = scene.native.surface.dmMeshMaterialName.invokeExact(scene.scenePtr, meshId, slot, textBuf, TEXT_CAP) as Int
            readUtf8(textBuf, len)
        }
    }

    fun meshName(meshId: Long): String {
        val len = scene.native.surface.dmMeshGetName.invokeExact(scene.scenePtr, meshId, textBuf, TEXT_CAP) as Int
        return readUtf8(textBuf, len)
    }

    fun setMeshName(meshId: Long, name: String): Boolean = Arena.ofConfined().use { arena ->
        val bytes = name.toByteArray(Charsets.UTF_8)
        val seg = arena.allocate(bytes.size.toLong().coerceAtLeast(1L))
        if (bytes.isNotEmpty()) MemorySegment.copy(bytes, 0, seg, ValueLayout.JAVA_BYTE, 0L, bytes.size)
        (scene.native.surface.dmMeshSetName.invokeExact(scene.scenePtr, meshId, seg, bytes.size.toLong()) as Int) != 0
    }

    fun auditStats(meshId: Long): MeshAuditStats {
        val ok = scene.native.surface.dmMeshAuditStats.invokeExact(scene.scenePtr, meshId, statsStruct) as Int
        check(ok == 1) { "Failed to audit mesh $meshId: ${lastError()}" }
        return MeshAuditStats(
            vertexCount = statsStruct.get(ValueLayout.JAVA_INT, ST_VERTS),
            edgeCount = statsStruct.get(ValueLayout.JAVA_INT, ST_EDGES),
            faceCount = statsStruct.get(ValueLayout.JAVA_INT, ST_FACES),
            triCount = statsStruct.get(ValueLayout.JAVA_INT, ST_TRIS),
            boundaryEdges = statsStruct.get(ValueLayout.JAVA_INT, ST_BOUNDARY),
            nonManifoldEdges = statsStruct.get(ValueLayout.JAVA_INT, ST_NON_MANIFOLD),
            isWatertight = statsStruct.get(ValueLayout.JAVA_INT, ST_WATERTIGHT) != 0,
            surfaceArea = statsStruct.get(ValueLayout.JAVA_FLOAT, ST_AREA),
            signedVolume = statsStruct.get(ValueLayout.JAVA_FLOAT, ST_VOLUME),
            materialCount = statsStruct.get(ValueLayout.JAVA_INT, ST_MAT_COUNT),
        )
    }

    fun historyLabels(meshId: Long, redo: Boolean = false): List<String> {
        val count = if (redo) {
            scene.native.surface.dmMeshRedoCount.invokeExact(scene.scenePtr, meshId) as Int
        } else {
            scene.native.surface.dmMeshUndoCount.invokeExact(scene.scenePtr, meshId) as Int
        }
        val handle = if (redo) scene.native.surface.dmMeshRedoLabel else scene.native.surface.dmMeshUndoLabel
        return List(count.coerceAtLeast(0)) { i ->
            val len = handle.invokeExact(scene.scenePtr, meshId, i, textBuf, TEXT_CAP) as Int
            readUtf8(textBuf, len)
        }
    }

    fun pickElementNdc(meshId: Long, viewProj16: FloatArray, ndcX: Float, ndcY: Float, maxDist: Float, edge: Boolean = false): Int {
        scene.writeMat4(viewProj16)
        val handle = if (edge) scene.native.surface.dmMeshPickEdgeNdc else scene.native.surface.dmMeshPickVertexNdc
        return handle.invokeExact(scene.scenePtr, meshId, scene.mat4Buf, ndcX, ndcY, maxDist) as Int
    }

    private fun readUtf8(seg: MemorySegment, len: Int): String {
        if (len <= 0) return ""
        val bytes = seg.asSlice(0L, len.toLong()).toArray(ValueLayout.JAVA_BYTE)
        return String(bytes, Charsets.UTF_8)
    }

    private companion object {
        const val TEXT_CAP = 512
        const val FLOAT_STEP = 4L
        const val TRI_INDEX_BYTES = 12L
        const val UV_PAIR_BYTES = 16L
        const val DIRTY_RANGE_BYTES = 8L
        const val MAX_DIRTY_RANGES = 128

        const val SRV_VERTICES = 0L
        const val SRV_TRI_INDICES = 8L
        const val SRV_TRI_SLOTS = 16L
        const val SRV_VERTEX_COUNT = 24L
        const val SRV_TRI_COUNT = 28L
        const val SRV_MATERIAL_COUNT = 32L
        const val SRV_BOUNDS_MIN = 40L
        const val SRV_BOUNDS_MAX = 52L
        const val SRV_GEOM_GEN = 64L
        const val SRV_TOPO_GEN = 72L
        const val SRV_ATTR_GEN = 80L

        const val UV_EDGE_PAIRS = 0L
        const val UV_EDGE_FLAGS = 8L
        const val UV_EDGE_COUNT = 16L

        const val ST_VERTS = 0L
        const val ST_EDGES = 4L
        const val ST_FACES = 8L
        const val ST_TRIS = 12L
        const val ST_BOUNDARY = 16L
        const val ST_NON_MANIFOLD = 20L
        const val ST_WATERTIGHT = 28L
        const val ST_AREA = 32L
        const val ST_VOLUME = 36L
        const val ST_MAT_COUNT = 40L
    }
}

private fun consumeSurfaceDirtyRanges(scene: DittoScene, dirtyRangeBuf: MemorySegment, meshId: Long): IntArray? {
    val count = scene.native.surface.dmMeshSurfaceConsumeDirtyRanges.invokeExact(
        scene.scenePtr,
        meshId,
        dirtyRangeBuf,
        SURFACE_MAX_DIRTY_RANGES,
    ) as Int
    if (count < 0) return null
    if (count == 0) return IntArray(0)
    val out = IntArray(count * 2)
    for (i in 0 until count) {
        val base = i.toLong() * SURFACE_DIRTY_RANGE_BYTES
        out[i * 2] = dirtyRangeBuf.get(ValueLayout.JAVA_INT, base)
        out[i * 2 + 1] = dirtyRangeBuf.get(ValueLayout.JAVA_INT, base + SURFACE_INT_STEP)
    }
    return out
}

private const val SURFACE_INT_STEP = 4L
private const val SURFACE_DIRTY_RANGE_BYTES = 8L
private const val SURFACE_MAX_DIRTY_RANGES = 128

/**
 * Fast native PNG decoder backed by `dm_image_decode_png_rgba8` (no AWT `ImageIO.read`).
 */
object DittoNativeImages {
    @Volatile
    private var sharedNative: DittoMeshNative? = null

    private fun native(): DittoMeshNative = sharedNative ?: synchronized(this) {
        sharedNative ?: DittoMeshNative(DittoMeshLibrary.locate()).also { sharedNative = it }
    }

    fun decodePngArgb(pngBytes: ByteArray): DecodedRgba8Image? {
        if (pngBytes.isEmpty()) return null
        val n = native()
        return Arena.ofConfined().use { arena ->
            val src = arena.allocate(pngBytes.size.toLong())
            MemorySegment.copy(pngBytes, 0, src, ValueLayout.JAVA_BYTE, 0L, pngBytes.size)
            val outW = arena.allocate(ValueLayout.JAVA_INT)
            val outH = arena.allocate(ValueLayout.JAVA_INT)
            val outLen = arena.allocate(ValueLayout.JAVA_LONG)
            val ptr = n.surface.dmImageDecodePngRgba8.invokeExact(
                src,
                pngBytes.size.toLong(),
                outW,
                outH,
                outLen,
            ) as MemorySegment
            val byteLen = outLen.get(ValueLayout.JAVA_LONG, 0L)
            if (ptr.address() == 0L || byteLen <= 0L) return null
            val w = outW.get(ValueLayout.JAVA_INT, 0L)
            val h = outH.get(ValueLayout.JAVA_INT, 0L)
            try {
                val rgba = ptr.reinterpret(byteLen).toArray(ValueLayout.JAVA_BYTE)
                DecodedRgba8Image(w, h, rgbaToArgb(rgba, w * h))
            } finally {
                n.dmBytesFree.invokeExact(ptr, byteLen)
            }
        }
    }

    private fun rgbaToArgb(rgba: ByteArray, pixelCount: Int): IntArray {
        val out = IntArray(pixelCount)
        var bi = 0
        for (i in 0 until pixelCount) {
            val r = rgba[bi].toInt() and BYTE_MASK
            val g = rgba[bi + 1].toInt() and BYTE_MASK
            val b = rgba[bi + 2].toInt() and BYTE_MASK
            val a = rgba[bi + ALPHA_OFFSET].toInt() and BYTE_MASK
            out[i] = (a shl SHIFT_A) or (r shl SHIFT_R) or (g shl SHIFT_G) or b
            bi += RGBA_STRIDE
        }
        return out
    }

    private const val ALPHA_OFFSET = 3
    private const val RGBA_STRIDE = 4

    private const val BYTE_MASK = 0xFF
    private const val SHIFT_A = 24
    private const val SHIFT_R = 16
    private const val SHIFT_G = 8
}

fun DittoSceneSurface.hasUvs(meshId: Long): Boolean = (scene.native.surface.dmMeshHasUvs.invokeExact(scene.scenePtr, meshId) as Int) != 0

fun DittoSceneSurface.hidesBacks(meshId: Long, slot: Int): Boolean =
    (scene.native.surface.dmMeshMaterialHidesBacks.invokeExact(scene.scenePtr, meshId, slot) as Int) != 0

/** Returns whether this changed anything. */
fun DittoSceneSurface.setHidesBacks(meshId: Long, slot: Int, hides: Boolean): Boolean =
    (scene.native.surface.dmMeshSetMaterialHidesBacks.invokeExact(scene.scenePtr, meshId, slot, if (hides) 1 else 0) as Int) != 0
