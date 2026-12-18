package com.isycat.ditto3d.kernel

import java.lang.foreign.Arena
import java.lang.foreign.MemorySegment
import java.lang.foreign.ValueLayout

private const val ANCHOR_BUF_BYTES = 256L

private fun Arena.allocBytes(bytes: ByteArray): MemorySegment {
    if (bytes.isEmpty()) return MemorySegment.NULL
    val seg = allocate(bytes.size.toLong())
    MemorySegment.copy(bytes, 0, seg, ValueLayout.JAVA_BYTE, 0L, bytes.size)
    return seg
}

data class LayerHierarchyInfo(val depth: Int, val parentGroupId: Int, val anchorName: String?)

data class AnchorMaskRefParams(
    val layerId: Int,
    val anchorName: String,
    val channelCode: Int = 0,
    val levelsLo: Float = 0f,
    val levelsHi: Float = 1f,
    val invert: Boolean = false,
    val blendMode: Int = 0,
    val opacity: Float = 1f,
)

data class CloneDab3dParams(
    val layerId: Int,
    val srcX: Float,
    val srcY: Float,
    val srcZ: Float,
    val dstX: Float,
    val dstY: Float,
    val dstZ: Float,
    val radius: Float,
    val strength: Float,
    val falloff: FalloffCurve = FalloffCurve.Smooth,
    val symmetryMask: Int = 0,
)

data class StencilDab3dParams(
    val dab: PaintDab3dParams,
    val rightX: Float,
    val rightY: Float,
    val rightZ: Float,
    val upX: Float,
    val upY: Float,
    val upZ: Float,
    val stencilScale: Float = 0.5f,
    val stencilAngleRad: Float = 0f,
    val patternCode: Int = 0,
    val stencilWidth: Int = 0,
    val stencilHeight: Int = 0,
    val stencilRgba: ByteArray? = null,
)

fun DittoSceneMaterialStack.layerHierarchyAt(index: Int): LayerHierarchyInfo = Arena.ofConfined().use { arena ->
    val depthSeg = arena.allocate(ValueLayout.JAVA_INT)
    val parentSeg = arena.allocate(ValueLayout.JAVA_INT)
    val anchorSeg = arena.allocate(ANCHOR_BUF_BYTES)
    val len = scene.native.paintDepth.dmMatStackLayerHierarchy.invokeExact(
        stackPtr,
        index,
        depthSeg,
        parentSeg,
        anchorSeg,
        ANCHOR_BUF_BYTES.toInt(),
    ) as Int
    val anchor = if (len > 0) {
        val bytes = ByteArray(len.coerceAtMost(ANCHOR_BUF_BYTES.toInt()))
        MemorySegment.copy(anchorSeg, ValueLayout.JAVA_BYTE, 0L, bytes, 0, bytes.size)
        bytes.decodeToString()
    } else {
        null
    }
    LayerHierarchyInfo(
        depth = depthSeg.get(ValueLayout.JAVA_INT, 0L),
        parentGroupId = parentSeg.get(ValueLayout.JAVA_INT, 0L),
        anchorName = anchor,
    )
}

fun DittoSceneMaterialStack.addGroupLayer(name: String, passThrough: Boolean = true): Int = Arena.ofConfined().use { arena ->
    val bytes = name.encodeToByteArray()
    val seg = arena.allocBytes(bytes)
    scene.native.paintDepth.dmMatStackAddGroupLayer.invokeExact(
        stackPtr,
        seg,
        bytes.size.toLong(),
        if (passThrough) 1 else 0,
    ) as Int
}

fun DittoSceneMaterialStack.moveLayerIntoGroup(layerId: Int, groupId: Int): Boolean =
    (scene.native.paintDepth.dmMatStackGroupMoveLayer.invokeExact(stackPtr, layerId, groupId) as Int) != 0

fun DittoSceneMaterialStack.addAnchorMaskRef(params: AnchorMaskRefParams): Boolean = Arena.ofConfined().use { arena ->
    val bytes = params.anchorName.encodeToByteArray()
    if (bytes.isEmpty()) return@use false
    val seg = arena.allocBytes(bytes)
    (
        scene.native.paintDepth.dmMatStackAddMaskAnchorRef.invokeExact(
            stackPtr,
            params.layerId,
            seg,
            bytes.size.toLong(),
            params.channelCode,
            params.levelsLo,
            params.levelsHi,
            if (params.invert) 1 else 0,
            params.blendMode,
            params.opacity,
        ) as Int
        ) != 0
}

fun DittoSceneMaterialStack.paint3dClone(meshId: Long, params: CloneDab3dParams): Int =
    scene.native.paintDepth.dmMatStackPaint3dClone.invokeExact(
        stackPtr,
        scene.scenePtr,
        meshId,
        params.layerId,
        params.srcX,
        params.srcY,
        params.srcZ,
        params.dstX,
        params.dstY,
        params.dstZ,
        params.radius,
        params.strength,
        params.falloff.code,
        params.symmetryMask,
    ) as Int

fun DittoSceneMaterialStack.paint3dStencil(meshId: Long, params: StencilDab3dParams): Int = Arena.ofConfined().use { arena ->
    val p = params.dab
    val rgba = params.stencilRgba
    val seg = if (rgba != null && rgba.isNotEmpty()) arena.allocBytes(rgba) else MemorySegment.NULL
    scene.native.paintDepth.dmMatStackPaint3dStencil.invokeExact(
        stackPtr,
        scene.scenePtr,
        meshId,
        p.layerId,
        p.cx,
        p.cy,
        p.cz,
        params.rightX,
        params.rightY,
        params.rightZ,
        params.upX,
        params.upY,
        params.upZ,
        params.stencilScale,
        params.stencilAngleRad,
        params.patternCode,
        params.stencilWidth,
        params.stencilHeight,
        seg,
        p.channelMask,
        p.r,
        p.g,
        p.b,
        p.metallic,
        p.roughness,
        p.height,
        p.radius,
        p.strength,
        p.falloff.code,
        p.symmetryMask,
    ) as Int
}

fun DittoSceneMaterialStack.importMaterialX(xml: String): Int = Arena.ofConfined().use { arena ->
    val bytes = xml.encodeToByteArray()
    if (bytes.isEmpty()) return@use 0
    val seg = arena.allocBytes(bytes)
    scene.native.paintDepth.dmMatStackImportMtlx.invokeExact(stackPtr, seg, bytes.size.toLong()) as Int
}

fun DittoSceneMaterialStack.setColorFormat(colorDepth: Int, colorSpace: Int, hdrUnclamped: Boolean): Boolean = (
    scene.native.paintDepth.dmMatStackSetColorFormat.invokeExact(
        stackPtr,
        colorDepth,
        colorSpace,
        if (hdrUnclamped) 1 else 0,
    ) as Int
    ) != 0
