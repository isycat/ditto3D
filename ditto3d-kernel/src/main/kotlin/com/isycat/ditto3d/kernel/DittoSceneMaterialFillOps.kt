package com.isycat.ditto3d.kernel

/** Edge of a fill layer's maps and the edge that would match the texture's detail, or null for a layer without maps. */
fun DittoSceneMaterialStack.fillMapDetail(layerId: Int): Pair<Int, Int>? {
    val packed = scene.native.ops.dmMatStackFillMapDetail.invokeExact(stackPtr, layerId) as Long
    return if (packed == 0L) null else packed.toInt() to (packed ushr Int.SIZE_BITS).toInt()
}
