@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.NativeSceneActor
import com.isycat.ditto3d.core.PbrExportPreset
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_evaluate_dirty
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_export_exr
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_export_mtlx
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_export_packed_png
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_export_png
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_export_udim_tile_png
import com.isycat.editormodule.host.systemHost
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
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

internal actual suspend fun Ditto3dPaintController.exportPaintMaps(meshId: Long, baseName: String, preset: PbrExportPreset): Int {
    val outputs = doc.actor.runOnKernel { sc ->
        val stack = ensureStackSync(sc, meshId)
        dm_mat_stack_evaluate_dirty(stack.ptr)
        if (preset == PbrExportPreset.StandardWebp) {
            packStackTextures(meshId, stack).webpMaps().mapNotNull { (suffix, texture) ->
                NativeImageCodec.encodeTextureToWebp(texture)?.takeIf { it.isNotEmpty() }?.let { "$suffix.webp" to it }
            }
        } else {
            preset.paintMaps(stack.udimCols, stack.udimRows).mapNotNull { map ->
                val bytes = when (map.kind) {
                    PaintMapKind.Channel -> exportChannelPng(stack, map.code)
                    PaintMapKind.Tile -> exportUdimTilePng(stack, map.code, map.u, map.v)
                    PaintMapKind.Packed -> exportPackedPng(stack, map.code)
                    PaintMapKind.Exr -> exportExrBytes(stack)
                    PaintMapKind.Mtlx -> exportMtlxBytes(stack, baseName)
                }
                bytes?.takeIf { it.isNotEmpty() }?.let { map.suffix to it }
            }
        }
    }
    val home = getenv("HOME")?.toKString()?.takeIf { it.isNotBlank() }
        ?: getenv("USERPROFILE")?.toKString()?.takeIf { it.isNotBlank() }
        ?: "."
    val dir = "${home.trimEnd('/', '\\')}/ditto3D-exports/$baseName"
    val files = systemHost.files
    for ((suffix, bytes) in outputs) {
        files.write(FilePath.of("$dir/${baseName}_$suffix"), bytes)
    }
    return outputs.size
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

private fun exportMtlxBytes(stack: NativeMaterialStackHandle, materialName: String): ByteArray = memScoped {
    val len = alloc<size_tVar>()
    val ptr = dm_mat_stack_export_mtlx(stack.ptr, materialName, len.ptr)
    NativeSceneActor.copyAndFreeBytes(ptr, len.value.toLong())
}
