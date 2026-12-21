@file:OptIn(ExperimentalWasmJsInterop::class)

package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.toBytes
import com.isycat.ditto3d.core.toJsBytes
import kotlinx.coroutines.sync.withLock

internal suspend fun Ditto3dPaintController.exportPaintedScene(): ByteArray = changes.withLock {
    val scene = doc.actor.exportProject(projectNames())
    if (ready.isEmpty() && !hasProjectExtras()) return@withLock scene
    val ids = doc.actor.projectMeshIds()
    val stacks = ids.filter { it in ready }.associateWith { doc.actor.paintCommand(it, "archive").toBytes() }
    appendProjectPaint(scene, stacks, ids)
}

internal actual suspend fun Ditto3dPaintController.restoreStack(mesh: Long, bytes: ByteArray) {
    changes.withLock {
        val maps = JsArray<JsAny?>()
        maps[0] = bytes.toJsBytes()
        doc.actor.paintCommand(mesh, "restore", maps = maps)
        ready.add(mesh)
        if (sentStampPreset?.first == mesh) sentStampPreset = null
    }
}
