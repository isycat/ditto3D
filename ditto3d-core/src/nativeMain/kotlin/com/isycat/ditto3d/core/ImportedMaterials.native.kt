@file:OptIn(ExperimentalForeignApi::class)

package com.isycat.ditto3d.core

import cnames.structs.DmScene
import com.isycat.ditto3d.kernel.ImportedMaterial
import com.isycat.ditto3d.kernel.ImportedPicture
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_forget_imported_materials
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_imported_material
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_imported_picture
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_imported_picture_name
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.readBytes
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import platform.posix.size_tVar

private const val NAME_BYTES = 256

/** The pictures inside the file that a mesh was just read from. */
internal fun importedPictures(scene: CPointer<DmScene>, meshId: Long): List<ImportedPicture> = memScoped {
    val length = alloc<size_tVar>()
    val name = ByteArray(NAME_BYTES)
    generateSequence(0u) { it + 1u }.map { index ->
        val bytes = dm_mesh_imported_picture(scene, meshId.toULong(), index, length.ptr) ?: return@map null
        val written = name.usePinned { pin ->
            dm_mesh_imported_picture_name(scene, meshId.toULong(), index, pin.addressOf(0).reinterpret(), NAME_BYTES.convert())
        }
        ImportedPicture(name.decodeToString(0, written.toInt()), bytes.readBytes(length.value.toInt()))
    }.takeWhile { it != null }.filterNotNull().toList()
}

/** What the file says about each of the [slots] of a mesh that was just read. The kernel then lets go of it. */
internal fun takeImportedMaterials(
    scene: CPointer<DmScene>,
    meshId: Long,
    slots: Int,
    pictures: List<ImportedPicture>,
): List<ImportedMaterial?> {
    val words = IntArray(ImportedMaterial.WORDS)
    val materials = List(slots) { slot ->
        val known = words.usePinned { pin ->
            dm_mesh_imported_material(scene, meshId.toULong(), slot.toUInt(), pin.addressOf(0).reinterpret())
        }
        if (known != 0u) ImportedMaterial.of(words, pictures) else null
    }
    dm_mesh_forget_imported_materials(scene, meshId.toULong())
    return materials
}
