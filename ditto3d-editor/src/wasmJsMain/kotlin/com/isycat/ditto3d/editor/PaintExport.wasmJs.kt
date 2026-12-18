@file:OptIn(ExperimentalWasmJsInterop::class)

package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.PbrExportPreset
import com.isycat.ditto3d.core.toBytes
import com.isycat.ditto3d.core.toJsBytes
import kotlinx.coroutines.sync.withLock

internal actual suspend fun Ditto3dPaintController.exportPaintMaps(meshId: Long, baseName: String, preset: PbrExportPreset): Int {
    suspend fun save(suffix: String, bytes: ByteArray?) = bytes != null && bytes.isNotEmpty() &&
        WebPlatformFileBridge.saveExportFile("${baseName}_$suffix", bytes)

    if (preset == PbrExportPreset.StandardWebp) {
        return readStack(meshId).second.webpMaps().count { (suffix, texture) ->
            save("$suffix.webp", WebPlatformImageCodec.encodeWebp(texture.width, texture.height, texture.pixels))
        }
    }
    return changes.withLock {
        ensureStack(meshId)
        val actor = doc.actor
        val dimensions = toGrid(actor.paintCommand(meshId, "grid"))
        preset.paintMaps(dimensions.columns, dimensions.rows).count { map ->
            val bytes = if (map.kind == PaintMapKind.Mtlx) {
                val nameMaps = JsArray<JsAny?>().also { it[0] = baseName.encodeToByteArray().toJsBytes() }
                actor.paintCommand(meshId, "exportMtlx", maps = nameMaps)
            } else {
                actor.paintCommand(meshId, "export${map.kind.name}", map.code, map.u, map.v)
            }
            save(map.suffix, bytes.toBytes())
        }
    }
}

private external interface PaintGrid : JsAny {
    val columns: Int
    val rows: Int
}

@JsFun("(value) => value")
private external fun toGrid(value: JsAny): PaintGrid
