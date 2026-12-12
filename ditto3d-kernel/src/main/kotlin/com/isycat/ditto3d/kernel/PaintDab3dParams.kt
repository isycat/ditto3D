package com.isycat.ditto3d.kernel

import java.lang.foreign.Arena
import java.lang.foreign.MemorySegment
import java.lang.foreign.ValueLayout

private const val LAYER_NAME_CAP = 256
private const val CURV_GRUNGE_AMOUNT = 0.25f
private const val AO_GRUNGE_AMOUNT = 0.2f
private const val DEFAULT_GRUNGE_SCALE = 4.0f

data class FillValuesParams(
    val layerId: Int,
    val r: Float,
    val g: Float,
    val b: Float,
    val a: Float = 1f,
    val metallic: Float = 0f,
    val roughness: Float = 0.45f,
    val height: Float = 0f,
    val emissiveR: Float = 0f,
    val emissiveG: Float = 0f,
    val emissiveB: Float = 0f,
)

data class NativePbrMapBuffers(
    val width: Int,
    val height: Int,
    val baseArgb: MemorySegment,
    val aormArgb: MemorySegment,
    val emissiveArgb: MemorySegment,
)

data class MaterialDab3dParams(
    val dab: PaintDab3dParams,
    val symOriginX: Float = 0f,
    val symOriginY: Float = 0f,
    val symOriginZ: Float = 0f,
    val radialCount: Int = 1,
    val radialAxis: Int = 1,
    val tiling: Float = 1f,
    val maps: NativePbrMapBuffers? = null,
)

data class PaintDab3dParams(
    val layerId: Int,
    val cx: Float,
    val cy: Float,
    val cz: Float,
    val channelMask: Int = 0xFF,
    val r: Float = 0.8f,
    val g: Float = 0.8f,
    val b: Float = 0.8f,
    val a: Float = 1f,
    val metallic: Float = 0f,
    val roughness: Float = 0.45f,
    val height: Float = 0.5f,
    val radius: Float = 0.25f,
    val strength: Float = 0.85f,
    val falloff: FalloffCurve = FalloffCurve.Smooth,
    val symmetryMask: Int = 0,
    val eraser: Boolean = false,
    val recordUndo: Boolean = true,
)

fun DittoSceneMaterialStack.listLayers(): List<NativeMaterialLayerInfo> = Arena.ofConfined().use { arena ->
    val count = layerCount()
    val outId = arena.allocate(ValueLayout.JAVA_INT)
    val outKind = arena.allocate(ValueLayout.JAVA_INT)
    val outVis = arena.allocate(ValueLayout.JAVA_INT)
    val outOp = arena.allocate(ValueLayout.JAVA_FLOAT)
    val outBlend = arena.allocate(ValueLayout.JAVA_INT)
    val outCh = arena.allocate(ValueLayout.JAVA_INT)
    val nameBuf = arena.allocate(LAYER_NAME_CAP.toLong())
    List(count.coerceAtLeast(0)) { idx ->
        val nameLen = scene.native.surface.dmMatStackLayerInfo.invokeExact(
            stackPtr,
            idx,
            outId,
            outKind,
            outVis,
            outOp,
            outBlend,
            outCh,
            nameBuf,
            LAYER_NAME_CAP,
        ) as Int
        val name = if (nameLen > 0) {
            String(nameBuf.asSlice(0L, nameLen.toLong()).toArray(ValueLayout.JAVA_BYTE), Charsets.UTF_8)
        } else {
            "Layer ${idx + 1}"
        }
        val id = outId.get(ValueLayout.JAVA_INT, 0L)
        NativeMaterialLayerInfo(
            id = id,
            kind = outKind.get(ValueLayout.JAVA_INT, 0L),
            visible = outVis.get(ValueLayout.JAVA_INT, 0L) != 0,
            opacity = outOp.get(ValueLayout.JAVA_FLOAT, 0L),
            blendMode = outBlend.get(ValueLayout.JAVA_INT, 0L),
            name = name,
            channelMask = outCh.get(ValueLayout.JAVA_INT, 0L),
            hasMask = hasMask(id),
        )
    }
}

fun DittoSceneMaterialStack.setLayerProps(
    layerId: Int,
    visible: Boolean,
    opacity: Float,
    blendMode: Int = 0,
    channelMask: Int = 0xFF,
): Boolean = (
    scene.native.creative.dmMatStackSetLayerProps.invokeExact(
        stackPtr,
        layerId,
        if (visible) 1 else 0,
        opacity,
        blendMode,
        channelMask,
    ) as Int
    ) != 0

fun DittoSceneMaterialStack.removeLayer(layerId: Int): Boolean =
    (scene.native.ops.dmMatStackRemoveLayer.invokeExact(stackPtr, layerId) as Int) != 0

fun DittoSceneMaterialStack.moveLayer(fromIdx: Int, toIdx: Int): Boolean =
    (scene.native.ops.dmMatStackMoveLayer.invokeExact(stackPtr, fromIdx, toIdx) as Int) != 0

fun DittoSceneMaterialStack.addCurvatureMask(layerId: Int, balance: Float = 0.5f, contrast: Float = 0.7f): Boolean = (
    scene.native.ops.dmMatStackAddMaskCurvature.invokeExact(
        stackPtr,
        layerId,
        balance,
        contrast,
        0,
        CURV_GRUNGE_AMOUNT,
        DEFAULT_GRUNGE_SCALE,
        1,
        0,
        1.0f,
    ) as Int
    ) != 0

fun DittoSceneMaterialStack.addAoMask(layerId: Int, balance: Float = 0.5f, contrast: Float = 0.65f): Boolean = (
    scene.native.ops.dmMatStackAddMaskAo.invokeExact(
        stackPtr,
        layerId,
        balance,
        contrast,
        1,
        AO_GRUNGE_AMOUNT,
        DEFAULT_GRUNGE_SCALE,
        2,
        0,
        1.0f,
    ) as Int
    ) != 0

fun DittoSceneMaterialStack.paint3dDab(meshId: Long, p: PaintDab3dParams): Int = scene.native.ops.dmMatStackPaint3dDabEx.invokeExact(
    stackPtr,
    scene.scenePtr,
    meshId,
    p.layerId,
    p.cx,
    p.cy,
    p.cz,
    p.channelMask,
    p.r,
    p.g,
    p.b,
    p.a,
    p.metallic,
    p.roughness,
    p.height,
    p.radius,
    p.strength,
    p.falloff.code,
    p.symmetryMask,
    if (p.eraser) 1 else 0,
    0f,
    0f,
    if (p.recordUndo) 1 else 0,
) as Int

fun DittoSceneMaterialStack.polygonFill3d(meshId: Long, seedTri: Int, p: PaintDab3dParams, fillMode: Int = 0): Int =
    scene.native.ops.dmMatStackPolygonFill3d.invokeExact(
        stackPtr,
        scene.scenePtr,
        meshId,
        p.layerId,
        seedTri,
        fillMode,
        0,
        p.channelMask,
        p.r,
        p.g,
        p.b,
        p.a,
        p.metallic,
        p.roughness,
        p.height,
        1f,
    ) as Int

fun DittoSceneMaterialStack.registerCustomChannel(name: String, r: Float = 0f, g: Float = 0f, b: Float = 0f, a: Float = 1f): Boolean =
    Arena.ofConfined().use { arena ->
        val cStr = arena.allocateFrom(name)
        (scene.native.ops.dmMatStackRegisterCustomChannel.invokeExact(stackPtr, cStr, r, g, b, a, 0, 0, 0) as Int) != 0
    }
