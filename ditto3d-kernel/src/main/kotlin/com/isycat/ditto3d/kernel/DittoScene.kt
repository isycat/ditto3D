package com.isycat.ditto3d.kernel

import java.lang.foreign.Arena
import java.lang.foreign.MemorySegment
import java.lang.foreign.SegmentAllocator
import java.lang.foreign.ValueLayout
import java.nio.file.Path

/**
 * Thread-confined zero-GC native scene handle backed by `dittomesh`.
 *
 * Call all methods from the owning kernel worker thread.
 */
class DittoScene(internal val native: DittoMeshNative) : AutoCloseable {
    internal val scenePtr: MemorySegment = native.dmSceneCreate.invokeExact() as MemorySegment
    internal val scratchArena: Arena = Arena.ofShared()
    internal val mat4Buf: MemorySegment = scratchArena.allocate(MAT4_BYTES)

    val primitives: DittoScenePrimitives = DittoScenePrimitives(this)
    val views: DittoSceneViews = DittoSceneViews(this)
    val surface: DittoSceneSurface = DittoSceneSurface(this)
    val edit: DittoSceneEdit = DittoSceneEdit(this)
    val sculpt: DittoSceneSculpt = DittoSceneSculpt(this)
    val history: DittoSceneHistory = DittoSceneHistory(this)
    val interchange: DittoSceneInterchange = DittoSceneInterchange(this)
    val uv: DittoSceneUv = DittoSceneUv(this)
    val modifiers: DittoSceneModifiers = DittoSceneModifiers(this)
    val nodes: DittoSceneNodes = DittoSceneNodes(this)
    val studio: DittoSceneStudio = DittoSceneStudio(this)
    val gpu: DittoSceneGpu = DittoSceneGpu(this)

    fun abiVersion(): Int = native.dmAbiVersion.invokeExact() as Int

    fun meshCount(): Int = native.dmSceneMeshCount.invokeExact(scenePtr) as Int

    fun meshIds(): LongArray {
        val count = meshCount()
        if (count == 0) return LongArray(0)
        return Arena.ofConfined().use { callArena ->
            val buf = callArena.allocate(count.toLong() * LONG_BYTES)
            val written = native.dmSceneMeshIds.invokeExact(scenePtr, buf, count) as Int
            LongArray(written) { i -> buf.get(ValueLayout.JAVA_LONG, i.toLong() * LONG_BYTES) }
        }
    }

    fun removeMesh(meshId: Long): Boolean = (native.dmSceneRemoveMesh.invokeExact(scenePtr, meshId) as Int) != 0

    fun duplicateMesh(meshId: Long): Long = native.dmSceneDuplicateMesh.invokeExact(scenePtr, meshId) as Long

    fun setVisible(meshId: Long, visible: Boolean): Boolean =
        (native.dmMeshSetVisible.invokeExact(scenePtr, meshId, if (visible) 1 else 0) as Int) != 0

    fun setMode(meshId: Long, mode: MeshMode) {
        val ok = native.dmMeshSetMode.invokeExact(scenePtr, meshId, mode.code) as Int
        check(ok == 1) { "Failed to set mode $mode on mesh $meshId" }
    }

    fun setTransform(meshId: Long, mat4ColMajor: FloatArray): Boolean {
        writeMat4(mat4ColMajor)
        return (native.dmMeshSetTransform.invokeExact(scenePtr, meshId, mat4Buf) as Int) != 0
    }

    fun getTransform(meshId: Long): FloatArray? {
        val ok = (native.dmMeshGetTransform.invokeExact(scenePtr, meshId, mat4Buf) as Int) != 0
        if (!ok) return null
        return FloatArray(MAT4_FLOATS) { i -> mat4Buf.get(ValueLayout.JAVA_FLOAT, i.toLong() * FLOAT_BYTES) }
    }

    internal fun writeMat4(mat4ColMajor: FloatArray) {
        require(mat4ColMajor.size == MAT4_FLOATS) { "Expected 16 floats for mat4, got ${mat4ColMajor.size}" }
        MemorySegment.copy(mat4ColMajor, 0, mat4Buf, ValueLayout.JAVA_FLOAT, 0L, MAT4_FLOATS)
    }

    override fun close() {
        native.dmSceneDestroy.invokeExact(scenePtr)
        scratchArena.close()
        native.close()
    }

    companion object {
        internal const val FLOAT_BYTES = 4L
        internal const val INT_BYTES = 4L
        internal const val LONG_BYTES = 8L
        private const val MAT4_FLOATS = 16
        private const val MAT4_BYTES = 64L

        fun open(libraryPath: Path = DittoMeshLibrary.locate()): DittoScene = DittoScene(DittoMeshNative.shared(libraryPath))
    }
}

class DittoScenePrimitives internal constructor(private val scene: DittoScene) {
    fun createCube(size: Float = 2f): Long = scene.native.dmMeshCreateCube.invokeExact(scene.scenePtr, size) as Long

    fun createUvSphere(radius: Float = 1f, segments: Int = 32, rings: Int = 16): Long =
        scene.native.dmMeshCreateUvSphere.invokeExact(scene.scenePtr, radius, segments, rings) as Long

    fun createQuadSphere(radius: Float = 1f, subdivisions: Int = 16): Long =
        scene.native.dmMeshCreateQuadSphere.invokeExact(scene.scenePtr, radius, subdivisions) as Long

    fun createIcosphere(radius: Float = 1f, subdivisions: Int = 2): Long =
        scene.native.dmMeshCreateIcosphere.invokeExact(scene.scenePtr, radius, subdivisions) as Long

    fun createCylinder(radius: Float = 1f, depth: Float = 2f, vertices: Int = 32, capEnds: Boolean = true): Long =
        scene.native.dmMeshCreateCylinder.invokeExact(scene.scenePtr, radius, depth, vertices, if (capEnds) 1 else 0) as Long

    fun createTorus(majorRadius: Float = 1f, minorRadius: Float = 0.35f, majorSegs: Int = 32, minorSegs: Int = 16): Long =
        scene.native.dmMeshCreateTorus.invokeExact(scene.scenePtr, majorRadius, minorRadius, majorSegs, minorSegs) as Long

    fun createSculptGrid(width: Float = 4f, depth: Float = 4f, cols: Int = 32, rows: Int = 32): Long =
        scene.native.dmMeshCreateSculptGrid.invokeExact(scene.scenePtr, width, depth, cols, rows) as Long

    fun ingestCadTessellation(
        bodyId: Long,
        positionsXyz: FloatArray,
        normalsXyz: FloatArray?,
        triIndices: IntArray,
        triCadFaceIds: IntArray,
    ): Long = Arena.ofConfined().use { callArena ->
        val vertCount = positionsXyz.size / FLOATS_PER_VEC3
        val triCount = triIndices.size / INTS_PER_TRI
        val posSeg = callArena.allocate(positionsXyz.size.toLong() * DittoScene.FLOAT_BYTES)
        MemorySegment.copy(positionsXyz, 0, posSeg, ValueLayout.JAVA_FLOAT, 0L, positionsXyz.size)
        val normSeg = if (normalsXyz != null) {
            callArena.allocate(normalsXyz.size.toLong() * DittoScene.FLOAT_BYTES).also {
                MemorySegment.copy(normalsXyz, 0, it, ValueLayout.JAVA_FLOAT, 0L, normalsXyz.size)
            }
        } else {
            MemorySegment.NULL
        }
        val idxSeg = callArena.allocate(triIndices.size.toLong() * DittoScene.INT_BYTES)
        MemorySegment.copy(triIndices, 0, idxSeg, ValueLayout.JAVA_INT, 0L, triIndices.size)
        val faceSeg = callArena.allocate(triCadFaceIds.size.toLong() * DittoScene.INT_BYTES)
        MemorySegment.copy(triCadFaceIds, 0, faceSeg, ValueLayout.JAVA_INT, 0L, triCadFaceIds.size)
        scene.native.dmCadIngestTessellation.invokeExact(
            scene.scenePtr,
            bodyId,
            posSeg,
            normSeg,
            vertCount,
            idxSeg,
            faceSeg,
            triCount,
        ) as Long
    }

    fun setCornerColors(meshId: Long, rgbaFloats: FloatArray): Boolean = Arena.ofConfined().use { callArena ->
        val cornerCount = rgbaFloats.size / FLOATS_PER_RGBA
        if (cornerCount <= 0) return false
        val seg = callArena.allocate(rgbaFloats.size.toLong() * DittoScene.FLOAT_BYTES)
        MemorySegment.copy(rgbaFloats, 0, seg, ValueLayout.JAVA_FLOAT, 0L, rgbaFloats.size)
        (scene.native.dmMeshSetCornerColors.invokeExact(scene.scenePtr, meshId, seg, cornerCount) as Int) != 0
    }

    private companion object {
        const val FLOATS_PER_VEC3 = 3
        const val FLOATS_PER_RGBA = 4
        const val INTS_PER_TRI = 3
    }
}

class DittoSceneViews internal constructor(private val scene: DittoScene) {
    private val viewStruct: MemorySegment = scene.scratchArena.allocate(DittoMeshNative.RENDER_VIEW_LAYOUT)
    private val overlayStruct: MemorySegment = scene.scratchArena.allocate(DittoMeshNative.EDIT_OVERLAY_VIEW_LAYOUT)

    fun syncRenderView(meshId: Long): ZeroCopyRenderView {
        val ok = scene.native.dmMeshSyncRenderView.invokeExact(scene.scenePtr, meshId, viewStruct) as Int
        check(ok == 1) { "Failed to sync render view for mesh $meshId" }

        val vCount = viewStruct.get(ValueLayout.JAVA_INT, RV_VERTEX_COUNT)
        val tCount = viewStruct.get(ValueLayout.JAVA_INT, RV_TRI_COUNT)
        val dCount = viewStruct.get(ValueLayout.JAVA_INT, RV_DIRTY_COUNT)

        val positions = RenderPositions(
            px = viewStruct.get(ValueLayout.ADDRESS, RV_PX).reinterpret(vCount.toLong() * DittoScene.FLOAT_BYTES),
            py = viewStruct.get(ValueLayout.ADDRESS, RV_PY).reinterpret(vCount.toLong() * DittoScene.FLOAT_BYTES),
            pz = viewStruct.get(ValueLayout.ADDRESS, RV_PZ).reinterpret(vCount.toLong() * DittoScene.FLOAT_BYTES),
        )
        val idxPtr = viewStruct.get(ValueLayout.ADDRESS, RV_TRI_INDICES).reinterpret(tCount.toLong() * TRI_INDEX_BYTES)
        val mvPtr = viewStruct.get(ValueLayout.ADDRESS, RV_VERTICES)
            .reinterpret(vCount.toLong() * DittoMeshNative.MOONSHINE_VERTEX_BYTES)
        val dirtyPtr = viewStruct.get(ValueLayout.ADDRESS, RV_DIRTY_RANGES).reinterpret(dCount.toLong() * DIRTY_RANGE_BYTES)

        val ranges = List(dCount) { i ->
            val base = i.toLong() * DIRTY_RANGE_BYTES
            DirtyRange(
                start = dirtyPtr.get(ValueLayout.JAVA_INT, base),
                count = dirtyPtr.get(ValueLayout.JAVA_INT, base + DittoScene.INT_BYTES),
            )
        }
        return ZeroCopyRenderView(
            positions = positions,
            triIndices = idxPtr,
            moonshineVertices = mvPtr,
            dirtyRanges = ranges,
            counts = RenderCounts(vertexCount = vCount, triCount = tCount),
            generations = RenderGenerations(
                geometry = viewStruct.get(ValueLayout.JAVA_LONG, RV_GEOM_GEN),
                topology = viewStruct.get(ValueLayout.JAVA_LONG, RV_TOPO_GEN),
                attribute = viewStruct.get(ValueLayout.JAVA_LONG, RV_ATTR_GEN),
            ),
        )
    }

    fun clearGpuDirtyRanges(meshId: Long) {
        scene.native.dmMeshClearGpuDirtyRanges.invokeExact(scene.scenePtr, meshId) as Int
    }

    fun syncEditOverlay(meshId: Long): EditOverlayView {
        val ok = scene.native.dmMeshSyncEditOverlay.invokeExact(scene.scenePtr, meshId, overlayStruct) as Int
        check(ok == 1) { "Failed to sync edit overlay for mesh $meshId" }

        val edgeCount = overlayStruct.get(ValueLayout.JAVA_INT, OV_EDGE_COUNT)
        val vsWords = overlayStruct.get(ValueLayout.JAVA_INT, OV_VERT_SEL_WORDS)
        val fsWords = overlayStruct.get(ValueLayout.JAVA_INT, OV_FACE_SEL_WORDS)
        val vCount = overlayStruct.get(ValueLayout.JAVA_INT, OV_VERT_COUNT)
        val fCount = overlayStruct.get(ValueLayout.JAVA_INT, OV_FACE_COUNT)

        return EditOverlayView(
            edges = EditOverlayEdges(
                edgePairs = overlayStruct.get(ValueLayout.ADDRESS, OV_EDGE_PAIRS)
                    .reinterpret(edgeCount.toLong() * DittoScene.LONG_BYTES),
                edgeFlags = overlayStruct.get(ValueLayout.ADDRESS, OV_EDGE_FLAGS).reinterpret(edgeCount.toLong()),
                edgeCount = edgeCount,
            ),
            selection = EditOverlaySelection(
                vertSelectWords = overlayStruct.get(ValueLayout.ADDRESS, OV_VERT_SEL_PTR)
                    .reinterpret(vsWords.toLong() * DittoScene.LONG_BYTES),
                vertSelectWordCount = vsWords,
                faceSelectWords = overlayStruct.get(ValueLayout.ADDRESS, OV_FACE_SEL_PTR)
                    .reinterpret(fsWords.toLong() * DittoScene.LONG_BYTES),
                faceSelectWordCount = fsWords,
            ),
            attributes = EditOverlayAttributes(
                uv0Xy = optionalSegment(OV_UV0, vCount.toLong() * DittoScene.LONG_BYTES),
                color0Rgba = optionalSegment(OV_COLOR0, vCount.toLong() * RGBA_FLOAT_BYTES),
                sculptMask = optionalSegment(OV_SCULPT_MASK, vCount.toLong() * DittoScene.FLOAT_BYTES),
                faceSet = optionalSegment(OV_FACE_SET, fCount.toLong() * DittoScene.INT_BYTES),
            ),
            vertexCount = vCount,
            faceCount = fCount,
        )
    }

    private val sceneRayBuf: MemorySegment = scene.scratchArena.allocate(DittoMeshNative.SCENE_RAY_HIT_LAYOUT)
    private val meshRayBuf: MemorySegment = scene.scratchArena.allocate(DittoMeshNative.RAY_HIT_LAYOUT)
    private val sceneRayAlloc: SegmentAllocator = SegmentAllocator { _, _ -> sceneRayBuf }
    private val meshRayAlloc: SegmentAllocator = SegmentAllocator { _, _ -> meshRayBuf }

    fun raycastScene(ray: RayQuery): SceneRayHit? {
        val res = scene.native.dmSceneRaycast.invokeExact(
            sceneRayAlloc,
            scene.scenePtr,
            ray.ox,
            ray.oy,
            ray.oz,
            ray.dx,
            ray.dy,
            ray.dz,
            ray.tMax,
        ) as MemorySegment
        val hitFlag = res.get(ValueLayout.JAVA_INT, DittoScene.LONG_BYTES + RH_HIT)
        if (hitFlag == 0) return null
        return SceneRayHit(
            meshId = res.get(ValueLayout.JAVA_LONG, 0L),
            hit = readRayHit(res, DittoScene.LONG_BYTES),
        )
    }

    /** Every visible mesh that a ray meets, front to back. */
    fun raycastAll(ray: RayQuery): List<MeshOnRay> = Arena.ofConfined().use { arena ->
        val ids = arena.allocate(ValueLayout.JAVA_LONG, MOST_MESHES_ON_RAY.toLong())
        val depths = arena.allocate(ValueLayout.JAVA_FLOAT, MOST_MESHES_ON_RAY.toLong())
        val count = scene.native.dmSceneRaycastAll.invokeExact(
            scene.scenePtr,
            ray.ox,
            ray.oy,
            ray.oz,
            ray.dx,
            ray.dy,
            ray.dz,
            ray.tMax,
            ids,
            depths,
            MOST_MESHES_ON_RAY,
        ) as Int
        List(count) {
            MeshOnRay(ids.getAtIndex(ValueLayout.JAVA_LONG, it.toLong()), depths.getAtIndex(ValueLayout.JAVA_FLOAT, it.toLong()))
        }
    }

    /** Single-mesh O(log T) BVH raycast with zero per-call Arena allocation (used during active paint/sculpt strokes). */
    fun raycastMesh(meshId: Long, ray: RayQuery): RayHit? {
        val res = scene.native.dmMeshRaycast.invokeExact(
            meshRayAlloc,
            scene.scenePtr,
            meshId,
            ray.ox,
            ray.oy,
            ray.oz,
            ray.dx,
            ray.dy,
            ray.dz,
            ray.tMax,
        ) as MemorySegment
        return hitIn(res)
    }

    /** What a ray meets of the faces that [stack] belongs to, through everything else of the mesh. */
    fun raycastPainted(stack: DittoSceneMaterialStack, meshId: Long, ray: RayQuery): RayHit? = hitIn(
        scene.native.ops.dmMatStackRaycast.invokeExact(
            meshRayAlloc,
            stack.stackPtr,
            scene.scenePtr,
            meshId,
            ray.ox,
            ray.oy,
            ray.oz,
            ray.dx,
            ray.dy,
            ray.dz,
            ray.tMax,
        ) as MemorySegment,
    )

    /**
     * The material slot that a stroke along [ray] is for: the [chosen] one where it lies in front or close behind, as with a shell
     * around a model, otherwise the one in front. Null if the ray meets nothing.
     */
    fun pickMaterialSlot(meshId: Long, ray: RayQuery, chosen: Int): Int? = (
        scene.native.ops.dmMeshPickMaterialSlot.invokeExact(
            scene.scenePtr,
            meshId,
            ray.ox,
            ray.oy,
            ray.oz,
            ray.dx,
            ray.dy,
            ray.dz,
            ray.tMax,
            chosen,
        ) as Int
        ).takeIf { it >= 0 }

    private fun hitIn(result: MemorySegment): RayHit? = if (result.get(ValueLayout.JAVA_INT, RH_HIT) == 0) null else readRayHit(result, 0L)

    private fun readRayHit(seg: MemorySegment, base: Long): RayHit = RayHit(
        t = seg.get(ValueLayout.JAVA_FLOAT, base + RH_T),
        triIndex = seg.get(ValueLayout.JAVA_INT, base + RH_TRI),
        faceIndex = seg.get(ValueLayout.JAVA_INT, base + RH_FACE),
        posX = seg.get(ValueLayout.JAVA_FLOAT, base + RH_PX),
        posY = seg.get(ValueLayout.JAVA_FLOAT, base + RH_PY),
        posZ = seg.get(ValueLayout.JAVA_FLOAT, base + RH_PZ),
        normX = seg.get(ValueLayout.JAVA_FLOAT, base + RH_NX),
        normY = seg.get(ValueLayout.JAVA_FLOAT, base + RH_NY),
        normZ = seg.get(ValueLayout.JAVA_FLOAT, base + RH_NZ),
    )

    private fun optionalSegment(offset: Long, byteSize: Long): MemorySegment? {
        val raw = overlayStruct.get(ValueLayout.ADDRESS, offset)
        return if (raw.address() == 0L) null else raw.reinterpret(byteSize)
    }

    private companion object {
        const val TRI_INDEX_BYTES = 12L
        const val RGBA_FLOAT_BYTES = 16L
        const val DIRTY_RANGE_BYTES = 8L

        const val RV_PX = 0L
        const val RV_PY = 8L
        const val RV_PZ = 16L
        const val RV_TRI_INDICES = 48L
        const val RV_VERTICES = 56L
        const val RV_DIRTY_RANGES = 64L
        const val RV_VERTEX_COUNT = 72L
        const val RV_TRI_COUNT = 76L
        const val RV_DIRTY_COUNT = 80L
        const val RV_GEOM_GEN = 88L
        const val RV_TOPO_GEN = 96L
        const val RV_ATTR_GEN = 104L

        const val OV_EDGE_PAIRS = 0L
        const val OV_EDGE_FLAGS = 8L
        const val OV_EDGE_COUNT = 16L
        const val OV_VERT_SEL_PTR = 24L
        const val OV_VERT_SEL_WORDS = 32L
        const val OV_FACE_SEL_WORDS = 36L
        const val OV_FACE_SEL_PTR = 40L
        const val OV_UV0 = 48L
        const val OV_COLOR0 = 56L
        const val OV_SCULPT_MASK = 64L
        const val OV_FACE_SET = 72L
        const val OV_VERT_COUNT = 80L
        const val OV_FACE_COUNT = 84L

        const val RH_T = 0L
        const val RH_TRI = 12L
        const val RH_FACE = 16L
        const val RH_HIT = 20L
        const val RH_PX = 24L
        const val RH_PY = 28L
        const val RH_PZ = 32L
        const val RH_NX = 36L
        const val RH_NY = 40L
        const val RH_NZ = 44L
    }
}

class DittoSceneEdit internal constructor(internal val scene: DittoScene) {
    fun selectAll(meshId: Long, domain: SelectionDomain): Boolean =
        (scene.native.dmEditSelectAll.invokeExact(scene.scenePtr, meshId, domain.code) as Int) != 0

    fun clearSelection(meshId: Long, domain: SelectionDomain): Boolean =
        (scene.native.dmEditClearSelection.invokeExact(scene.scenePtr, meshId, domain.code) as Int) != 0

    fun setSelected(meshId: Long, domain: SelectionDomain, index: Int, selected: Boolean): Boolean =
        (scene.native.dmEditSetSelected.invokeExact(scene.scenePtr, meshId, domain.code, index, if (selected) 1 else 0) as Int) != 0

    fun selectBoxNdc(meshId: Long, query: BoxSelectQuery): Int {
        scene.writeMat4(query.viewProjColMajor)
        return scene.native.dmSelectBoxNdc.invokeExact(
            scene.scenePtr,
            meshId,
            scene.mat4Buf,
            query.domain.code,
            query.minX,
            query.minY,
            query.maxX,
            query.maxY,
            query.op.code,
            if (query.xray) 1 else 0,
        ) as Int
    }

    fun beginTransformDrag(meshId: Long): Int = scene.native.dmEditBeginTransform.invokeExact(scene.scenePtr, meshId) as Int

    fun updateTransformDrag(meshId: Long, deltaMat4ColMajor: FloatArray): Int {
        scene.writeMat4(deltaMat4ColMajor)
        return scene.native.dmEditUpdateTransform.invokeExact(scene.scenePtr, meshId, scene.mat4Buf) as Int
    }

    fun endTransformDrag(meshId: Long): Boolean = (scene.native.dmEditEndTransform.invokeExact(scene.scenePtr, meshId) as Int) != 0

    fun cancelTransformDrag(meshId: Long): Boolean = (scene.native.dmEditCancelTransform.invokeExact(scene.scenePtr, meshId) as Int) != 0

    internal fun readEditResult(seg: MemorySegment): EditResult = EditResult(
        vertCount = seg.get(ValueLayout.JAVA_INT, 0L),
        edgeCount = seg.get(ValueLayout.JAVA_INT, DittoScene.INT_BYTES),
        faceCount = seg.get(ValueLayout.JAVA_INT, DittoScene.INT_BYTES * 2L),
        triCount = seg.get(ValueLayout.JAVA_INT, DittoScene.INT_BYTES * TRI_COUNT_FIELD_INDEX),
    )

    private companion object {
        const val TRI_COUNT_FIELD_INDEX = 3L
    }
}

fun DittoSceneEdit.subdivideCatmullClark(meshId: Long, levels: Int = 1): EditResult = Arena.ofConfined().use { callArena ->
    val seg = scene.native.dmEditSubdivideCatmullClark.invokeExact(
        callArena as SegmentAllocator,
        scene.scenePtr,
        meshId,
        levels,
    ) as MemorySegment
    readEditResult(seg)
}

fun DittoSceneEdit.subdivideSimple(meshId: Long, levels: Int = 1): EditResult = Arena.ofConfined().use { callArena ->
    val seg = scene.native.dmEditSubdivideSimple.invokeExact(
        callArena as SegmentAllocator,
        scene.scenePtr,
        meshId,
        levels,
    ) as MemorySegment
    readEditResult(seg)
}

fun DittoSceneEdit.extrudeSelectedFaces(meshId: Long, ox: Float, oy: Float, oz: Float, distance: Float): EditResult =
    Arena.ofConfined().use { callArena ->
        val seg = scene.native.dmEditExtrudeSelectedFaces.invokeExact(
            callArena as SegmentAllocator,
            scene.scenePtr,
            meshId,
            ox,
            oy,
            oz,
            distance,
        ) as MemorySegment
        readEditResult(seg)
    }

fun DittoSceneEdit.insetSelectedFaces(meshId: Long, thickness: Float = 0.12f, depth: Float = 0f): EditResult =
    Arena.ofConfined().use { callArena ->
        val seg = scene.native.dmEditInsetSelectedFaces.invokeExact(
            callArena as SegmentAllocator,
            scene.scenePtr,
            meshId,
            thickness,
            depth,
        ) as MemorySegment
        readEditResult(seg)
    }

fun DittoSceneEdit.bevelSelectedEdges(meshId: Long, width: Float = 0.08f): EditResult = Arena.ofConfined().use { callArena ->
    val seg = scene.native.dmEditBevelSelectedEdges.invokeExact(
        callArena as SegmentAllocator,
        scene.scenePtr,
        meshId,
        width,
    ) as MemorySegment
    readEditResult(seg)
}

fun DittoSceneEdit.deleteSelectedFaces(meshId: Long): EditResult = Arena.ofConfined().use { callArena ->
    val seg = scene.native.dmEditDeleteSelectedFaces.invokeExact(
        callArena as SegmentAllocator,
        scene.scenePtr,
        meshId,
    ) as MemorySegment
    readEditResult(seg)
}

fun DittoSceneEdit.translateSelected(meshId: Long, dx: Float, dy: Float, dz: Float): Int =
    scene.native.dmEditTranslateSelected.invokeExact(scene.scenePtr, meshId, dx, dy, dz) as Int

class DittoSceneSculpt internal constructor(internal val scene: DittoScene) {
    private val brushStruct: MemorySegment = scene.scratchArena.allocate(DittoMeshNative.BRUSH_PARAMS_LAYOUT)
    private val dabResultBuf: MemorySegment = scene.scratchArena.allocate(DittoMeshNative.DAB_RESULT_LAYOUT)
    private val dabResultAlloc: SegmentAllocator = SegmentAllocator { _, _ -> dabResultBuf }

    fun setSymmetryOrigin(meshId: Long, ox: Float, oy: Float, oz: Float) {
        scene.native.dmSculptSetSymmetryOrigin.invokeExact(scene.scenePtr, meshId, ox, oy, oz) as Int
    }

    fun setFalloffHardness(meshId: Long, hardness: Float) {
        scene.native.dmSculptSetFalloffHardness.invokeExact(scene.scenePtr, meshId, hardness.coerceIn(0f, 1f)) as Int
    }

    fun beginStroke(meshId: Long, kind: BrushKind, cx: Float, cy: Float, cz: Float) {
        scene.native.dmSculptBeginStroke.invokeExact(scene.scenePtr, meshId, kind.code, cx, cy, cz) as Int
    }

    fun dab(meshId: Long, point: DabPoint, params: BrushDabParams): DabResult {
        writeBrushParams(params)
        val res = scene.native.dmSculptDab.invokeExact(
            dabResultAlloc,
            scene.scenePtr,
            meshId,
            point.cx,
            point.cy,
            point.cz,
            point.nx,
            point.ny,
            point.nz,
            brushStruct,
        ) as MemorySegment
        return DabResult(
            touchedLeaves = res.get(ValueLayout.JAVA_INT, 0L),
            modifiedVertices = res.get(ValueLayout.JAVA_INT, DittoScene.INT_BYTES),
        )
    }

    fun strokeTo(meshId: Long, point: DabPoint, params: BrushDabParams, spacingRatio: Float = 0.15f): DabResult {
        writeBrushParams(params)
        val res = scene.native.dmSculptStrokeTo.invokeExact(
            dabResultAlloc,
            scene.scenePtr,
            meshId,
            point.cx,
            point.cy,
            point.cz,
            point.nx,
            point.ny,
            point.nz,
            brushStruct,
            spacingRatio,
        ) as MemorySegment
        return DabResult(
            touchedLeaves = res.get(ValueLayout.JAVA_INT, 0L),
            modifiedVertices = res.get(ValueLayout.JAVA_INT, DittoScene.INT_BYTES),
        )
    }

    fun dyntopoRefine(meshId: Long, point: DabPoint, radius: Float, detailSize: Float): Int = scene.native.dmMeshDyntopoRefine.invokeExact(
        scene.scenePtr,
        meshId,
        point.cx,
        point.cy,
        point.cz,
        radius,
        detailSize,
    ) as Int

    fun endStroke(meshId: Long) {
        scene.native.dmSculptEndStroke.invokeExact(scene.scenePtr, meshId) as Int
    }

    private fun writeBrushParams(params: BrushDabParams) {
        brushStruct.set(ValueLayout.JAVA_INT, BP_KIND, params.kind.code)
        brushStruct.set(ValueLayout.JAVA_INT, BP_FALLOFF, params.falloff.code)
        brushStruct.set(ValueLayout.JAVA_FLOAT, BP_RADIUS, params.radius)
        brushStruct.set(ValueLayout.JAVA_FLOAT, BP_STRENGTH, params.strength)
        brushStruct.set(ValueLayout.JAVA_FLOAT, BP_SECONDARY, params.secondary)
        brushStruct.set(ValueLayout.JAVA_INT, BP_INVERT, if (params.invert) 1 else 0)
        brushStruct.set(ValueLayout.JAVA_INT, BP_SYMMETRY, params.symmetryMask)
        brushStruct.set(ValueLayout.JAVA_INT, BP_RADIAL_X, params.radialX)
        brushStruct.set(ValueLayout.JAVA_INT, BP_RADIAL_Y, params.radialY)
        brushStruct.set(ValueLayout.JAVA_INT, BP_RADIAL_Z, params.radialZ)
    }

    private companion object {
        const val BP_KIND = 0L
        const val BP_FALLOFF = 4L
        const val BP_RADIUS = 8L
        const val BP_STRENGTH = 12L
        const val BP_SECONDARY = 16L
        const val BP_INVERT = 20L
        const val BP_SYMMETRY = 24L
        const val BP_RADIAL_X = 28L
        const val BP_RADIAL_Y = 32L
        const val BP_RADIAL_Z = 36L
    }
}

class DittoSceneHistory internal constructor(private val scene: DittoScene) {
    /** Starts an edit. Everything up to [endEdit] is one step of the history. */
    fun beginEdit(meshId: Long): Boolean = (scene.native.dmMeshBeginEdit.invokeExact(scene.scenePtr, meshId) as Int) != 0

    /** Ends an edit. Returns false when it changed nothing and so left no step. */
    fun endEdit(meshId: Long): Boolean = (scene.native.dmMeshEndEdit.invokeExact(scene.scenePtr, meshId) as Int) != 0

    /** How many steps lie behind the mesh. */
    fun position(meshId: Long): Long = scene.native.dmMeshHistoryPosition.invokeExact(scene.scenePtr, meshId) as Long

    /** Undoes or redoes up to [position]. Returns false when the history no longer reaches that far. */
    fun seek(meshId: Long, position: Long): Boolean =
        (scene.native.dmMeshSeekHistory.invokeExact(scene.scenePtr, meshId, position) as Int) != 0

    /** Takes back all steps after [position] as if they had never been done. */
    fun cancel(meshId: Long, position: Long): Boolean =
        (scene.native.dmMeshCancelHistory.invokeExact(scene.scenePtr, meshId, position) as Int) != 0
}

class DittoSceneInterchange internal constructor(private val scene: DittoScene) {
    private val outLenBuf: MemorySegment = scene.scratchArena.allocate(ValueLayout.JAVA_LONG)
    private val outSkelBuf: MemorySegment = scene.scratchArena.allocate(ValueLayout.ADDRESS)

    fun importBytes(extension: String, bytes: ByteArray): Long = Arena.ofConfined().use { callArena ->
        val seg = callArena.allocate(bytes.size.toLong())
        MemorySegment.copy(bytes, 0, seg, ValueLayout.JAVA_BYTE, 0L, bytes.size)
        outSkelBuf.set(ValueLayout.ADDRESS, 0L, MemorySegment.NULL)
        when (extension.lowercase().trimStart('.')) {
            "fbx" -> scene.native.dmIoImportFbxAuto.invokeExact(scene.scenePtr, seg, bytes.size.toLong(), outSkelBuf) as Long
            "glb", "gltf", "ditto3d" -> scene.native.dmIoImportGlbScene.invokeExact(
                scene.scenePtr,
                seg,
                bytes.size.toLong(),
                outSkelBuf,
            ) as Long
            "obj" -> scene.native.dmMeshImportObj.invokeExact(scene.scenePtr, seg, bytes.size.toLong()) as Long
            "stl" -> scene.native.dmMeshImportStl.invokeExact(scene.scenePtr, seg, bytes.size.toLong()) as Long
            "usd", "usda" -> scene.native.dmIoImportUsda.invokeExact(scene.scenePtr, seg, bytes.size.toLong(), outSkelBuf) as Long
            else -> throw IllegalArgumentException("Unsupported 3D file extension: .$extension")
        }
    }

    /** The mesh of a file and its skeleton, which the caller closes. */
    fun importWithRig(extension: String, bytes: ByteArray): Pair<Long, DittoSceneRig?> {
        val id = importBytes(extension, bytes)
        val rig = outSkelBuf.get(ValueLayout.ADDRESS, 0L).takeIf { it.address() != 0L }?.let { DittoSceneRig(scene, it) }
        return id to rig
    }

    fun exportStl(meshId: Long): ByteArray = exportNativeBytes {
        scene.native.dmMeshExportStl.invokeExact(scene.scenePtr, meshId, outLenBuf) as MemorySegment
    }

    fun exportThreeMf(
        meshId: Long,
        paint: List<DittoSceneMaterialStack> = emptyList(),
        modelName: String = "",
        maxColors: Int = DEFAULT_3MF_MAX_COLORS,
        scaleToMm: Float = DEFAULT_3MF_SCALE_MM,
        maxSubdiv: Int = DEFAULT_3MF_MAX_SUBDIV,
        paintMode: Int = DEFAULT_3MF_PAINT_MODE,
    ): ByteArray = Arena.ofConfined().use { callArena ->
        val nameSeg = if (modelName.isBlank()) MemorySegment.NULL else callArena.allocateFrom(modelName)
        val stacks = paint.pointers(callArena)
        exportNativeBytes {
            scene.native.dmMeshExport3mfWithStacks.invokeExact(
                scene.scenePtr,
                meshId,
                stacks,
                paint.size,
                nameSeg,
                maxColors,
                scaleToMm,
                maxSubdiv,
                paintMode,
                outLenBuf,
            ) as MemorySegment
        }
    }

    /** With [paint], the file contains the painted maps in its materials, as [textures]. */
    fun exportGlb(
        meshId: Long,
        rig: DittoSceneRig? = null,
        paint: List<DittoSceneMaterialStack> = emptyList(),
        textures: GlbTextureFormat = GlbTextureFormat.Webp,
    ): ByteArray = Arena.ofConfined().use { arena ->
        val stacks = paint.pointers(arena)
        exportNativeBytes {
            scene.native.dmIoExportGlbSceneWithStacks.invokeExact(
                scene.scenePtr,
                meshId,
                rig?.skelPtr ?: MemorySegment.NULL,
                stacks,
                paint.size,
                textures.code,
                outLenBuf,
            ) as MemorySegment
        }
    }

    /**
     * File [index] of the MaterialX document `<name>.mtlx` and its pictures in [folder], which hold the material of [paint].
     * `materialFile` of the editor reads what comes back. It is empty after the last file.
     */
    fun exportMaterialFile(meshId: Long, paint: List<DittoSceneMaterialStack>, name: String, folder: String, index: Int): ByteArray =
        Arena.ofConfined().use { arena ->
            val stacks = paint.pointers(arena)
            val nameSeg = arena.allocateFrom(name)
            val folderSeg = arena.allocateFrom(folder)
            exportNativeBytes {
                scene.native.dmIoExportMaterialFile
                    .invokeExact(scene.scenePtr, meshId, stacks, paint.size, nameSeg, folderSeg, index, outLenBuf) as MemorySegment
            }
        }

    fun exportFbxBinary(meshId: Long, rig: DittoSceneRig? = null): ByteArray = exportNativeBytes {
        val skeleton = rig?.skelPtr ?: MemorySegment.NULL
        scene.native.dmIoExportFbxBinary.invokeExact(scene.scenePtr, meshId, skeleton, outLenBuf) as MemorySegment
    }

    fun exportUsda(meshId: Long, rig: DittoSceneRig? = null): ByteArray = exportNativeBytes {
        val skeleton = rig?.skelPtr ?: MemorySegment.NULL
        scene.native.dmIoExportUsda.invokeExact(scene.scenePtr, meshId, skeleton, outLenBuf) as MemorySegment
    }

    /** Writes [meshIds] and [rigs] in this order, which is how a project names them. */
    fun exportProject(meshIds: LongArray, rigs: List<DittoSceneRig> = emptyList()): ByteArray = Arena.ofConfined().use { arena ->
        val ids = arena.allocate(ValueLayout.JAVA_LONG, meshIds.size.coerceAtLeast(1).toLong())
        MemorySegment.copy(meshIds, 0, ids, ValueLayout.JAVA_LONG, 0L, meshIds.size)
        val skeletons = arena.allocate(ValueLayout.ADDRESS, rigs.size.coerceAtLeast(1).toLong())
        rigs.forEachIndexed { index, rig -> skeletons.setAtIndex(ValueLayout.ADDRESS, index.toLong(), rig.skelPtr) }
        exportNativeBytes {
            scene.native.surface.dmSceneExportProject.invokeExact(
                scene.scenePtr,
                ids,
                meshIds.size,
                skeletons,
                rigs.size,
                outLenBuf,
            ) as MemorySegment
        }.also { check(it.isNotEmpty()) { scene.surface.lastError() } }
    }

    /** Adds the meshes of a project to the scene. The caller closes the rigs. */
    fun importProject(bytes: ByteArray): D3dSceneImportResult = Arena.ofConfined().use { arena ->
        val seg = arena.allocate(bytes.size.toLong().coerceAtLeast(1L))
        MemorySegment.copy(bytes, 0, seg, ValueLayout.JAVA_BYTE, 0L, bytes.size)
        val count = scene.native.surface.dmSceneImportProject.invokeExact(scene.scenePtr, seg, bytes.size.toLong()) as Int
        check(count >= 0) { scene.surface.lastError() }
        val rigs = generateSequence {
            (scene.native.surface.dmSceneTakeSkeleton.invokeExact(scene.scenePtr) as MemorySegment).takeIf { it.address() != 0L }
        }.map { DittoSceneRig(scene, it) }.toList()
        D3dSceneImportResult(scene.meshIds().takeLast(count).toLongArray(), rigs)
    }

    private companion object {
        const val DEFAULT_3MF_MAX_COLORS = 8
        const val DEFAULT_3MF_SCALE_MM = 1000f
        const val DEFAULT_3MF_MAX_SUBDIV = 2
        const val DEFAULT_3MF_PAINT_MODE = 2
    }

    private inline fun exportNativeBytes(call: () -> MemorySegment): ByteArray {
        outLenBuf.set(ValueLayout.JAVA_LONG, 0L, 0L)
        val ptr = call()
        val len = outLenBuf.get(ValueLayout.JAVA_LONG, 0L)
        if (ptr.address() == 0L || len <= 0L) return ByteArray(0)
        return try {
            ptr.reinterpret(len).toArray(ValueLayout.JAVA_BYTE)
        } finally {
            scene.native.dmBytesFree.invokeExact(ptr, len)
        }
    }
}

/** Takes the mesh of a file apart into the objects of the file, and returns their meshes. */
fun DittoScene.splitImported(meshId: Long): LongArray = Arena.ofConfined().use { arena ->
    val split = native.dmMeshSplitImportedParts
    val count = split.invokeExact(scenePtr, meshId, MemorySegment.NULL, 0L) as Long
    if (count == 0L) return longArrayOf(meshId)
    val ids = arena.allocate(ValueLayout.JAVA_LONG, count)
    val written = split.invokeExact(scenePtr, meshId, ids, count) as Long
    if (written == count) ids.toArray(ValueLayout.JAVA_LONG) else longArrayOf(meshId)
}

fun DittoScene.enforceSelectionInvariant(allowedMeshIds: LongArray, allowedDomain: SelectionDomain?): Int {
    val domainCode = allowedDomain?.code ?: -1
    if (allowedMeshIds.isEmpty()) {
        return native.selectBool.dmSceneEnforceSelectionInvariant.invokeExact(
            scenePtr,
            MemorySegment.NULL,
            0,
            domainCode,
        ) as Int
    }
    return Arena.ofConfined().use { callArena ->
        val buf = callArena.allocate(allowedMeshIds.size.toLong() * DittoScene.LONG_BYTES)
        MemorySegment.copy(allowedMeshIds, 0, buf, ValueLayout.JAVA_LONG, 0L, allowedMeshIds.size)
        native.selectBool.dmSceneEnforceSelectionInvariant.invokeExact(
            scenePtr,
            buf,
            allowedMeshIds.size,
            domainCode,
        ) as Int
    }
}
