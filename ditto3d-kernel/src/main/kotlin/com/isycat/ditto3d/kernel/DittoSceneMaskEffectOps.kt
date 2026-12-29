package com.isycat.ditto3d.kernel

import java.lang.foreign.Arena
import java.lang.foreign.MemorySegment
import java.lang.foreign.ValueLayout

private const val MASK_EFFECT_BYTES = 128
private const val LAYER_FILTER_BYTES = 40
private const val STRUCT_ALIGNMENT = 4L
private const val MAP_CHANNELS = 4
private const val BAKED_MAP_KINDS = 8

/** A layer's mask effects as an array of `DmMaskEffect`. */
fun DittoSceneMaterialStack.maskEffects(layerId: Int): ByteArray = readStructs(MASK_EFFECT_BYTES) { out, cap ->
    scene.native.paintDepth.dmMatStackMaskEffects.invokeExact(stackPtr, layerId, out, cap) as Int
}

/** Replaces a layer's mask effects. Changes nothing and returns false when one of them is invalid. */
fun DittoSceneMaterialStack.setMaskEffects(layerId: Int, effects: ByteArray): Boolean = withStructs(effects) { input ->
    val count = effects.size / MASK_EFFECT_BYTES
    (scene.native.paintDepth.dmMatStackSetMaskEffects.invokeExact(stackPtr, layerId, input, count) as Int) != 0
}

/** Gives the picture or material at place [effect] among a layer's mask effects its texels. */
fun DittoSceneMaterialStack.setMaskMaps(layerId: Int, effect: Int, maps: NativePbrMapBuffers): Boolean = (
    scene.native.paintDepth.dmMatStackSetMaskMaps.invokeExact(
        stackPtr,
        layerId,
        effect,
        maps.width,
        maps.height,
        maps.baseArgb,
        maps.aormArgb,
        maps.emissiveArgb,
    ) as Int
    ) != 0

/** As [fillMapDetail], for a picture or material among a layer's mask effects. Its edge is 0 while it has no texels. */
fun DittoSceneMaterialStack.maskMapDetail(layerId: Int, effect: Int): Pair<Int, Int>? {
    val packed = scene.native.paintDepth.dmMatStackMaskMapDetail.invokeExact(stackPtr, layerId, effect) as Long
    return if (packed == 0L) null else packed.toInt() to (packed ushr Int.SIZE_BITS).toInt()
}

/** A layer's filters as an array of `DmLayerFilter`. */
fun DittoSceneMaterialStack.layerFilters(layerId: Int): ByteArray = readStructs(LAYER_FILTER_BYTES) { out, cap ->
    scene.native.paintDepth.dmMatStackLayerFilters.invokeExact(stackPtr, layerId, out, cap) as Int
}

/** Replaces a layer's filters. Changes nothing and returns false when one of them is invalid. */
fun DittoSceneMaterialStack.setLayerFilters(layerId: Int, filters: ByteArray): Boolean = withStructs(filters) { input ->
    val count = filters.size / LAYER_FILTER_BYTES
    (scene.native.paintDepth.dmMatStackSetLayerFilters.invokeExact(stackPtr, layerId, input, count) as Int) != 0
}

/** How steep the bumps are that painted height makes. */
var DittoSceneMaterialStack.heightStrength: Float
    get() = scene.native.paintDepth.dmMatStackHeightStrength.invokeExact(stackPtr) as Float
    set(value) {
        check((scene.native.paintDepth.dmMatStackSetHeightStrength.invokeExact(stackPtr, value) as Int) != 0)
    }

/** Reads an array of structs, whose length [read] returns whatever room it is given. */
private inline fun readStructs(size: Int, read: (out: MemorySegment, cap: Int) -> Int): ByteArray = Arena.ofConfined().use { arena ->
    val count = read(MemorySegment.NULL, 0)
    if (count <= 0) return@use ByteArray(0)
    val out = arena.allocate(count.toLong() * size, STRUCT_ALIGNMENT)
    val written = read(out, count)
    out.asSlice(0, minOf(count, written).toLong() * size).toArray(ValueLayout.JAVA_BYTE)
}

private inline fun withStructs(bytes: ByteArray, write: (MemorySegment) -> Boolean): Boolean = Arena.ofConfined().use { arena ->
    val input = arena.allocate(bytes.size.toLong().coerceAtLeast(1), STRUCT_ALIGNMENT)
    MemorySegment.copy(bytes, 0, input, ValueLayout.JAVA_BYTE, 0L, bytes.size)
    write(input)
}

fun DittoSceneMaterialStack.hasBakedMaps(): Boolean = (0 until BAKED_MAP_KINDS).any { bakedMap(it, size = 1) != null }

/** A baked map at the size of a node graph, or null when it has not been baked. */
fun DittoSceneMaterialStack.bakedMap(kind: Int, size: Int): MatGraphMeshMap? = Arena.ofConfined().use { arena ->
    val length = size * size * MAP_CHANNELS
    val out = arena.allocate(ValueLayout.JAVA_FLOAT, length.toLong())
    val read = scene.native.paintDepth.dmMatStackBakedMap.invokeExact(stackPtr, kind, size, size, out) as Int
    if (read == 0) null else MatGraphMeshMap(kind, size, size, out.toArray(ValueLayout.JAVA_FLOAT))
}
