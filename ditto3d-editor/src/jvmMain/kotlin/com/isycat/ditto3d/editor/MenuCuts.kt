package com.isycat.ditto3d.editor

import com.isycat.ditto3d.kernel.BisectPlaneSpec
import com.isycat.ditto3d.kernel.LineDrillSpec
import com.isycat.ditto3d.kernel.PlaneSpec
import com.isycat.ditto3d.kernel.bisectPlane
import com.isycat.ditto3d.kernel.booleanSplit
import com.isycat.ditto3d.kernel.lineDrillHole
import com.isycat.ditto3d.kernel.meshBoolean
import com.isycat.ditto3d.kernel.planarCut
import com.isycat.ditto3d.kernel.planarSplit

internal actual suspend fun Ditto3dDocument.bisectPlane(meshId: Long, spec: BisectPlaneSpec) {
    actor.runOnKernel { it.edit.bisectPlane(meshId, spec) }
}

internal actual suspend fun Ditto3dDocument.booleanSplit(meshA: Long, meshB: Long): Pair<Long, Long>? =
    actor.runOnKernel { it.edit.booleanSplit(meshA, meshB) }

internal actual suspend fun Ditto3dDocument.lineDrillHole(meshId: Long, spec: LineDrillSpec): Int =
    actor.runOnKernel { it.edit.lineDrillHole(meshId, spec).triCount }

internal actual suspend fun Ditto3dDocument.meshBoolean(meshA: Long, meshB: Long, op: Int) {
    actor.runOnKernel { it.edit.meshBoolean(meshA, meshB, op) }
}

internal actual suspend fun Ditto3dDocument.planarCut(meshId: Long, plane: PlaneSpec, keepPositive: Boolean, capHoles: Boolean): Int =
    actor.runOnKernel { it.edit.planarCut(meshId, plane, keepPositive, capHoles).triCount }

internal actual suspend fun Ditto3dDocument.planarSplit(meshId: Long, plane: PlaneSpec, capHoles: Boolean): Pair<Long, Long>? =
    actor.runOnKernel { it.edit.planarSplit(meshId, plane, capHoles) }
