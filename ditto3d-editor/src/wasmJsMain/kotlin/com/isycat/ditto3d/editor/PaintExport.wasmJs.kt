@file:OptIn(ExperimentalWasmJsInterop::class)

package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.NormalMapFormat
import com.isycat.ditto3d.core.PbrExportPreset
import com.isycat.ditto3d.core.toBytes
import com.isycat.ditto3d.core.toInts
import com.isycat.ditto3d.core.toJsBytes
import com.isycat.ditto3d.core.toJsInts
import com.isycat.ditto3d.kernel.GlbTextureFormat
import kotlinx.coroutines.sync.withLock

internal actual val exportsHaveFolders: Boolean = false

internal actual suspend fun saveToExports(mesh: String, name: String, bytes: ByteArray) {
    WebPlatformFileBridge.saveExportFile(name, bytes)
}

internal actual suspend fun Ditto3dPaintController.exportPaintMaps(set: PaintSet, baseName: String, preset: PbrExportPreset): Int {
    val normalFormat = doc.state.projectSettings.normalMapFormat

    suspend fun save(suffix: String, bytes: ByteArray?) = bytes != null && bytes.isNotEmpty() &&
        WebPlatformFileBridge.saveExportFile("${baseName}_$suffix", bytes)

    if (preset == PbrExportPreset.StandardWebp) {
        return readStack(set).second.webpMaps(normalFormat).count { (suffix, texture) ->
            save("$suffix.webp", WebPlatformImageCodec.encodeWebp(texture.width, texture.height, withoutGaps(set, texture.pixels)))
        }
    }
    return changes.withLock {
        ensureStack(set)
        val actor = doc.actor
        val dimensions = toGrid(actor.paintCommand(set, "grid"))
        actor.paintCommand(set, "normalFormat", if (normalFormat == NormalMapFormat.DirectX) 1 else 0)
        preset.paintMaps(dimensions.columns, dimensions.rows, dimensions.heightRange, dimensions.glowStrength).count { map ->
            save(map.suffix, actor.paintCommand(set, "export${map.kind.name}", map.code, map.u, map.v).toBytes())
        }
    }
}

/** A picture of the whole texture, in which the space between the UV islands shows the nearest pixel of one, as files need it. */
private suspend fun Ditto3dPaintController.withoutGaps(set: PaintSet, argb: IntArray): IntArray {
    val pixels = JsArray<JsAny?>().also { it[0] = argb.toJsInts() }
    return changes.withLock { doc.actor.paintCommand(set, "withoutGaps", maps = pixels) }.toInts(argb.size)
}

internal actual suspend fun Ditto3dPaintController.exportPaintedGlb(meshId: Long, textures: GlbTextureFormat): ByteArray {
    val sets = setsForExport(meshId).map { it.key }
    return changes.withLock { doc.actor.exportPaintedGlb(meshId, sets, doc.skeletonOf(meshId), textures) }
}

internal actual suspend fun Ditto3dPaintController.exportMaterialXFile(
    meshId: Long,
    name: String,
    folder: String,
    index: Int,
): MaterialXFile? {
    val sets = setsForExport(meshId).ifEmpty { return null }
    val texts = JsArray<JsAny?>()
    (listOf(name, folder) + sets.map { it.key }).forEachIndexed { at, text -> texts[at] = text.encodeToByteArray().toJsBytes() }
    return changes.withLock { materialXFile(doc.actor.paintCommand(sets.first(), "exportMaterialX", index, maps = texts).toBytes()) }
}

private external interface PaintGrid : JsAny {
    val columns: Int
    val rows: Int
    val heightRange: Float
    val glowStrength: Float
}

@JsFun("(value) => value")
private external fun toGrid(value: JsAny): PaintGrid
