package com.isycat.ditto3d.editor

import com.isycat.ditto3d.kernel.BisectPlaneSpec
import com.isycat.ditto3d.kernel.LineDrillSpec
import com.isycat.ditto3d.kernel.PlaneSpec

internal expect suspend fun Ditto3dDocument.bisectPlane(meshId: Long, spec: BisectPlaneSpec)

internal expect suspend fun Ditto3dDocument.booleanSplit(meshA: Long, meshB: Long): Pair<Long, Long>?

internal expect suspend fun Ditto3dDocument.lineDrillHole(meshId: Long, spec: LineDrillSpec): Int

internal expect suspend fun Ditto3dDocument.meshBoolean(meshA: Long, meshB: Long, op: Int)

internal expect suspend fun Ditto3dDocument.planarCut(
    meshId: Long,
    plane: PlaneSpec,
    keepPositive: Boolean = true,
    capHoles: Boolean = true,
): Int

internal expect suspend fun Ditto3dDocument.planarSplit(meshId: Long, plane: PlaneSpec, capHoles: Boolean = true): Pair<Long, Long>?
