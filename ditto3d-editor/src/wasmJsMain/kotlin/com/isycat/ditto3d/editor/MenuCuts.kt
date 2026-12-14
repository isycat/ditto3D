package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.sceneMenu
import com.isycat.ditto3d.kernel.BisectPlaneSpec
import com.isycat.ditto3d.kernel.LineDrillSpec
import com.isycat.ditto3d.kernel.PlaneSpec

internal actual suspend fun Ditto3dDocument.bisectPlane(meshId: Long, spec: BisectPlaneSpec) {
    actor.sceneMenu(
        "bisectPlane",
        meshId,
        spec.ox,
        spec.oy,
        spec.oz,
        spec.nx,
        spec.ny,
        spec.nz,
        if (spec.clearInner) 1 else 0,
        if (spec.clearOuter) 1 else 0,
        if (spec.fillCap) 1 else 0,
    )
}

internal actual suspend fun Ditto3dDocument.booleanSplit(meshA: Long, meshB: Long): Pair<Long, Long>? =
    actor.sceneMenu("booleanSplit", meshA, other = meshB).splitIds()

internal actual suspend fun Ditto3dDocument.lineDrillHole(meshId: Long, spec: LineDrillSpec): Int =
    actor.sceneMenu("lineDrillHole", meshId, spec.ox, spec.oy, spec.oz, spec.dx, spec.dy, spec.dz, spec.radius, spec.segments).toInt()

internal actual suspend fun Ditto3dDocument.meshBoolean(meshA: Long, meshB: Long, op: Int) {
    actor.sceneMenu("meshBoolean", meshA, op, other = meshB)
}

internal actual suspend fun Ditto3dDocument.planarCut(meshId: Long, plane: PlaneSpec, keepPositive: Boolean, capHoles: Boolean): Int =
    actor.sceneMenu(
        "planarCut",
        meshId,
        plane.ox,
        plane.oy,
        plane.oz,
        plane.nx,
        plane.ny,
        plane.nz,
        if (keepPositive) 1 else 0,
        if (capHoles) 1 else 0,
    ).toInt()

internal actual suspend fun Ditto3dDocument.planarSplit(meshId: Long, plane: PlaneSpec, capHoles: Boolean): Pair<Long, Long>? =
    actor.sceneMenu("planarSplit", meshId, plane.ox, plane.oy, plane.oz, plane.nx, plane.ny, plane.nz, if (capHoles) 1 else 0).splitIds()

private fun String.splitIds(): Pair<Long, Long>? {
    if (isEmpty()) return null
    return substringBefore(',').toLong() to substringAfter(',').toLong()
}
