package com.isycat.ditto3d.kernel

import java.lang.foreign.Arena
import java.lang.foreign.MemorySegment
import java.lang.foreign.ValueLayout

private const val NAME_BYTES = 256

/** The pictures inside the file that a mesh was just read from. */
fun DittoScene.importedPictures(meshId: Long): List<ImportedPicture> = Arena.ofConfined().use { arena ->
    val length = arena.allocate(ValueLayout.JAVA_LONG)
    val name = arena.allocate(NAME_BYTES.toLong())
    generateSequence(0) { it + 1 }.map { index ->
        val bytes = native.surface.dmMeshImportedPicture.invokeExact(scenePtr, meshId, index, length) as MemorySegment
        if (bytes.address() == 0L) return@map null
        val written = native.surface.dmMeshImportedPictureName.invokeExact(scenePtr, meshId, index, name, NAME_BYTES) as Int
        ImportedPicture(
            name = String(name.asSlice(0L, written.toLong()).toArray(ValueLayout.JAVA_BYTE), Charsets.UTF_8),
            bytes = bytes.reinterpret(length.get(ValueLayout.JAVA_LONG, 0L)).toArray(ValueLayout.JAVA_BYTE),
        )
    }.takeWhile { it != null }.filterNotNull().toList()
}

/** What the file says about each of the [slots] of a mesh that was just read. The kernel then lets go of it. */
fun DittoScene.takeImportedMaterials(meshId: Long, slots: Int, pictures: List<ImportedPicture>): List<ImportedMaterial?> =
    Arena.ofConfined().use { arena ->
        val words = arena.allocate(ValueLayout.JAVA_INT, ImportedMaterial.WORDS.toLong())
        val materials = List(slots) { slot ->
            val known = native.surface.dmMeshImportedMaterial.invokeExact(scenePtr, meshId, slot, words) as Int
            if (known != 0) ImportedMaterial.of(words.toArray(ValueLayout.JAVA_INT), pictures) else null
        }
        native.surface.dmMeshForgetImportedMaterials.invokeExact(scenePtr, meshId)
        materials
    }
