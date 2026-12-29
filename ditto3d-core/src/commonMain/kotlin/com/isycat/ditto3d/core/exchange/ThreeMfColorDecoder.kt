package com.isycat.ditto3d.core.exchange

import nl.adaptivity.xmlutil.XmlReader

internal class ThreeMfPaletteData(
    val filamentColorsRgb: List<FloatArray>,
    val defaultExtruderByObjId: Map<String, Int>,
    val objectNamesById: Map<String, String>,
) {
    fun filamentColor(extruder1Based: Int): FloatArray? {
        val idx = extruder1Based - 1
        return if (idx in filamentColorsRgb.indices) filamentColorsRgb[idx] else null
    }
}

/**
 * Decodes 3MF color information from:
 * 1. Bambu Studio / OrcaSlicer / PrusaSlicer `paint_color` MMU segmentation bit-trees paired with
 *    `Metadata/project_settings.config` (`filament_colour`) and `Metadata/model_settings.config`
 *    (base `extruder` and object display name).
 * 2. Standard 3MF Materials Extension `<m:colorgroup>` and `<basematerials>` (`pid`/`p1`/`p2`/`p3`).
 */
object ThreeMfColorDecoder {
    private const val SPLIT_MASK = 0x3
    private const val STATE_SHIFT = 2
    private const val EXTENDED_STATE = 3
    private const val EXTENDED_BASE = 3
    internal const val MAX_EXTRUDER_SLOTS = 32
    private const val MAX_TREE_DEPTH = 24
    private const val WHITE_SAFE_MAX = 0.97f
    private const val HEX_BYTE_MAX = 255f
    private const val RGB_LEN = 6
    private const val SHIFT_R = 16
    private const val SHIFT_G = 8
    private const val BYTE_MASK = 0xFF
    private const val HEX_RADIX = 16
    private const val HEX_ALPHA_BASE = 10

    private val FILAMENT_ARRAY_RE = Regex(""""filament_colour"\s*:\s*\[([^\]]*)\]""")
    private val HEX_COLOR_RE = Regex("""#([0-9A-Fa-f]{6,8})""")

    private const val PROJECT_SETTINGS = "metadata/project_settings.config"
    private const val MODEL_SETTINGS = "metadata/model_settings.config"

    internal fun reads(normalizedPath: String): Boolean = normalizedPath == PROJECT_SETTINGS || normalizedPath == MODEL_SETTINGS

    internal fun readMetadata(archive: ThreeMfArchive, entries: Map<String, String>): ThreeMfPaletteData {
        val filaments = entries[PROJECT_SETTINGS]?.let { readFilamentPalette(archive.readText(it)) }.orEmpty()
        val extruders = LinkedHashMap<String, Int>()
        val names = LinkedHashMap<String, String>()
        entries[MODEL_SETTINGS]?.let { entry ->
            readModelSettings(archive, entry, extruders, names)
        }
        return ThreeMfPaletteData(filaments, extruders, names)
    }

    private fun readFilamentPalette(text: String): List<FloatArray> {
        val match = FILAMENT_ARRAY_RE.find(text) ?: return emptyList()
        return HEX_COLOR_RE.findAll(match.groupValues[1])
            .mapNotNull { parseHexRgb(it.groupValues[1]) }
            .toList()
    }

    private fun readModelSettings(
        archive: ThreeMfArchive,
        entry: String,
        outExtruders: MutableMap<String, Int>,
        outNames: MutableMap<String, String>,
    ) {
        var curObjId: String? = null
        var inPart = false
        archive.readElements(
            entry,
            start = { element ->
                when (element.localName) {
                    "object" -> curObjId = element.attribute("id")?.trim()
                    "part" -> inPart = true
                    "metadata" -> recordObjectMetadata(element, curObjId, inPart, outExtruders, outNames)
                }
            },
            end = { name ->
                when (name) {
                    "part" -> inPart = false
                    "object" -> curObjId = null
                }
            },
        )
    }

    private fun recordObjectMetadata(
        reader: XmlReader,
        curObjId: String?,
        inPart: Boolean,
        outExtruders: MutableMap<String, Int>,
        outNames: MutableMap<String, String>,
    ) {
        if (inPart || curObjId == null) return
        val key = reader.attribute("key")
        val value = reader.attribute("value")
        if (key == "extruder") value?.toIntOrNull()?.let { outExtruders[curObjId] = it }
        if (key == "name" && !value.isNullOrBlank()) outNames[curObjId] = value.trim()
    }

    fun parseHexRgb(raw: String): FloatArray? {
        val clean = raw.trim().removePrefix("#")
        if (clean.length < RGB_LEN) return null
        val rgb = clean.substring(0, RGB_LEN).toIntOrNull(HEX_RADIX) ?: return null
        val color = floatArrayOf(
            ((rgb ushr SHIFT_R) and BYTE_MASK) / HEX_BYTE_MAX,
            ((rgb ushr SHIFT_G) and BYTE_MASK) / HEX_BYTE_MAX,
            (rgb and BYTE_MASK) / HEX_BYTE_MAX,
        )
        // The viewport shows vertices of more than 98 % white as unpainted, so painted white stays just below that.
        if (color.all { it > WHITE_SAFE_MAX }) color.fill(WHITE_SAFE_MAX)
        return color
    }

    /**
     * Decodes a Bambu Studio / PrusaSlicer `paint_color` MMU segmentation string (read right-to-left)
     * into its dominant 1-based extruder index. Fast O(1) zero-allocation path for unsplit leaf
     * triangles (`"4"`, `"8"`, `"0C"`, `"7C"`, etc.), with recursive bit-tree fallback for
     * subdivided border triangles.
     */
    fun decodePaintColorExtruder(hex: String, defaultExtruder: Int): Int = decodePaintColorExtruder(hex, defaultExtruder, null)

    internal fun decodePaintColorExtruder(hex: String, defaultExtruder: Int, scratchCounts: IntArray?): Int {
        val len = hex.length
        val root = if (len > 0) hexNibble(hex[len - 1]) else -1
        if (root < 0) return defaultExtruder
        val split = root and SPLIT_MASK
        return if (split == 0) {
            decodeLeafExtruder(root, hex, len - 2, defaultExtruder)
        } else {
            decodeSplitTreeDominant(hex, len, defaultExtruder, scratchCounts)
        }
    }

    private fun decodeSplitTreeDominant(hex: String, len: Int, defaultExtruder: Int, scratchCounts: IntArray?): Int {
        val counts = if (scratchCounts != null && scratchCounts.size >= MAX_EXTRUDER_SLOTS) {
            scratchCounts.fill(0, 0, MAX_EXTRUDER_SLOTS)
            scratchCounts
        } else {
            IntArray(MAX_EXTRUDER_SLOTS)
        }
        accumulateSubtree(hex, len - 1, defaultExtruder, counts, depth = 0)
        var bestSlot = defaultExtruder
        var bestCount = 0
        for (slot in 1 until MAX_EXTRUDER_SLOTS) {
            if (counts[slot] > bestCount) {
                bestCount = counts[slot]
                bestSlot = slot
            }
        }
        return bestSlot
    }

    private fun decodeLeafExtruder(nibble: Int, hex: String, nextIdx: Int, defaultExtruder: Int): Int {
        val state = (nibble ushr STATE_SHIFT) and SPLIT_MASK
        return when (state) {
            0 -> defaultExtruder
            1, 2 -> state
            EXTENDED_STATE -> {
                val ext = if (nextIdx >= 0) hexNibble(hex[nextIdx]) else -1
                if (ext >= 0) ext + EXTENDED_BASE else defaultExtruder
            }
            else -> defaultExtruder
        }
    }

    private fun accumulateSubtree(hex: String, startIdx: Int, defaultExt: Int, counts: IntArray, depth: Int): Int {
        if (startIdx < 0 || depth > MAX_TREE_DEPTH) return startIdx
        val nibble = hexNibble(hex[startIdx])
        var idx = startIdx - 1
        if (nibble < 0) return idx
        val split = nibble and SPLIT_MASK
        if (split == 0) {
            val state = (nibble ushr STATE_SHIFT) and SPLIT_MASK
            val ext = if (state == EXTENDED_STATE && idx >= 0) {
                val e = hexNibble(hex[idx])
                idx -= 1
                if (e >= 0) e + EXTENDED_BASE else defaultExt
            } else if (state in 1..2) {
                state
            } else {
                defaultExt
            }
            if (ext in counts.indices) counts[ext]++
            return idx
        }
        val children = split + 1
        repeat(children) {
            idx = accumulateSubtree(hex, idx, defaultExt, counts, depth + 1)
        }
        return idx
    }

    private fun hexNibble(ch: Char): Int = when (ch) {
        in '0'..'9' -> ch - '0'
        in 'A'..'F' -> ch - 'A' + HEX_ALPHA_BASE
        in 'a'..'f' -> ch - 'a' + HEX_ALPHA_BASE
        else -> -1
    }
}
