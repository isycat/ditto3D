package com.isycat.ditto3d.kernel

import java.lang.foreign.Arena
import java.lang.foreign.MemorySegment
import java.lang.foreign.ValueLayout

data class LayerUvTransformParams(
    val layerId: Int,
    val projectionCode: Int,
    val tiling: Float,
    val offsetU: Float = 0f,
    val offsetV: Float = 0f,
    val rotationRad: Float = 0f,
    val triplanarHardness: Float = 4f,
    val tileEdgeBlend: Float = 0f,
)

data class Paint2dUdimDabParams(
    val layerId: Int,
    val u: Float,
    val v: Float,
    val channelMask: Int,
    val r: Float,
    val g: Float,
    val b: Float,
    val metallic: Float,
    val roughness: Float,
    val height: Float,
    val radiusUv: Float,
    val strength: Float,
    val falloff: FalloffCurve = FalloffCurve.Smooth,
    val eraser: Boolean = false,
    val paintMask: Boolean = false,
    val maskValue: Float = 1f,
)

data class ReprojectStrokesParams(val meshId: Long, val tileWidth: Int, val tileHeight: Int, val udimCols: Int = 1, val udimRows: Int = 1)

private const val MAX_SEAM_BLEND_PX = 8
private const val DEFAULT_FACE_GROUP_FEATHER_PX = 1.5f
private const val DEFAULT_DISPLACE_MIDLEVEL = 0.5f
private const val MAX_UDIM_COLS = 10
private const val MAX_UDIM_ROWS = 4

fun DittoSceneMaterialStack.setLayerUvTransform(p: LayerUvTransformParams): Boolean = (
    scene.native.udimFaceGroup.dmMatStackSetLayerUvTransform.invokeExact(
        stackPtr,
        p.layerId,
        p.projectionCode,
        p.tiling,
        p.offsetU,
        p.offsetV,
        p.rotationRad,
        p.triplanarHardness,
        p.tileEdgeBlend,
    ) as Int
    ) != 0

fun DittoSceneMaterialStack.setActiveFaceGroup(groupId: Int?): Boolean = (
    scene.native.udimFaceGroup.dmMatStackSetActiveFaceGroup.invokeExact(
        stackPtr,
        if (groupId != null) 1 else 0,
        groupId ?: 0,
    ) as Int
    ) != 0

fun DittoSceneMaterialStack.setSeamBlendPx(seamBlendPx: Int): Boolean = (
    scene.native.udimFaceGroup.dmMatStackSetSeamBlend.invokeExact(stackPtr, seamBlendPx.coerceIn(0, MAX_SEAM_BLEND_PX)) as Int
    ) != 0

fun DittoSceneMaterialStack.setBrushEmissive(r: Float, g: Float, b: Float): Boolean = (
    scene.native.udimFaceGroup.dmMatStackSetBrushEmissive.invokeExact(stackPtr, r, g, b) as Int
    ) != 0

fun DittoSceneMaterialStack.addFaceGroupMask(layerId: Int, groupId: Int, featherPx: Float = DEFAULT_FACE_GROUP_FEATHER_PX): Boolean = (
    scene.native.udimFaceGroup.dmMatStackAddMaskFaceGroup.invokeExact(stackPtr, layerId, groupId, featherPx) as Int
    ) != 0

/** Moves the vertices of a mesh along their normals by the painted height of [paint]. Returns how many moved. */
fun DittoScene.displaceMesh(
    meshId: Long,
    paint: List<DittoSceneMaterialStack>,
    strength: Float,
    midlevel: Float = DEFAULT_DISPLACE_MIDLEVEL,
): Int = Arena.ofConfined().use { arena ->
    native.udimFaceGroup.dmMeshDisplaceByStacks.invokeExact(scenePtr, meshId, paint.pointers(arena), paint.size, strength, midlevel) as Int
}

fun DittoSceneMaterialStack.exportUdimTilePng(channelCode: Int, tileU: Int, tileV: Int): ByteArray {
    val size = scene.native.udimFaceGroup.dmMatStackExportUdimTilePng.invokeExact(
        stackPtr,
        channelCode,
        tileU,
        tileV,
        MemorySegment.NULL,
        0L,
    ) as Long
    if (size <= 0L) return ByteArray(0)
    return Arena.ofConfined().use { arena ->
        val buf = arena.allocate(ValueLayout.JAVA_BYTE, size)
        scene.native.udimFaceGroup.dmMatStackExportUdimTilePng.invokeExact(
            stackPtr,
            channelCode,
            tileU,
            tileV,
            buf,
            size,
        ) as Long
        val out = ByteArray(size.toInt())
        MemorySegment.copy(buf, ValueLayout.JAVA_BYTE, 0L, out, 0, out.size)
        out
    }
}

fun DittoSceneMaterialStack.paint2dUdimDab(p: Paint2dUdimDabParams): Int = scene.native.udimFaceGroup.dmMatStackPaint2dUdim.invokeExact(
    stackPtr,
    p.layerId,
    p.u,
    p.v,
    p.channelMask,
    p.r,
    p.g,
    p.b,
    p.metallic,
    p.roughness,
    p.height,
    p.radiusUv,
    p.strength,
    p.falloff.code,
    if (p.eraser) 1 else 0,
    if (p.paintMask) 1 else 0,
    p.maskValue,
) as Int

fun DittoSceneMaterialStack.reprojectStrokes(p: ReprojectStrokesParams): Int {
    val cols = p.udimCols.coerceIn(1, MAX_UDIM_COLS)
    val rows = p.udimRows.coerceIn(1, MAX_UDIM_ROWS)
    val replayed = scene.native.udimFaceGroup.dmMatStackReprojectStrokes.invokeExact(
        stackPtr,
        scene.scenePtr,
        p.meshId,
        p.tileWidth,
        p.tileHeight,
        cols,
        rows,
    ) as Int
    udimCols = cols
    udimRows = rows
    width = p.tileWidth * cols
    height = p.tileHeight * rows
    return replayed
}

fun DittoSceneMaterialStack.strokeCount(): Int = scene.native.udimFaceGroup.dmMatStackStrokeCount.invokeExact(stackPtr) as Int
