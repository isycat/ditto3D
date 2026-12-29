@file:OptIn(ExperimentalWasmJsInterop::class)

package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.WasmSceneActor
import com.isycat.ditto3d.core.paintCommandRaw
import com.isycat.ditto3d.kernel.RayHit
import com.isycat.ditto3d.kernel.RayQuery

/** How the scene worker names a set of paint layers. Its first part is always the mesh. */
internal val PaintSet.key: String get() = if (slot == null && look == 0) mesh.toString() else "$mesh:${slot ?: ""}:$look"

/** The material slot as the worker takes it. */
internal val PaintSet.slotCode: Int get() = slot ?: WHOLE_MESH

internal suspend fun WasmSceneActor.paintCommand(
    set: PaintSet,
    command: String,
    vararg arguments: Number,
    maps: JsArray<JsAny?>? = null,
): JsAny = paintCommand(set.key, command, *arguments, maps = maps)

internal suspend fun WasmSceneActor.paintCommandRaw(
    set: PaintSet,
    command: String,
    arguments: List<Number>,
    maps: JsArray<JsAny?>? = null,
): JsAny? = paintCommandRaw(set.key, command, arguments, maps)

/** What a ray meets of the faces that a set is for, or of the whole mesh while the set has no layers. */
internal suspend fun WasmSceneActor.raycastPaint(set: PaintSet, ray: RayQuery): RayHit? {
    val hit = asNumbers(with(ray) { paintCommand(set, "raycast", ox, oy, oz, dx, dy, dz, tMax) })
    if (hit.length == 0) return null
    fun at(index: Int) = checkNotNull(hit[index]).toDouble().toFloat()
    return RayHit(
        t = at(0),
        triIndex = at(1).toInt(),
        faceIndex = at(2).toInt(),
        posX = at(index = 3),
        posY = at(index = 4),
        posZ = at(index = 5),
        normX = at(index = 6),
        normY = at(index = 7),
        normZ = at(index = 8),
    )
}

/** The material slot under a ray, which is the [chosen] one where several lie in the same place. */
internal suspend fun WasmSceneActor.pickPaintSlot(meshId: Long, ray: RayQuery, chosen: Int): Int? = with(ray) {
    asInt(paintCommand(PaintSet(meshId), "pickSlot", ox, oy, oz, dx, dy, dz, tMax, chosen)).takeIf { it >= 0 }
}

private const val WHOLE_MESH = -1
