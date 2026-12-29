package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.NormalMapFormat
import com.isycat.ditto3d.core.PbrExportPreset
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.kernel.GlbTextureFormat
import com.isycat.ditto3d.viewport.PbrTextureSet
import com.isycat.ditto3d.viewport.Texture2D
import com.isycat.ditto3d.viewport.linearToSrgb
import com.isycat.ditto3d.viewport.srgbToLinear
import kotlinx.coroutines.launch
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.roundToLong

internal object Ditto3dSubstanceParity {
    fun exportWithPreset(doc: Ditto3dDocument, preset: PbrExportPreset) {
        val meshId = doc.state.activeObjectId ?: return
        doc.context.scope.launch {
            doc.paint.finishEdits()
            val count = if (preset == PbrExportPreset.OpenPbrMaterialX) {
                val name = fileName(doc.state.activeObject()?.name ?: "mesh")
                doc.paint.saveMaterialXFiles(meshId, name, folder = "") { saveToExports(name, it.path, it.bytes) }
            } else {
                doc.paint.mapExports(meshId).sumOf { (set, name) -> doc.paint.exportPaintMaps(set, name, preset) }
            }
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

/** The sets of a mesh whose maps are exported, each with the name of its files. Those of a material carry its name. */
private suspend fun ScenePaintLayers.mapExports(mesh: Long): List<Pair<PaintSet, String>> {
    val info = doc.state.objectById(mesh)
    val name = info?.name ?: "mesh"
    val used = HashSet<String>()
    return setsForExport(mesh).ifEmpty { doc.shownPaintSets(mesh) }.map { set ->
        val material = set.slot?.let { info?.paintSlots?.getOrNull(it) }
        val file = fileName(listOfNotNull(name, material?.ifBlank { null }).joinToString("_"))
        set to if (used.add(file)) file else "${file}_${(set.slot ?: 0) + 1}".also(used::add)
    }
}

private fun fileName(name: String) = name.replace(Regex("[^A-Za-z0-9_-]"), "_")

/** Saves a file in the exports of [mesh]. */
internal expect suspend fun saveToExports(mesh: String, name: String, bytes: ByteArray)

/** Saves the maps of every preset but MaterialX, and returns how many there are. */
internal expect suspend fun Ditto3dPaintController.exportPaintMaps(set: PaintSet, baseName: String, preset: PbrExportPreset): Int

/** A `.glb` file whose materials contain the painted maps, one material for each material slot and UV tile. */
internal expect suspend fun Ditto3dPaintController.exportPaintedGlb(
    meshId: Long,
    textures: GlbTextureFormat = GlbTextureFormat.Webp,
): ByteArray

internal fun PbrTextureSet.webpMaps(normalFormat: NormalMapFormat): List<Pair<String, Texture2D>> = listOfNotNull(
    baseColor?.let { "BaseColor" to it },
    aorm?.let { "AORM" to it },
    normal?.let { "Normal" to if (normalFormat == NormalMapFormat.OpenGl) it.withFlippedGreen() else it },
    emissive?.let { if (hasGlowStrength) it.withEvenGlow() else "Emissive" to it },
)

/** Divides the glow by its largest strength, which its name tells, so that the map needs no strength for each texel. */
private fun Texture2D.withEvenGlow(): Pair<String, Texture2D> {
    fun strength(alpha: Int) = 1f + (OPAQUE - alpha) * (PbrTextureSet.STRONGEST_GLOW - 1f) / OPAQUE
    val source = pixels
    val strongest = strength(source.minOfOrNull { it ushr ALPHA_SHIFT } ?: OPAQUE)
    val tones = IntArray((OPAQUE + 1) * (OPAQUE + 1)) {
        val linear = srgbToLinear((it and OPAQUE) / OPAQUE.toFloat()) * strength(it ushr Byte.SIZE_BITS) / strongest
        (linearToSrgb(linear) * OPAQUE).roundToInt()
    }
    val even = IntArray(source.size) { at ->
        val pixel = source[at]
        val row = (pixel ushr ALPHA_SHIFT) shl Byte.SIZE_BITS
        val red = tones[row or ((pixel ushr Short.SIZE_BITS) and OPAQUE)]
        val green = tones[row or ((pixel ushr Byte.SIZE_BITS) and OPAQUE)]
        val blue = tones[row or (pixel and OPAQUE)]
        (OPAQUE shl ALPHA_SHIFT) or (red shl Short.SIZE_BITS) or (green shl Byte.SIZE_BITS) or blue
    }
    return glowName(strongest) to Texture2D(width, height, even)
}

/** What a map of the glow is called. One that is [strength] times brighter than its map says so. */
private fun glowName(strength: Float) = if (strength > 1f) "Emissive${PbrTextureSet.glowEnding(formatFourDigits(strength))}" else "Emissive"

/** The viewport keeps normal-map green pointing down the image, as DirectX does. OpenGL points it up. */
private fun Texture2D.withFlippedGreen(): Texture2D {
    val source = pixels
    return Texture2D(width, height, IntArray(source.size) { source[it] xor GREEN_MASK })
}

internal enum class PaintMapKind { Channel, Tile, Packed, Exr }

internal data class PaintMap(val suffix: String, val kind: PaintMapKind, val code: Int, val u: Int = 0, val v: Int = 0)

/**
 * [heightRange] is the distance that white stands for in the baked height map. Zero means that there is no such map.
 * [glowStrength] is how many times brighter the glow is than its map.
 */
internal fun PbrExportPreset.paintMaps(columns: Int, rows: Int, heightRange: Float = 0f, glowStrength: Float = 1f): List<PaintMap> {
    val bakedHeight = "BakedHeight_${formatFourDigits(heightRange)}"
    val glow = glowName(glowStrength)
    val png = CHANNEL_NAMES.mapIndexed { i, name -> PaintMap("${name ?: glow}.png", PaintMapKind.Channel, i) }
    return when (this) {
        PbrExportPreset.OpenExr16 -> listOf(PaintMap("PBR.exr", PaintMapKind.Exr, 1))
        PbrExportPreset.StandardPbr -> if (columns <= 1 && rows <= 1) {
            if (heightRange > 0f) png + PaintMap("$bakedHeight.png", PaintMapKind.Channel, BAKED_HEIGHT_IDX) else png
        } else {
            tileMaps(columns, rows, glow, bakedHeight.takeIf { heightRange > 0f })
        }
        else -> {
            val suffix = when (this) {
                PbrExportPreset.UnrealOrm -> "ORM"
                PbrExportPreset.UnityMaskMap -> "MaskMap"
                PbrExportPreset.GltfMetallicRoughness -> "MetallicRoughness"
                else -> error("$this has no list of maps")
            }
            listOf(png.first(), png[NORMAL_CHANNEL_IDX], PaintMap("$suffix.png", PaintMapKind.Packed, packCode))
        }
    }
}

private fun tileMaps(columns: Int, rows: Int, glow: String, bakedHeight: String?): List<PaintMap> = buildList {
    for (v in 0 until rows) {
        for (u in 0 until columns) {
            val tile = UDIM_BASE_ID + u + v * UDIM_ROW_STRIDE
            TILE_CHANNEL_NAMES.forEachIndexed { code, name -> add(PaintMap("${name ?: glow}.$tile.png", PaintMapKind.Tile, code, u, v)) }
            if (bakedHeight != null) add(PaintMap("$bakedHeight.$tile.png", PaintMapKind.Tile, BAKED_HEIGHT_IDX, u, v))
        }
    }
}

/** Four significant digits, because the size of a mesh can be anything. */
internal fun formatFourDigits(range: Float): String {
    if (range <= 0f) return "0"
    val decimals = (HEIGHT_DIGITS - 1 - floor(log10(range)).toInt()).coerceIn(0, MAX_HEIGHT_DECIMALS)
    val digits = (range.toDouble() * 10.0.pow(decimals)).roundToLong().toString().padStart(decimals + 1, '0')
    return if (decimals == 0) digits else digits.dropLast(decimals) + "." + digits.takeLast(decimals)
}

/** In the order of the codes that the kernel uses for whole maps, and for single tiles. The glow has no fixed name. */
private val CHANNEL_NAMES = listOf("BaseColor", "Metallic", "Roughness", "Height", "Normal", null, "AO")
private val TILE_CHANNEL_NAMES = listOf("BaseColor", "Metallic", "Roughness", "Height", "Normal", "AO", null)

private const val HEIGHT_DIGITS = 4
private const val MAX_HEIGHT_DECIMALS = 9
private const val BAKED_HEIGHT_IDX = 7
private const val OPAQUE = 0xFF
private const val ALPHA_SHIFT = 24
private const val GREEN_MASK = 0x0000FF00
private const val NORMAL_CHANNEL_IDX = 4
private const val UDIM_BASE_ID = 1001
private const val UDIM_ROW_STRIDE = 10
