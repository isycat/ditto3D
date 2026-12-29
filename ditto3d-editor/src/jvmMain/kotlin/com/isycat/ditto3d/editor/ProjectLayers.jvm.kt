package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.ProjectSource
import com.isycat.ditto3d.kernel.archivePaint
import com.isycat.ditto3d.kernel.belongTo
import com.isycat.ditto3d.kernel.restorePaint
import toolkit.files.FilePath
import toolkit.files.FileStore

internal suspend fun Ditto3dPaintController.exportKernelProject(contents: ProjectContents): KernelProject = doc.actor.runOnKernel { scene ->
    contents.names.forEach { (id, name) -> check(scene.surface.setMeshName(id, name)) }
    val rigs = contents.skeletons.map { doc.rigsByObjectId.getValue(it) }
    KernelProject(
        scene = BytesPiece(scene.interchange.exportProject(contents.meshes.toLongArray(), rigs)),
        paint = contents.painted.associateWith { PackedPaint(BytesPiece(stacks.getValue(it).archivePaint())) },
    )
}

internal actual suspend fun Ditto3dPaintController.restoreStack(set: PaintSet, source: ProjectSource, offset: Long, length: Long) {
    val bytes = source.read(offset, length.toInt())
    doc.actor.runOnKernel { scene ->
        check(set !in stacks)
        stacks[set] = scene.restorePaint(set.mesh, bytes).also {
            it.belongTo(set.slot)
            // The seams of the whole mesh are known so far, and other materials can share its edges.
            it.syncUvGutter(set.mesh)
        }
        pushedBrushStamps.remove(set)
    }
}

internal actual suspend fun writeInChunks(files: FileStore, file: FilePath, project: ProjectFile) = files.write(file, project.toByteArray())
