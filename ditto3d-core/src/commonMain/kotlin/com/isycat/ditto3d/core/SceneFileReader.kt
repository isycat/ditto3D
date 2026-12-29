package com.isycat.ditto3d.core

import com.isycat.ditto3d.kernel.ImportedMaterial

data class SceneFileMesh(
    val id: Long,
    val name: String,
    val materialNames: List<String>,
    val visible: Boolean = true,
    /** What a file from another program says about each material, null where it says nothing. */
    val materials: List<ImportedMaterial?> = emptyList(),
)

data class SceneFileBone(val name: String, val parent: Int)

/** A skeleton from a file. Whoever reads the file has to give [handle] to an object, which then owns it. */
class SceneFileSkeleton(val handle: Long, val bones: List<SceneFileBone>)

class SceneFileContents(val meshes: List<SceneFileMesh>, val skeletons: List<SceneFileSkeleton>)

/** Reads archived meshes into the kernel scene that owns this document. */
interface SceneFileReader {
    /** Reads a file from another program. */
    suspend fun readSceneFile(extension: String, bytes: ByteArray): SceneFileContents

    /** Reads the kernel's part of a project, which is its first [length] bytes. The meshes come in the order of their ordinals. */
    suspend fun readProject(source: ProjectSource, length: Long): SceneFileContents

    /** All meshes in the kernel. Those of deleted objects stay there, so that undo can bring them back. */
    suspend fun meshIds(): List<Long>

    /** The names of the materials of a mesh, by slot. */
    suspend fun materialNames(meshId: Long): List<String>
}
