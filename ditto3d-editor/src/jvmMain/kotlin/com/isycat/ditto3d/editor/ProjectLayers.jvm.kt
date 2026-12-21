package com.isycat.ditto3d.editor

import com.isycat.ditto3d.kernel.archivePaint
import com.isycat.ditto3d.kernel.restorePaint

internal suspend fun Ditto3dPaintController.exportPaintedScene(): ByteArray = doc.actor.runOnKernel { scene ->
    projectNames().forEach { (id, name) -> check(scene.surface.setMeshName(id, name)) }
    val bytes = scene.interchange.exportD3d(doc.rig)
    if (stacks.isEmpty() && !hasProjectExtras()) return@runOnKernel bytes
    appendProjectPaint(bytes, stacks.mapValues { it.value.archivePaint() }, scene.meshIds().toList())
}

internal actual suspend fun Ditto3dPaintController.restoreStack(mesh: Long, bytes: ByteArray) {
    doc.actor.runOnKernel { scene ->
        check(mesh !in stacks)
        stacks[mesh] = scene.restorePaint(mesh, bytes)
        pushedBrushStamps.remove(mesh)
    }
}
