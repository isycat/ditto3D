package com.isycat.ditto3d.kernel

import java.lang.foreign.Arena
import java.lang.foreign.MemorySegment
import java.lang.foreign.SegmentAllocator
import java.lang.foreign.ValueLayout

class DittoSceneUv internal constructor(internal val scene: DittoScene) {
    fun autoSeams(meshId: Long, angleDeg: Float = DEFAULT_SEAM_ANGLE): Int =
        scene.native.creative.dmUvAutoSeams.invokeExact(scene.scenePtr, meshId, angleDeg) as Int

    fun unwrapSlim(meshId: Long, iterations: Int = DEFAULT_SLIM_ITERS, margin: Float = DEFAULT_MARGIN): Int =
        scene.native.creative.dmUvUnwrapSlim.invokeExact(scene.scenePtr, meshId, iterations, margin) as Int

    fun unwrapPelt(meshId: Long, iterations: Int = DEFAULT_SLIM_ITERS, margin: Float = DEFAULT_MARGIN, stretcherTension: Float = 0f): Int =
        scene.native.creative.dmUvUnwrapPelt.invokeExact(scene.scenePtr, meshId, iterations, margin, stretcherTension) as Int

    fun smartProject(meshId: Long, angleLimitRad: Float = DEFAULT_ANGLE_RAD, margin: Float = DEFAULT_MARGIN): Int =
        scene.native.creative.dmUvSmartProject.invokeExact(scene.scenePtr, meshId, angleLimitRad, margin) as Int

    fun packUdim(meshId: Long, tileCount: Int = 1, margin: Float = DEFAULT_MARGIN): Int =
        scene.native.creative.dmUvPackUdim.invokeExact(scene.scenePtr, meshId, tileCount, margin) as Int

    private companion object {
        const val DEFAULT_SEAM_ANGLE = 60f
        const val DEFAULT_SLIM_ITERS = 6
        const val DEFAULT_ANGLE_RAD = 1.15f
        const val DEFAULT_MARGIN = 0.02f
    }
}

class DittoSceneModifiers internal constructor(private val scene: DittoScene) {
    /** Rebuilds a mesh as even quads. The layers in [paint] move to its new UVs, each as one step of its own history. */
    fun voxelRemesh(meshId: Long, voxelSize: Float, smoothIters: Int, paint: List<DittoSceneMaterialStack>): RemeshReport =
        Arena.ofConfined().use { arena ->
            val report = arena.allocate(REMESH_REPORT_BYTES, Long.SIZE_BYTES.toLong())
            scene.native.creative.dmMeshDynameshWithStacks.invokeExact(
                scene.scenePtr,
                meshId,
                voxelSize,
                0,
                1f,
                smoothIters,
                0,
                paint.pointers(arena),
                paint.size,
                report,
            ) as Int
            RemeshReport(report.get(ValueLayout.JAVA_INT, 0L), report.get(ValueLayout.JAVA_FLOAT, REMESH_FITTING_VOXEL))
        }

    /** Applies the modifier at [index], or all of them. A Voxel Remesh among them moves the layers in [paint] to the new UVs. */
    fun applyPainted(meshId: Long, index: Int?, paint: List<DittoSceneMaterialStack>): RemeshReport = Arena.ofConfined().use { arena ->
        val report = arena.allocate(REMESH_REPORT_BYTES, Long.SIZE_BYTES.toLong())
        scene.native.creative.dmModifierApplyWithStacks.invokeExact(
            scene.scenePtr,
            meshId,
            index ?: -1,
            paint.pointers(arena),
            paint.size,
            report,
        ) as Int
        RemeshReport(report.get(ValueLayout.JAVA_INT, 0L), report.get(ValueLayout.JAVA_FLOAT, REMESH_FITTING_VOXEL))
    }

    fun decimate(meshId: Long, targetRatio: Float = DEFAULT_DECIMATE_RATIO, preserveBoundaries: Boolean = true): EditResult =
        Arena.ofConfined().use { arena ->
            readEdit(
                scene.native.creative.dmMeshDecimateQem.invokeExact(
                    arena as SegmentAllocator,
                    scene.scenePtr,
                    meshId,
                    targetRatio,
                    if (preserveBoundaries) 1 else 0,
                ) as MemorySegment,
            )
        }

    fun solidify(meshId: Long, thickness: Float = DEFAULT_THICKNESS, offset: Float = 0f): EditResult = Arena.ofConfined().use { arena ->
        readEdit(
            scene.native.creative.dmEditSolidify.invokeExact(
                arena as SegmentAllocator,
                scene.scenePtr,
                meshId,
                thickness,
                offset,
            ) as MemorySegment,
        )
    }

    fun mirror(meshId: Long, axis: Int = 0, bisectFirst: Boolean = true, weldThreshold: Float = DEFAULT_WELD): EditResult =
        Arena.ofConfined().use { arena ->
            readEdit(
                scene.native.creative.dmEditMirror.invokeExact(
                    arena as SegmentAllocator,
                    scene.scenePtr,
                    meshId,
                    axis,
                    if (bisectFirst) 1 else 0,
                    weldThreshold,
                ) as MemorySegment,
            )
        }

    fun smoothVertices(meshId: Long, factor: Float = DEFAULT_SMOOTH_FACTOR, iterations: Int = 2): Int =
        scene.native.creative.dmEditSmoothVertices.invokeExact(scene.scenePtr, meshId, factor, iterations) as Int

    private fun readEdit(seg: MemorySegment): EditResult = EditResult(
        vertCount = seg.get(ValueLayout.JAVA_INT, 0L),
        edgeCount = seg.get(ValueLayout.JAVA_INT, DittoScene.INT_BYTES),
        faceCount = seg.get(ValueLayout.JAVA_INT, DittoScene.INT_BYTES * 2L),
        triCount = seg.get(ValueLayout.JAVA_INT, DittoScene.INT_BYTES * TRI_INDEX),
    )

    private companion object {
        const val TRI_INDEX = 3L
        const val REMESH_REPORT_BYTES = 96L
        const val REMESH_FITTING_VOXEL = 32L
        const val DEFAULT_DECIMATE_RATIO = 0.5f
        const val DEFAULT_THICKNESS = 0.08f
        const val DEFAULT_WELD = 0.001f
        const val DEFAULT_SMOOTH_FACTOR = 0.5f
    }
}

class GeoBytecodeSpec(val kinds: IntArray, val in0s: IntArray, val in1s: IntArray, val params: FloatArray, val outputIndex: Int)

class DittoSceneNodes internal constructor(private val scene: DittoScene) {
    fun evaluateNoiseSphere(radius: Float = 1.2f, subdivisions: Int = 3, amplitude: Float = 0.25f, seed: Int = 1): Long {
        val c = scene.native.creative
        val g = c.dmGeoGraphCreate.invokeExact() as MemorySegment
        return try {
            val sphere = c.dmGeoGraphAddIcosphere.invokeExact(g, radius, subdivisions) as Int
            val displaced = c.dmGeoGraphAddSetPositionNoise.invokeExact(g, sphere, NOISE_SCALE, amplitude, NOISE_OCTAVES, seed, 1) as Int
            c.dmGeoGraphSetOutput.invokeExact(g, displaced)
            c.dmGeoGraphEvaluateIntoScene.invokeExact(g, scene.scenePtr) as Long
        } finally {
            c.dmGeoGraphDestroy.invokeExact(g)
        }
    }

    fun evaluateHelixPipe(radius: Float = 0.8f, height: Float = 2.4f, turns: Float = 3f, pipeRadius: Float = 0.14f): Long {
        val c = scene.native.creative
        val g = c.dmGeoGraphCreate.invokeExact() as MemorySegment
        return try {
            val curve = c.dmGeoGraphAddCurveHelix.invokeExact(g, radius, height, turns, HELIX_RES) as Int
            val mesh = c.dmGeoGraphAddCurveToMesh.invokeExact(g, curve, pipeRadius, PIPE_SIDES, 1) as Int
            c.dmGeoGraphSetOutput.invokeExact(g, mesh)
            c.dmGeoGraphEvaluateIntoScene.invokeExact(g, scene.scenePtr) as Long
        } finally {
            c.dmGeoGraphDestroy.invokeExact(g)
        }
    }

    fun evaluateScatteredCubes(count: Int = 24, seed: Int = 7): Long {
        val c = scene.native.creative
        val g = c.dmGeoGraphCreate.invokeExact() as MemorySegment
        return try {
            val base = c.dmGeoGraphAddIcosphere.invokeExact(g, SCATTER_BASE_RADIUS, 2) as Int
            val inst = c.dmGeoGraphAddCube.invokeExact(g, INSTANCE_CUBE_SIZE) as Int
            val pts = c.dmGeoGraphAddDistributePoints.invokeExact(g, base, count, MIN_DIST, seed) as Int
            val out = c.dmGeoGraphAddInstanceOnPoints.invokeExact(g, pts, inst, 1, MIN_SCALE, MAX_SCALE, 1, seed) as Int
            c.dmGeoGraphSetOutput.invokeExact(g, out)
            c.dmGeoGraphEvaluateIntoScene.invokeExact(g, scene.scenePtr) as Long
        } finally {
            c.dmGeoGraphDestroy.invokeExact(g)
        }
    }

    fun evaluateBytecode(targetMeshId: Long, spec: GeoBytecodeSpec): Long {
        val count = spec.kinds.size
        if (count == 0) return 0L
        return Arena.ofConfined().use { arena ->
            val kindsSeg = arena.allocate(ValueLayout.JAVA_INT, count.toLong())
            MemorySegment.copy(spec.kinds, 0, kindsSeg, ValueLayout.JAVA_INT, 0L, count)
            val in0Seg = arena.allocate(ValueLayout.JAVA_INT, count.toLong())
            MemorySegment.copy(spec.in0s, 0, in0Seg, ValueLayout.JAVA_INT, 0L, count)
            val in1Seg = arena.allocate(ValueLayout.JAVA_INT, count.toLong())
            MemorySegment.copy(spec.in1s, 0, in1Seg, ValueLayout.JAVA_INT, 0L, count)
            val paramsSeg = arena.allocate(ValueLayout.JAVA_FLOAT, spec.params.size.toLong())
            MemorySegment.copy(spec.params, 0, paramsSeg, ValueLayout.JAVA_FLOAT, 0L, spec.params.size)
            scene.native.creative.dmGeoGraphEvalBytecode.invokeExact(
                scene.scenePtr,
                targetMeshId,
                count,
                kindsSeg,
                in0Seg,
                in1Seg,
                paramsSeg,
                spec.outputIndex,
            ) as Long
        }
    }

    private companion object {
        const val NOISE_SCALE = 2.5f
        const val NOISE_OCTAVES = 3
        const val HELIX_RES = 48
        const val PIPE_SIDES = 12
        const val SCATTER_BASE_RADIUS = 1.4f
        const val INSTANCE_CUBE_SIZE = 0.25f
        const val MIN_DIST = 0.2f
        const val MIN_SCALE = 0.6f
        const val MAX_SCALE = 1.3f
    }
}

class DittoSceneMaterialStack internal constructor(
    internal val scene: DittoScene,
    tileWidth: Int,
    tileHeight: Int,
    udimCols: Int = 1,
    udimRows: Int = 1,
    restored: MemorySegment? = null,
) : AutoCloseable {
    var udimCols: Int = udimCols.coerceIn(1, MAX_UDIM_COLS)
        internal set
    var udimRows: Int = udimRows.coerceIn(1, MAX_UDIM_ROWS)
        internal set
    var width: Int = tileWidth * this.udimCols
        internal set
    var height: Int = tileHeight * this.udimRows
        internal set
    val tileWidth: Int get() = (width / udimCols).coerceAtLeast(1)
    val tileHeight: Int get() = (height / udimRows).coerceAtLeast(1)
    internal val stackPtr: MemorySegment = restored ?: if (this.udimCols == 1 && this.udimRows == 1) {
        scene.native.creative.dmMatStackCreate.invokeExact(tileWidth, tileHeight) as MemorySegment
    } else {
        scene.native.udimFaceGroup.dmMatStackCreateUdim.invokeExact(
            tileWidth,
            tileHeight,
            this.udimCols,
            this.udimRows,
        ) as MemorySegment
    }

    /** A copy for the material [slot] of a mesh with the same UVs, or for all of it, without the undo history. */
    fun copy(slot: Int? = null): DittoSceneMaterialStack {
        val copy = scene.native.creative.dmMatStackClone.invokeExact(stackPtr) as MemorySegment
        return DittoSceneMaterialStack(scene, tileWidth, tileHeight, udimCols, udimRows, copy).also { it.belongTo(slot) }
    }

    fun addFillLayer(r: Float, g: Float, b: Float, metallic: Float = 0f, roughness: Float = 0.45f, height: Float = 0.5f): Int =
        scene.native.creative.dmMatStackAddFillLayer.invokeExact(stackPtr, r, g, b, 1f, metallic, roughness, height) as Int

    fun addPaintLayer(): Int = scene.native.creative.dmMatStackAddPaintLayer.invokeExact(stackPtr) as Int

    fun setLayerVisible(layerId: Int, visible: Boolean, opacity: Float = 1f): Boolean = (
        scene.native.creative.dmMatStackSetLayerProps.invokeExact(
            stackPtr,
            layerId,
            if (visible) 1 else 0,
            opacity,
            0,
            ALL_CHANNELS_MASK,
        ) as Int
        ) != 0

    fun bakeVertexColorsToLayer(meshId: Long, layerId: Int): Boolean =
        (scene.native.creative.dmMatStackBakeVertexColors.invokeExact(stackPtr, scene.scenePtr, meshId, layerId) as Int) != 0

    fun syncUvGutter(meshId: Long): Boolean =
        (scene.native.creative.dmMatStackSyncUvGutter.invokeExact(stackPtr, scene.scenePtr, meshId) as Int) != 0

    fun bakeMeshMaps(meshId: Long, aoRays: Int = DEFAULT_AO_RAYS): Boolean =
        (scene.native.creative.dmMatStackBakeMeshMaps.invokeExact(stackPtr, scene.scenePtr, meshId, aoRays, SEAM_DILATION_PX) as Int) != 0

    fun evaluateDirty(): Boolean = (scene.native.creative.dmMatStackEvaluateDirty.invokeExact(stackPtr) as Int) != 0

    fun layerCount(): Int = scene.native.surface.dmMatStackLayerCount.invokeExact(stackPtr) as Int

    fun packChannelRgba8(channelId: Int = 0, srgb: Boolean = true): ByteArray {
        val cap = width * height * 4
        return Arena.ofConfined().use { arena ->
            val buf = arena.allocate(cap.toLong())
            val written = scene.native.surface.dmMatStackPackChannelRgba8.invokeExact(
                stackPtr,
                channelId,
                if (srgb) 1 else 0,
                buf,
                cap,
            ) as Int
            if (written <= 0) ByteArray(0) else buf.asSlice(0L, written.toLong()).toArray(ValueLayout.JAVA_BYTE)
        }
    }

    internal val scratch: MaterialStackScratch = MaterialStackScratch()

    override fun close() {
        scratch.close()
        scene.native.creative.dmMatStackDestroy.invokeExact(stackPtr)
    }

    private companion object {
        const val ALL_CHANNELS_MASK = 0xFF
        const val MAX_UDIM_COLS = 10
        const val MAX_UDIM_ROWS = 4
    }
}

internal class MaterialStackScratch : AutoCloseable {
    private var stencilArena: Arena? = null
    private var stencilSeg: MemorySegment = MemorySegment.NULL
    private var hierarchyArena: Arena? = null
    var hierarchyDepthSeg: MemorySegment = MemorySegment.NULL
        private set
    var hierarchyParentSeg: MemorySegment = MemorySegment.NULL
        private set
    var hierarchyAnchorSeg: MemorySegment = MemorySegment.NULL
        private set

    fun ensureHierarchy(anchorCap: Long) {
        if (hierarchyArena != null) return
        val arena = Arena.ofConfined()
        hierarchyArena = arena
        hierarchyDepthSeg = arena.allocate(ValueLayout.JAVA_INT)
        hierarchyParentSeg = arena.allocate(ValueLayout.JAVA_INT)
        hierarchyAnchorSeg = arena.allocate(anchorCap)
    }

    fun stageStencil(bytes: ByteArray): MemorySegment {
        if (bytes.isEmpty()) return MemorySegment.NULL
        val needed = bytes.size.toLong()
        if (stencilArena == null || stencilSeg.byteSize() < needed) {
            stencilArena?.close()
            val arena = Arena.ofConfined()
            stencilArena = arena
            stencilSeg = arena.allocate(needed)
        }
        MemorySegment.copy(bytes, 0, stencilSeg, ValueLayout.JAVA_BYTE, 0L, bytes.size)
        return stencilSeg
    }

    override fun close() {
        stencilArena?.close()
        stencilArena = null
        stencilSeg = MemorySegment.NULL
        hierarchyArena?.close()
        hierarchyArena = null
        hierarchyDepthSeg = MemorySegment.NULL
        hierarchyParentSeg = MemorySegment.NULL
        hierarchyAnchorSeg = MemorySegment.NULL
    }
}

class DittoSceneStudio internal constructor(private val scene: DittoScene) {
    fun createMaterialStack(width: Int = DEFAULT_TEX_SIZE, height: Int = DEFAULT_TEX_SIZE): DittoSceneMaterialStack =
        DittoSceneMaterialStack(scene, width, height)

    fun createMaterialStackUdim(tileWidth: Int, tileHeight: Int, udimCols: Int, udimRows: Int): DittoSceneMaterialStack =
        DittoSceneMaterialStack(scene, tileWidth, tileHeight, udimCols, udimRows)

    fun createRig(): DittoSceneRig = DittoSceneRig(scene)

    private companion object {
        const val DEFAULT_TEX_SIZE = 2048
    }
}

class DittoSceneRig internal constructor(internal val scene: DittoScene, internal val skelPtr: MemorySegment) : AutoCloseable {
    internal constructor(scene: DittoScene) : this(scene, scene.native.creative.dmSkeletonCreate.invokeExact() as MemorySegment)

    fun duplicate(): DittoSceneRig = DittoSceneRig(
        scene,
        scene.native.creative.dmSkeletonDuplicate.invokeExact(skelPtr) as MemorySegment,
    )

    fun boneCount(): Int = scene.native.surface.dmSkeletonBoneCount.invokeExact(skelPtr) as Int

    fun addBone(parentIndex: Int, head: FloatArray, tail: FloatArray, roll: Float = 0f): Short =
        scene.native.creative.dmSkeletonAddBone.invokeExact(
            skelPtr,
            parentIndex,
            head[0],
            head[1],
            head[2],
            tail[0],
            tail[1],
            tail[2],
            roll,
        ) as Short

    fun computeHeatWeights(meshId: Long, diffusion: Int = DEFAULT_DIFFUSION): Boolean =
        (scene.native.creative.dmSkeletonComputeHeatWeights.invokeExact(skelPtr, scene.scenePtr, meshId, diffusion) as Int) != 0

    fun evaluateAndSkin(meshId: Long, useDqs: Boolean = true): Boolean =
        (scene.native.creative.dmSkeletonEvaluateAndSkin.invokeExact(skelPtr, scene.scenePtr, meshId, if (useDqs) 1 else 0) as Int) != 0

    override fun close() {
        scene.native.creative.dmSkeletonDestroy.invokeExact(skelPtr)
    }

    private companion object {
        const val DEFAULT_DIFFUSION = 6
    }
}
