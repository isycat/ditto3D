package com.isycat.ditto3d.editor

import java.io.BufferedInputStream
import java.util.zip.ZipFile
import javax.xml.stream.XMLInputFactory
import javax.xml.stream.XMLStreamConstants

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
internal object ThreeMfColorDecoder {
    private const val STREAM_BUF = 32_768
    private const val NIBBLE_MASK = 0xF
    private const val SPLIT_MASK = 0x3
    private const val STATE_SHIFT = 2
    private const val EXTENDED_STATE = 3
    private const val EXTENDED_BASE = 3
    private const val MAX_EXTRUDER_SLOTS = 32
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

    fun readMetadata(zip: ZipFile): ThreeMfPaletteData {
        val filaments = readFilamentPalette(zip)
        val extruders = LinkedHashMap<String, Int>()
        val names = LinkedHashMap<String, String>()
        readModelSettings(zip, extruders, names)
        return ThreeMfPaletteData(filaments, extruders, names)
    }

    private fun readFilamentPalette(zip: ZipFile): List<FloatArray> {
        val entry = findZipEntryIgnoreCase(zip, "metadata/project_settings.config") ?: return emptyList()
        val text = zip.getInputStream(entry).bufferedReader(Charsets.UTF_8).use { it.readText() }
        val match = FILAMENT_ARRAY_RE.find(text) ?: return emptyList()
        return HEX_COLOR_RE.findAll(match.groupValues[1])
            .mapNotNull { parseHexRgb(it.groupValues[1]) }
            .toList()
    }

    private fun readModelSettings(zip: ZipFile, outExtruders: MutableMap<String, Int>, outNames: MutableMap<String, String>) {
        val entry = findZipEntryIgnoreCase(zip, "metadata/model_settings.config") ?: return
        val factory = XMLInputFactory.newInstance().apply {
            runCatching { setProperty(XMLInputFactory.SUPPORT_DTD, false) }
            runCatching { setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false) }
        }
        zip.getInputStream(entry).use { raw ->
            val reader = factory.createXMLStreamReader(BufferedInputStream(raw, STREAM_BUF))
            try {
                parseModelSettingsXml(reader, outExtruders, outNames)
            } finally {
                runCatching { reader.close() }
            }
        }
    }

    private fun parseModelSettingsXml(
        reader: javax.xml.stream.XMLStreamReader,
        outExtruders: MutableMap<String, Int>,
        outNames: MutableMap<String, String>,
    ) {
        var curObjId: String? = null
        var inPart = false
        while (reader.hasNext()) {
            when (reader.next()) {
                XMLStreamConstants.START_ELEMENT -> {
                    when (reader.localName) {
                        "object" -> curObjId = reader.getAttributeValue(null, "id")?.trim()
                        "part" -> inPart = true
                        "metadata" -> recordObjectMetadata(reader, curObjId, inPart, outExtruders, outNames)
                    }
                }
                XMLStreamConstants.END_ELEMENT -> when (reader.localName) {
                    "part" -> inPart = false
                    "object" -> curObjId = null
                }
            }
        }
    }

    private fun recordObjectMetadata(
        reader: javax.xml.stream.XMLStreamReader,
        curObjId: String?,
        inPart: Boolean,
        outExtruders: MutableMap<String, Int>,
        outNames: MutableMap<String, String>,
    ) {
        if (inPart || curObjId == null) return
        val key = reader.getAttributeValue(null, "key")
        val value = reader.getAttributeValue(null, "value")
        if (key == "extruder") value?.toIntOrNull()?.let { outExtruders[curObjId] = it }
        if (key == "name" && !value.isNullOrBlank()) outNames[curObjId] = value.trim()
    }

    private fun findZipEntryIgnoreCase(zip: ZipFile, targetLower: String): java.util.zip.ZipEntry? {
        val entries = zip.entries()
        while (entries.hasMoreElements()) {
            val e = entries.nextElement()
            if (!e.isDirectory && e.name.replace('\\', '/').trimStart('/').lowercase() == targetLower) {
                return e
            }
        }
        return null
    }

    fun parseHexRgb(raw: String): FloatArray? {
        val clean = raw.trim().removePrefix("#")
        if (clean.length < RGB_LEN) return null
        val rgb = clean.substring(0, RGB_LEN).toIntOrNull(HEX_RADIX) ?: return null
        // Cap pure white slightly below GpuViewportShaders' 0.98 default-clay sentinel so painted white stays bright.
        val r = (((rgb ushr SHIFT_R) and BYTE_MASK) / HEX_BYTE_MAX).coerceAtMost(WHITE_SAFE_MAX)
        val g = (((rgb ushr SHIFT_G) and BYTE_MASK) / HEX_BYTE_MAX).coerceAtMost(WHITE_SAFE_MAX)
        val b = ((rgb and BYTE_MASK) / HEX_BYTE_MAX).coerceAtMost(WHITE_SAFE_MAX)
        return floatArrayOf(r, g, b)
    }

    /**
     * Decodes a Bambu Studio / PrusaSlicer `paint_color` MMU segmentation string (read right-to-left)
     * into its dominant 1-based extruder index. Fast O(1) zero-allocation path for unsplit leaf
     * triangles (`"4"`, `"8"`, `"0C"`, `"7C"`, etc.), with recursive bit-tree fallback for
     * subdivided border triangles.
     */
    fun decodePaintColorExtruder(hex: String, defaultExtruder: Int): Int {
        val len = hex.length
        val root = if (len > 0) hexNibble(hex[len - 1]) else -1
        if (root < 0) return defaultExtruder
        val split = root and SPLIT_MASK
        return if (split == 0) {
            decodeLeafExtruder(root, hex, len - 2, defaultExtruder)
        } else {
            decodeSplitTreeDominant(hex, len, defaultExtruder)
        }
    }

    private fun decodeSplitTreeDominant(hex: String, len: Int, defaultExtruder: Int): Int {
        val counts = IntArray(MAX_EXTRUDER_SLOTS)
        val cursor = IntArray(1) { len - 1 }
        accumulateSubtree(hex, cursor, defaultExtruder, counts, depth = 0)
        var bestSlot = defaultExtruder
        var bestCount = 0
        for (slot in 1 until counts.size) {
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

    private fun accumulateSubtree(hex: String, cursor: IntArray, defaultExt: Int, counts: IntArray, depth: Int) {
        val idx = cursor[0]
        if (idx < 0 || depth > MAX_TREE_DEPTH) return
        val nibble = hexNibble(hex[idx])
        cursor[0] = idx - 1
        if (nibble < 0) return
        val split = nibble and SPLIT_MASK
        if (split == 0) {
            val state = (nibble ushr STATE_SHIFT) and SPLIT_MASK
            val ext = if (state == EXTENDED_STATE && cursor[0] >= 0) {
                val e = hexNibble(hex[cursor[0]])
                cursor[0] = cursor[0] - 1
                if (e >= 0) e + EXTENDED_BASE else defaultExt
            } else if (state in 1..2) {
                state
            } else {
                defaultExt
            }
            if (ext in counts.indices) counts[ext]++
            return
        }
        val children = split + 1
        repeat(children) {
            accumulateSubtree(hex, cursor, defaultExt, counts, depth + 1)
        }
    }

    private fun hexNibble(ch: Char): Int = when (ch) {
        in '0'..'9' -> ch - '0'
        in 'A'..'F' -> ch - 'A' + HEX_ALPHA_BASE
        in 'a'..'f' -> ch - 'a' + HEX_ALPHA_BASE
        else -> -1
    } and NIBBLE_MASK.let { if (ch in '0'..'9' || ch in 'A'..'F' || ch in 'a'..'f') it else -1 }
}
