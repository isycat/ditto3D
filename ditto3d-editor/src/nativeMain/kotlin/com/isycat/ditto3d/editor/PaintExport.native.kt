@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.ditto3d.editor

import cnames.structs.DmScene
import com.isycat.ditto3d.core.NativeSceneActor
import com.isycat.ditto3d.core.NormalMapFormat
import com.isycat.ditto3d.core.PbrExportPreset
import com.isycat.ditto3d.kernel.GlbTextureFormat
import com.isycat.ditto3d.kernel.cinterop.dm_io_export_glb_scene_with_stacks
import com.isycat.ditto3d.kernel.cinterop.dm_io_export_material_file
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_baked_height_range
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_evaluate_dirty
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_export_exr
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_export_packed_png
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_export_png
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_export_udim_tile_png
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_fill_gaps_argb_flipped
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_glow_strength
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_set_normal_flip_green
import com.isycat.ditto3d.viewport.Texture2D
import com.isycat.editormodule.host.systemHost
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArrayOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.toKString
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import platform.posix.getenv
import platform.posix.size_tVar
import toolkit.files.FilePath

private const val CHANNEL_EMISSIVE = 5

internal actual val exportsHaveFolders: Boolean = true

internal actual suspend fun saveToExports(mesh: String, name: String, bytes: ByteArray) {
    val home = getenv("HOME")?.toKString()?.takeIf { it.isNotBlank() }
        ?: getenv("USERPROFILE")?.toKString()?.takeIf { it.isNotBlank() }
        ?: "."
    systemHost.files.write(FilePath.of("${home.trimEnd('/', '\\')}/ditto3D-exports/$mesh/$name"), bytes)
}

internal actual suspend fun Ditto3dPaintController.exportPaintMaps(set: PaintSet, baseName: String, preset: PbrExportPreset): Int {
    val normalFormat = doc.state.projectSettings.normalMapFormat
    val outputs = doc.actor.runOnKernel { sc ->
        val stack = ensureStackSync(sc, set)
        dm_mat_stack_evaluate_dirty(stack.ptr)
        dm_mat_stack_set_normal_flip_green(stack.ptr, if (normalFormat == NormalMapFormat.DirectX) 1u else 0u)
        if (preset == PbrExportPreset.StandardWebp) {
            packStackTextures(set, stack).webpMaps(normalFormat).mapNotNull { (suffix, texture) ->
                val filled = with(texture) { Texture2D(width, height, withoutGaps(stack, pixels)) }
                NativeImageCodec.encodeTextureToWebp(filled)?.takeIf { it.isNotEmpty() }?.let { "$suffix.webp" to it }
            }
        } else {
            preset.paintMaps(
                stack.udimCols,
                stack.udimRows,
                dm_mat_stack_baked_height_range(stack.ptr),
                dm_mat_stack_glow_strength(stack.ptr),
            ).mapNotNull { map ->
                val bytes = when (map.kind) {
                    PaintMapKind.Channel -> exportChannelPng(stack, map.code)
                    PaintMapKind.Tile -> exportUdimTilePng(stack, map.code, map.u, map.v)
                    PaintMapKind.Packed -> exportPackedPng(stack, map.code)
                    PaintMapKind.Exr -> exportExrBytes(stack)
                }
                bytes?.takeIf { it.isNotEmpty() }?.let { map.suffix to it }
            }
        }
    }
    for ((suffix, bytes) in outputs) saveToExports(baseName, "${baseName}_$suffix", bytes)
    return outputs.size
}

internal actual suspend fun Ditto3dPaintController.exportPaintedGlb(meshId: Long, textures: GlbTextureFormat): ByteArray {
    val sets = setsForExport(meshId)
    return doc.actor.runOnKernel { scene ->
        val painted = evaluatedStacks(sets)
        val skeleton = doc.platform.rigsByObjectId[doc.skeletonOf(meshId)]
        memScoped {
            val length = alloc<size_tVar>()
            val count = painted.size.toUInt()
            val format = textures.code.toUInt()
            val bytes =
                dm_io_export_glb_scene_with_stacks(scene, meshId.toULong(), skeleton, pointers(painted), count, format, length.ptr)
            NativeSceneActor.copyAndFreeBytes(bytes, length.value.toLong())
        }
    }
}

internal actual suspend fun Ditto3dPaintController.exportMaterialXFile(
    meshId: Long,
    name: String,
    folder: String,
    index: Int,
): MaterialXFile? {
    val sets = setsForExport(meshId).ifEmpty { return null }
    return doc.actor.runOnKernel { scene ->
        val painted = evaluatedStacks(sets)
        memScoped {
            val length = alloc<size_tVar>()
            val bytes = dm_io_export_material_file(
                scene,
                meshId.toULong(),
                pointers(painted),
                painted.size.toUInt(),
                name,
                folder,
                index.toUInt(),
                length.ptr,
            )
            materialXFile(NativeSceneActor.copyAndFreeBytes(bytes, length.value.toLong()))
        }
    }
}

/** A picture of the whole texture, in which the space between the UV islands shows the nearest pixel of one, as files need it. */
private fun withoutGaps(stack: NativeMaterialStackHandle, argb: IntArray): IntArray = argb.copyOf().also { filled ->
    val isFilled = filled.usePinned { dm_mat_stack_fill_gaps_argb_flipped(stack.ptr, it.addressOf(0), filled.size.toUInt()) }
    check(isFilled != 0) { "The picture is not as large as the texture" }
}

private fun exportChannelPng(stack: NativeMaterialStackHandle, code: Int): ByteArray = memScoped {
    val len = alloc<size_tVar>()
    val srgb = if (code == 0 || code == CHANNEL_EMISSIVE) 1u else 0u
    val ptr = dm_mat_stack_export_png(stack.ptr, code.toUInt(), 0u, srgb, len.ptr)
    NativeSceneActor.copyAndFreeBytes(ptr, len.value.toLong())
}

private fun exportUdimTilePng(stack: NativeMaterialStackHandle, code: Int, tileU: Int, tileV: Int): ByteArray? {
    val needed = dm_mat_stack_export_udim_tile_png(stack.ptr, code.toUInt(), tileU.toUInt(), tileV.toUInt(), null, 0u).toInt()
    if (needed <= 0) return null
    val out = ByteArray(needed)
    val written = out.usePinned { pin ->
        dm_mat_stack_export_udim_tile_png(
            stack.ptr,
            code.toUInt(),
            tileU.toUInt(),
            tileV.toUInt(),
            pin.addressOf(0).reinterpret(),
            needed.convert(),
        ).toInt()
    }
    return if (written > 0) out.copyOf(written.coerceAtMost(needed)) else null
}

private fun exportPackedPng(stack: NativeMaterialStackHandle, code: Int): ByteArray = memScoped {
    val len = alloc<size_tVar>()
    val ptr = dm_mat_stack_export_packed_png(stack.ptr, code.toUInt(), len.ptr)
    NativeSceneActor.copyAndFreeBytes(ptr, len.value.toLong())
}

private fun exportExrBytes(stack: NativeMaterialStackHandle): ByteArray = memScoped {
    val len = alloc<size_tVar>()
    val ptr = dm_mat_stack_export_exr(stack.ptr, 1u, len.ptr)
    NativeSceneActor.copyAndFreeBytes(ptr, len.value.toLong())
}
