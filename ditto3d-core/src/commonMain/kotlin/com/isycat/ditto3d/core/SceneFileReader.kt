package com.isycat.ditto3d.core

data class SceneFileMesh(val id: Long, val name: String, val materialNames: List<String>)

/** Reads archived meshes into the kernel scene that owns this document. */
interface SceneFileReader {
    suspend fun readSceneFile(extension: String, bytes: ByteArray): List<SceneFileMesh>
}
