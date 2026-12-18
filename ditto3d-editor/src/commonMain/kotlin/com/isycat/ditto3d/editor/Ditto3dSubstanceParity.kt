package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.PbrExportPreset
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.viewport.PbrTextureSet
import kotlinx.coroutines.launch

internal object Ditto3dSubstanceParity {
    fun exportWithPreset(doc: Ditto3dDocument, preset: PbrExportPreset) {
        val meshId = doc.state.activeObjectId ?: return
        val baseName = (doc.state.activeObject()?.name ?: "mesh").replace(Regex("[^A-Za-z0-9_-]"), "_")
        doc.context.scope.launch {
            val count = doc.paint.exportPaintMaps(meshId, baseName, preset)
            if (count > 0) {
                val label = when (preset) {
                    PbrExportPreset.OpenExr16 -> Ditto3dStrings.paintExportedExr()
                    PbrExportPreset.OpenPbrMaterialX -> Ditto3dStrings.paintExportedMtlx()
                    else -> "${Ditto3dStrings.paintExportedMaps()} ($count)"
                }
                doc.announce(label)
            }
        }
    }
}

internal expect suspend fun Ditto3dPaintController.exportPaintMaps(meshId: Long, baseName: String, preset: PbrExportPreset): Int

internal fun PbrTextureSet.webpMaps() = listOfNotNull(
    baseColor?.let { "BaseColor" to it },
    aorm?.let { "AORM" to it },
    normal?.let { "Normal" to it },
    emissive?.let { "Emissive" to it },
)

internal enum class PaintMapKind { Channel, Tile, Packed, Exr, Mtlx }

internal data class PaintMap(val suffix: String, val kind: PaintMapKind, val code: Int, val u: Int = 0, val v: Int = 0)

internal fun PbrExportPreset.paintMaps(columns: Int, rows: Int): List<PaintMap> {
    val channels = listOf("BaseColor", "Metallic", "Roughness", "Height", "Normal", "Emissive", "AO")
    val png = channels.mapIndexed { i, name -> PaintMap("$name.png", PaintMapKind.Channel, i) }
    return when (this) {
        PbrExportPreset.OpenExr16 -> listOf(PaintMap("PBR.exr", PaintMapKind.Exr, 1))
        PbrExportPreset.OpenPbrMaterialX -> png + PaintMap("OpenPBR.mtlx", PaintMapKind.Mtlx, 0)
        PbrExportPreset.StandardPbr -> if (columns <= 1 && rows <= 1) {
            png
        } else {
            buildList {
                for (v in 0 until rows) {
                    for (u in 0 until columns) {
                        val tile = UDIM_BASE_ID + u + v * UDIM_ROW_STRIDE
                        for (i in 0..NORMAL_CHANNEL_IDX) add(PaintMap("${channels[i]}.$tile.png", PaintMapKind.Tile, i, u, v))
                    }
                }
            }
        }
        else -> {
            val suffix = when (this) {
                PbrExportPreset.UnrealOrm -> "ORM"
                PbrExportPreset.UnityMaskMap -> "MaskMap"
                PbrExportPreset.GltfMetallicRoughness -> "MetallicRoughness"
                else -> error("WebP uses packed textures")
            }
            listOf(png.first(), png[NORMAL_CHANNEL_IDX], PaintMap("$suffix.png", PaintMapKind.Packed, packCode))
        }
    }
}

private const val NORMAL_CHANNEL_IDX = 4
private const val UDIM_BASE_ID = 1001
private const val UDIM_ROW_STRIDE = 10
