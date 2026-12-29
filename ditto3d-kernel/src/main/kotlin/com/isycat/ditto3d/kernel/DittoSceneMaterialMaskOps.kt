package com.isycat.ditto3d.kernel

import java.lang.foreign.Arena
import java.lang.foreign.MemorySegment
import java.lang.foreign.ValueLayout

data class SampledPbr(val r: Float, val g: Float, val b: Float, val metallic: Float, val roughness: Float, val height: Float)

data class MaskDab3dParams(
    val layerId: Int,
    val cx: Float,
    val cy: Float,
    val cz: Float,
    val targetValue: Float,
    val radius: Float,
    val strength: Float,
    val falloff: FalloffCurve,
    val symmetryMask: Int,
)

data class ParticleDab3dParams(
    val layerId: Int,
    val ex: Float,
    val ey: Float,
    val ez: Float,
    val kindCode: Int,
    val r: Float,
    val g: Float,
    val b: Float,
    val metallic: Float,
    val roughness: Float,
    val height: Float,
    val radius: Float,
    val strength: Float,
    val seed: Int,
)

fun DittoSceneMaterialStack.duplicateLayer(layerId: Int): Int =
    scene.native.ops.dmMatStackDuplicateLayer.invokeExact(stackPtr, layerId) as Int

fun DittoSceneMaterialStack.addMaskFill(layerId: Int, white: Boolean): Boolean =
    (scene.native.ops.dmMatStackAddMaskFill.invokeExact(stackPtr, layerId, if (white) 1 else 0) as Int) != 0

fun DittoSceneMaterialStack.invertMask(layerId: Int): Boolean =
    (scene.native.ops.dmMatStackInvertMask.invokeExact(stackPtr, layerId) as Int) != 0

fun DittoSceneMaterialStack.clearMask(layerId: Int): Boolean =
    (scene.native.ops.dmMatStackClearMask.invokeExact(stackPtr, layerId) as Int) != 0

fun DittoSceneMaterialStack.setLayerProjection(layerId: Int, projMode: Int, tiling: Float = 1f, triplanarHardness: Float = 4f): Boolean = (
    scene.native.ops.dmMatStackSetLayerProjection.invokeExact(
        stackPtr,
        layerId,
        projMode,
        tiling,
        triplanarHardness,
    ) as Int
    ) != 0

fun DittoSceneMaterialStack.paintMask3dDab(meshId: Long, p: MaskDab3dParams): Int = scene.native.ops.dmMatStackPaintMask3dDab.invokeExact(
    stackPtr,
    scene.scenePtr,
    meshId,
    p.layerId,
    p.cx,
    p.cy,
    p.cz,
    p.targetValue,
    p.radius,
    p.strength,
    p.falloff.code,
    p.symmetryMask,
) as Int

fun DittoSceneMaterialStack.paintParticleBrush(meshId: Long, p: ParticleDab3dParams): Int =
    scene.native.ops.dmMatStackPaintParticleBrush.invokeExact(
        stackPtr,
        scene.scenePtr,
        meshId,
        p.layerId,
        p.ex,
        p.ey,
        p.ez,
        p.kindCode,
        DEFAULT_PARTICLE_COUNT,
        DEFAULT_PARTICLE_STEPS,
        0f,
        DEFAULT_GRAVITY_Y,
        0f,
        p.r,
        p.g,
        p.b,
        1f,
        p.metallic,
        p.roughness,
        p.height,
        p.radius,
        p.strength,
        p.seed,
    ) as Int

fun DittoSceneMaterialStack.samplePbrAtWorld(meshId: Long, x: Float, y: Float, z: Float): SampledPbr? = Arena.ofConfined().use { arena ->
    val out = arena.allocate(ValueLayout.JAVA_FLOAT, SAMPLE_PBR_FLOATS)
    val ok = (
        scene.native.ops.dmMatStackSamplePbrAtWorld.invokeExact(
            stackPtr,
            scene.scenePtr,
            meshId,
            x,
            y,
            z,
            out,
        ) as Int
        ) != 0
    if (!ok) {
        null
    } else {
        SampledPbr(
            r = out.get(ValueLayout.JAVA_FLOAT, 0L),
            g = out.get(ValueLayout.JAVA_FLOAT, FLOAT_BYTES),
            b = out.get(ValueLayout.JAVA_FLOAT, FLOAT_BYTES * 2L),
            metallic = out.get(ValueLayout.JAVA_FLOAT, FLOAT_BYTES * IDX_METALLIC),
            roughness = out.get(ValueLayout.JAVA_FLOAT, FLOAT_BYTES * IDX_ROUGHNESS),
            height = out.get(ValueLayout.JAVA_FLOAT, FLOAT_BYTES * IDX_HEIGHT),
        )
    }
}

fun DittoSceneMaterialStack.exportChannelPng(channelIndex: Int, srgb: Boolean = channelIndex == 0 || channelIndex == EMISSIVE): ByteArray =
    Arena.ofConfined().use { arena ->
        val outLen = arena.allocate(ValueLayout.JAVA_LONG)
        val ptr = scene.native.ops.dmMatStackExportPng.invokeExact(
            stackPtr,
            channelIndex,
            0,
            if (srgb) 1 else 0,
            outLen,
        ) as MemorySegment
        if (ptr == MemorySegment.NULL) return@use ByteArray(0)
        val len = outLen.get(ValueLayout.JAVA_LONG, 0L)
        try {
            if (len <= 0L) ByteArray(0) else ptr.reinterpret(len).toArray(ValueLayout.JAVA_BYTE)
        } finally {
            scene.native.dmBytesFree.invokeExact(ptr, len)
        }
    }

private const val DEFAULT_PARTICLE_COUNT = 12
private const val DEFAULT_PARTICLE_STEPS = 14
private const val DEFAULT_GRAVITY_Y = -0.35f
private const val SAMPLE_PBR_FLOATS = 6L
private const val FLOAT_BYTES = 4L
private const val IDX_METALLIC = 3L
private const val IDX_ROUGHNESS = 4L
private const val IDX_HEIGHT = 5L
private const val EMISSIVE = 5
