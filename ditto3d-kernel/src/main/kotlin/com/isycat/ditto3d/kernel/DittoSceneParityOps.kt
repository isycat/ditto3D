package com.isycat.ditto3d.kernel

import java.lang.foreign.Arena
import java.lang.foreign.MemorySegment
import java.lang.foreign.ValueLayout

private fun Arena.copyBytes(bytes: ByteArray): MemorySegment {
    val seg = allocate(ValueLayout.JAVA_BYTE, bytes.size.toLong())
    MemorySegment.copy(bytes, 0, seg, ValueLayout.JAVA_BYTE, 0L, bytes.size)
    return seg
}

private fun Arena.copyFloats(floats: FloatArray): MemorySegment {
    val seg = allocate(ValueLayout.JAVA_FLOAT, floats.size.toLong())
    MemorySegment.copy(floats, 0, seg, ValueLayout.JAVA_FLOAT, 0L, floats.size)
    return seg
}

fun DittoSceneMaterialStack.renameLayer(layerId: Int, name: String): Boolean = Arena.ofConfined().use { arena ->
    val bytes = name.toByteArray(Charsets.UTF_8)
    if (bytes.isEmpty()) return@use false
    val seg = arena.copyBytes(bytes)
    (scene.native.parity.dmMatStackRenameLayer.invokeExact(stackPtr, layerId, seg, bytes.size.toLong()) as Int) != 0
}

fun DittoSceneMaterialStack.hasMask(layerId: Int): Boolean =
    (scene.native.parity.dmMatStackHasMask.invokeExact(stackPtr, layerId) as Int) != 0

fun DittoSceneMaterialStack.addWorldNormalMask(
    layerId: Int,
    dx: Float = 0f,
    dy: Float = 1f,
    dz: Float = 0f,
    balance: Float = 0.5f,
    contrast: Float = 0.65f,
): Boolean = (scene.native.parity.dmMatStackAddMaskWorldNormal.invokeExact(stackPtr, layerId, dx, dy, dz, balance, contrast) as Int) != 0

fun DittoSceneMaterialStack.addPositionMask(
    layerId: Int,
    axis: Int = 1,
    minVal: Float = 0f,
    maxVal: Float = 0.5f,
    invert: Boolean = true,
): Boolean = (
    scene.native.parity.dmMatStackAddMaskPosition.invokeExact(
        stackPtr,
        layerId,
        axis,
        minVal,
        maxVal,
        if (invert) 1 else 0,
    ) as Int
    ) != 0

fun DittoSceneMaterialStack.setAnchorName(layerId: Int, name: String?): Boolean = Arena.ofConfined().use { arena ->
    if (name.isNullOrBlank()) {
        (scene.native.parity.dmMatStackSetAnchor.invokeExact(stackPtr, layerId, MemorySegment.NULL, 0L) as Int) != 0
    } else {
        val bytes = name.toByteArray(Charsets.UTF_8)
        val seg = arena.copyBytes(bytes)
        (scene.native.parity.dmMatStackSetAnchor.invokeExact(stackPtr, layerId, seg, bytes.size.toLong()) as Int) != 0
    }
}

private const val DM_KEEP_BRUSH_ALPHA: Int = -1

fun DittoSceneMaterialStack.setBrushAlpha(width: Int, height: Int, data: FloatArray?, angleRad: Float = 0f): Boolean {
    if (data == null || width <= 0 || height <= 0) {
        return (scene.native.parity.dmMatStackSetBrushAlpha.invokeExact(stackPtr, width, height, MemorySegment.NULL, angleRad) as Int) != 0
    }
    return Arena.ofConfined().use { arena ->
        val seg = arena.copyFloats(data)
        (scene.native.parity.dmMatStackSetBrushAlpha.invokeExact(stackPtr, width, height, seg, angleRad) as Int) != 0
    }
}

/** Rotates the stack's already-loaded brush alpha in O(1) without copying pixels across FFI. */
fun DittoSceneMaterialStack.setBrushAlphaAngle(angleRad: Float): Boolean =
    (scene.native.parity.dmMatStackSetBrushAlpha.invokeExact(stackPtr, DM_KEEP_BRUSH_ALPHA, 0, MemorySegment.NULL, angleRad) as Int) != 0

data class SmudgeDabParams(
    val layerId: Int,
    val px: Float,
    val py: Float,
    val pz: Float,
    val cx: Float,
    val cy: Float,
    val cz: Float,
    val radius: Float,
    val strength: Float,
    val falloff: FalloffCurve,
)

fun DittoSceneMaterialStack.paint3dSmudge(meshId: Long, p: SmudgeDabParams): Int = scene.native.parity.dmMatStackPaint3dSmudge.invokeExact(
    stackPtr,
    scene.scenePtr,
    meshId,
    p.layerId,
    p.px,
    p.py,
    p.pz,
    p.cx,
    p.cy,
    p.cz,
    p.radius,
    p.strength,
    p.falloff.code,
) as Int

/** A picture of the whole texture, in which the space between the UV islands shows the nearest pixel of one, as files need it. */
fun DittoSceneMaterialStack.withoutGaps(argb: IntArray): IntArray = Arena.ofConfined().use { arena ->
    val pixels = arena.allocate(ValueLayout.JAVA_INT, argb.size.toLong())
    MemorySegment.copy(argb, 0, pixels, ValueLayout.JAVA_INT, 0L, argb.size)
    val isFilled = scene.native.parity.dmMatStackFillGaps.invokeExact(stackPtr, pixels, argb.size) as Int
    check(isFilled != 0) { "The picture is not as large as the texture" }
    pixels.toArray(ValueLayout.JAVA_INT)
}

fun DittoSceneMaterialStack.exportPackedPresetPng(presetCode: Int): ByteArray = Arena.ofConfined().use { arena ->
    val outLen = arena.allocate(ValueLayout.JAVA_LONG)
    val ptr = scene.native.parity.dmMatStackExportPackedPng.invokeExact(stackPtr, presetCode, outLen) as MemorySegment
    if (ptr == MemorySegment.NULL) return@use ByteArray(0)
    val len = outLen.get(ValueLayout.JAVA_LONG, 0L)
    try {
        if (len <= 0L) ByteArray(0) else ptr.reinterpret(len).toArray(ValueLayout.JAVA_BYTE)
    } finally {
        scene.native.dmBytesFree.invokeExact(ptr, len)
    }
}
