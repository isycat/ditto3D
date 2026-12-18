package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.PbrExportPreset
import com.isycat.ditto3d.kernel.exportChannelPng
import com.isycat.ditto3d.kernel.exportExr
import com.isycat.ditto3d.kernel.exportMaterialX
import com.isycat.ditto3d.kernel.exportPackedPresetPng
import com.isycat.ditto3d.kernel.exportUdimTilePng
import java.nio.file.Files
import java.nio.file.Path

internal actual suspend fun Ditto3dPaintController.exportPaintMaps(meshId: Long, baseName: String, preset: PbrExportPreset): Int =
    doc.actor.runOnKernel { scene ->
        val stack = ensureStackSync(scene, meshId)
        stack.evaluateDirty()
        val folder = Files.createDirectories(Path.of(System.getProperty("user.home"), "ditto3D-exports", baseName))
        fun save(suffix: String, bytes: ByteArray?): Boolean {
            if (bytes == null || bytes.isEmpty()) return false
            Files.write(folder.resolve("${baseName}_$suffix"), bytes)
            return true
        }
        if (preset == PbrExportPreset.StandardWebp) {
            packStackTextures(meshId, stack).webpMaps().count { (suffix, texture) ->
                save("$suffix.webp", Ditto3dImageCodec.encodeTextureToWebp(texture))
            }
        } else {
            preset.paintMaps(stack.udimCols, stack.udimRows).count { map ->
                val bytes = when (map.kind) {
                    PaintMapKind.Channel -> stack.exportChannelPng(map.code)
                    PaintMapKind.Tile -> stack.exportUdimTilePng(map.code, map.u, map.v)
                    PaintMapKind.Packed -> stack.exportPackedPresetPng(map.code)
                    PaintMapKind.Exr -> stack.exportExr(halfFloat = true)
                    PaintMapKind.Mtlx -> stack.exportMaterialX(baseName)
                }
                save(map.suffix, bytes)
            }
        }
    }
