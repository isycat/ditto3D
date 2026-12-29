@file:OptIn(ExperimentalWasmJsInterop::class)

package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.ProjectSource
import com.isycat.ditto3d.core.toBytes
import com.isycat.ditto3d.core.toJsBytes
import kotlinx.coroutines.sync.withLock
import toolkit.files.FilePath
import toolkit.files.FileStore

internal suspend fun Ditto3dPaintController.exportKernelProject(contents: ProjectContents): KernelProject = changes.withLock {
    val scene = doc.actor.exportProject(contents.names, contents.meshes, contents.skeletons)
    val paint = contents.painted.associateWith { PackedPaint(BytesPiece(doc.actor.paintCommand(it, "archive").toBytes())) }
    KernelProject(BytesPiece(scene), paint)
}

internal actual suspend fun Ditto3dPaintController.restoreStack(set: PaintSet, source: ProjectSource, offset: Long, length: Long) {
    val bytes = source.read(offset, length.toInt())
    changes.withLock {
        val maps = JsArray<JsAny?>()
        maps[0] = bytes.toJsBytes()
        doc.actor.paintCommand(set, "restore", set.slotCode, maps = maps)
        ready.add(set)
        if (sentStampPreset?.first == set) sentStampPreset = null
    }
}

internal actual suspend fun writeInChunks(files: FileStore, file: FilePath, project: ProjectFile) = files.write(file, project.toByteArray())
