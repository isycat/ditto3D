package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.NormalMapFormat
import com.isycat.ditto3d.core.PbrExportPreset
import com.isycat.ditto3d.kernel.DittoScene
import com.isycat.ditto3d.kernel.DittoSceneMaterialStack
import com.isycat.ditto3d.kernel.GlbTextureFormat
import com.isycat.ditto3d.kernel.bakedHeightRange
import com.isycat.ditto3d.kernel.exportChannelPng
import com.isycat.ditto3d.kernel.exportExr
import com.isycat.ditto3d.kernel.exportPackedPresetPng
import com.isycat.ditto3d.kernel.exportUdimTilePng
import com.isycat.ditto3d.kernel.glowStrength
import com.isycat.ditto3d.kernel.setExportNormalsFlipGreen
import com.isycat.ditto3d.kernel.withoutGaps
import com.isycat.ditto3d.viewport.Texture2D
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.file.Files
import java.nio.file.Path

internal actual val exportsHaveFolders: Boolean = true

internal actual suspend fun saveToExports(mesh: String, name: String, bytes: ByteArray) {
    withContext(Dispatchers.IO) { Files.write(exportFolder(mesh).resolve(name), bytes) }
}

private fun exportFolder(mesh: String): Path = Files.createDirectories(Path.of(System.getProperty("user.home"), "ditto3D-exports", mesh))

internal actual suspend fun Ditto3dPaintController.exportPaintMaps(set: PaintSet, baseName: String, preset: PbrExportPreset): Int {
    val normalFormat = doc.state.projectSettings.normalMapFormat
    return doc.actor.runOnKernel { scene ->
        val stack = ensureStackSync(scene, set)
        stack.setExportNormalsFlipGreen(normalFormat == NormalMapFormat.DirectX)
        stack.evaluateDirty()
        val folder = exportFolder(baseName)
        fun save(suffix: String, bytes: ByteArray?): Boolean {
            if (bytes == null || bytes.isEmpty()) return false
            Files.write(folder.resolve("${baseName}_$suffix"), bytes)
            return true
        }
        if (preset == PbrExportPreset.StandardWebp) {
            packStackTextures(set, stack).webpMaps(normalFormat).count { (suffix, texture) ->
                val filled = with(texture) { Texture2D(width, height, stack.withoutGaps(pixels)) }
                save("$suffix.webp", Ditto3dImageCodec.encodeTextureToWebp(filled))
            }
        } else {
            preset.paintMaps(stack.udimCols, stack.udimRows, stack.bakedHeightRange(), stack.glowStrength()).count { map ->
                val bytes = when (map.kind) {
                    PaintMapKind.Channel -> stack.exportChannelPng(map.code)
                    PaintMapKind.Tile -> stack.exportUdimTilePng(map.code, map.u, map.v)
                    PaintMapKind.Packed -> stack.exportPackedPresetPng(map.code)
                    PaintMapKind.Exr -> stack.exportExr(halfFloat = true)
                }
                save(map.suffix, bytes)
            }
        }
    }
}

internal actual suspend fun Ditto3dPaintController.exportPaintedGlb(meshId: Long, textures: GlbTextureFormat): ByteArray {
    val sets = setsForExport(meshId)
    return doc.actor.runOnKernel { scene ->
        scene.interchange.exportGlb(meshId, doc.rigsByObjectId[doc.skeletonOf(meshId)], evaluatedStacks(sets), textures)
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
        materialXFile(scene.interchange.exportMaterialFile(meshId, evaluatedStacks(sets), name, folder, index))
    }
}

private fun Ditto3dPaintController.evaluatedStacks(sets: List<PaintSet>) = sets.mapNotNull { stacks[it] }.onEach { it.evaluateDirty() }
