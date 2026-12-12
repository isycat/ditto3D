package com.isycat.ditto3d.viewport

import com.isycat.ditto3d.kernel.DittoNativeImages
import java.nio.file.Files
import java.nio.file.Path
import kotlin.math.floor

enum class PbrChannelSolo {
    Lit,
    BaseColor,
    Normal,
    Roughness,
    Metallic,
    AmbientOcclusion,
    Emissive,
}

class Texture2D(val width: Int, val height: Int, val pixels: IntArray, initialRevision: Long = 0L) {
    @Volatile
    var revision: Long = initialRevision
        private set

    private var dirtyX0: Int = 0
    private var dirtyY0: Int = 0
    private var dirtyX1: Int = width
    private var dirtyY1: Int = height
    private var hasPartialDirty: Boolean = false

    fun bumpRevision(): Unit = synchronized(this) {
        hasPartialDirty = false
        dirtyX0 = 0
        dirtyY0 = 0
        dirtyX1 = width
        dirtyY1 = height
        revision++
    }

    fun markDirtyRect(x: Int, y: Int, w: Int, h: Int): Unit = synchronized(this) {
        val x0 = x.coerceIn(0, width)
        val y0 = y.coerceIn(0, height)
        val x1 = (x + w).coerceIn(x0, width)
        val y1 = (y + h).coerceIn(y0, height)
        if (x1 <= x0 || y1 <= y0) return
        if (hasPartialDirty) {
            dirtyX0 = minOf(dirtyX0, x0)
            dirtyY0 = minOf(dirtyY0, y0)
            dirtyX1 = maxOf(dirtyX1, x1)
            dirtyY1 = maxOf(dirtyY1, y1)
        } else {
            dirtyX0 = x0
            dirtyY0 = y0
            dirtyX1 = x1
            dirtyY1 = y1
            hasPartialDirty = true
        }
        revision++
    }

    fun consumeDirtyRect(): IntArray? = synchronized(this) {
        if (!hasPartialDirty) return null
        hasPartialDirty = false
        val dw = dirtyX1 - dirtyX0
        val dh = dirtyY1 - dirtyY0
        val isSubRect = dw < width || dh < height
        return if (dw > 0 && dh > 0 && isSubRect) {
            intArrayOf(dirtyX0, dirtyY0, dw, dh)
        } else {
            null
        }
    }

    internal fun consumeRevisionAndDirty(): Pair<Long, IntArray?> = synchronized(this) {
        val rev = revision
        val rect = if (!hasPartialDirty) {
            null
        } else {
            hasPartialDirty = false
            val dw = dirtyX1 - dirtyX0
            val dh = dirtyY1 - dirtyY0
            val isSubRect = dw < width || dh < height
            if (dw > 0 && dh > 0 && isSubRect) intArrayOf(dirtyX0, dirtyY0, dw, dh) else null
        }
        rev to rect
    }

    fun sampleArgb(u: Float, v: Float): Int {
        val wu = u - floor(u)
        val wv = 1f - (v - floor(v))
        val px = (wu * (width - 1)).toInt().coerceIn(0, width - 1)
        val py = (wv * (height - 1)).toInt().coerceIn(0, height - 1)
        return pixels[py * width + px]
    }

    companion object {
        fun loadPng(path: Path): Texture2D? {
            if (!Files.isRegularFile(path)) return null
            val bytes = Files.readAllBytes(path)
            val decoded = DittoNativeImages.decodePngArgb(bytes) ?: return null
            return Texture2D(decoded.width, decoded.height, decoded.argbPixels)
        }
    }
}

data class PbrTextureSet(
    val baseColor: Texture2D? = null,
    val aorm: Texture2D? = null,
    val emissive: Texture2D? = null,
    val normal: Texture2D? = null,
    val udimCols: Int = 1,
    val udimRows: Int = 1,
) {
    val hasAny: Boolean get() = baseColor != null || aorm != null || emissive != null || normal != null

    private data class TextureGroup(val key: String, val tokens: Set<String>, val files: List<Path>)

    companion object {
        private val CHANNEL_TOKENS = setOf(
            "basecolor",
            "base_color",
            "albedo",
            "diffuse",
            "color",
            "aorm",
            "orm",
            "metallicroughness",
            "roughness",
            "metallic",
            "ao",
            "emissive",
            "emission",
            "glow",
            "normal",
            "height",
            "opacity",
        )
        private val PRIMARY_HINTS = setOf("main", "body", "base", "primary", "character", "skin", "fur")
        private val ENGINE_PREFIXES = listOf("mi_", "mat_", "material_", "m_")
        private val ENGINE_SUFFIXES = listOf("_mat", "_material", "_inst", "_mi")

        fun discoverBeside(modelPath: Path): PbrTextureSet {
            val pngs = listCompanionPngs(modelPath)
            if (pngs.isEmpty()) return PbrTextureSet()
            val groups = groupCompanionPngs(pngs)
            val primary = pickPrimaryGroup(groups, emptySet())
            return buildTextureSet(primary?.files ?: pngs, mutableMapOf())
        }

        /**
         * Resolves companion PBR texture sets per FBX material slot name (for example mapping
         * `MI_bumblebear` -> `bumlebear_main_*` and `MI_bumblebear_accessories` -> `bumlebear_accessories_*`),
         * sharing decoded [Texture2D] instances across slots.
         */
        fun discoverMaterialSlots(modelPath: Path, materialNames: List<String>): List<PbrTextureSet> {
            val pngs = listCompanionPngs(modelPath)
            if (pngs.isEmpty()) return emptyList()
            val cache = mutableMapOf<Path, Texture2D?>()
            val groups = groupCompanionPngs(pngs)
            if (materialNames.isEmpty()) {
                val primary = pickPrimaryGroup(groups, emptySet())
                val single = buildTextureSet(primary?.files ?: pngs, cache)
                return if (single.hasAny) listOf(single) else emptyList()
            }
            val modelStemTokens = tokenizeStem(modelPath.fileName.toString().substringBeforeLast('.'))
            val matchedGroups = resolveGroupsForSlots(groups, materialNames, modelStemTokens)
            return matchedGroups.map { group ->
                buildTextureSet(group?.files ?: pngs, cache)
            }
        }

        internal fun resolveSlotGroupKeys(modelFileName: String, pngFileNames: List<String>, materialNames: List<String>): List<String?> {
            val groups = groupCompanionPngs(pngFileNames.map { Path.of(it) })
            val modelStemTokens = tokenizeStem(modelFileName.substringBeforeLast('.'))
            return resolveGroupsForSlots(groups, materialNames, modelStemTokens).map { it?.key }
        }

        private fun resolveGroupsForSlots(
            groups: List<TextureGroup>,
            materialNames: List<String>,
            modelStemTokens: Set<String>,
        ): List<TextureGroup?> {
            val commonGroupTokens = if (groups.size > 1) {
                groups.map { it.tokens }.reduce { acc, set -> acc intersect set }
            } else {
                emptySet()
            }
            val result = arrayOfNulls<TextureGroup>(materialNames.size)
            val claimed = mutableSetOf<String>()

            // Pass 1: match slots that carry specific descriptor tokens (e.g. accessories, wings, eyes).
            materialNames.forEachIndexed { idx, raw ->
                val specific = specificTokens(raw, modelStemTokens, commonGroupTokens)
                if (specific.isNotEmpty()) {
                    val best = groups
                        .map { g -> g to (g.tokens - commonGroupTokens).count { it in specific } }
                        .filter { it.second > 0 }
                        .maxByOrNull { it.second }
                        ?.first
                    if (best != null) {
                        result[idx] = best
                        claimed += best.key
                    }
                }
            }

            // Pass 2: assign primary/base slots (e.g. MI_bumblebear -> bumlebear_main) to primary or unclaimed groups.
            materialNames.forEachIndexed { idx, _ ->
                if (result[idx] == null) {
                    val chosen = pickPrimaryGroup(groups, claimed) ?: groups.firstOrNull()
                    result[idx] = chosen
                    if (chosen != null) claimed += chosen.key
                }
            }
            return result.toList()
        }

        private fun pickPrimaryGroup(groups: List<TextureGroup>, claimed: Set<String>): TextureGroup? {
            val unclaimed = groups.filter { it.key !in claimed }
            return unclaimed.firstOrNull { g -> g.tokens.any { it in PRIMARY_HINTS } }
                ?: unclaimed.firstOrNull()
                ?: groups.firstOrNull { g -> g.tokens.any { it in PRIMARY_HINTS } }
                ?: groups.firstOrNull()
        }

        private fun groupCompanionPngs(pngs: List<Path>): List<TextureGroup> = pngs
            .groupBy { extractGroupKey(it.fileName.toString()) }
            .entries
            .sortedBy { it.key }
            .map { (key, files) -> TextureGroup(key = key, tokens = tokenizeStem(key), files = files) }

        private fun extractGroupKey(fileName: String): String {
            val stem = fileName.substringBeforeLast('.').lowercase()
            val parts = stem.split('_', '-', ' ', '.').filter { it.isNotEmpty() }
            val trimmed = parts.dropLastWhile { it in CHANNEL_TOKENS }
            return (if (trimmed.isNotEmpty()) trimmed else parts).joinToString("_")
        }

        private fun specificTokens(rawSlot: String, modelStemTokens: Set<String>, commonGroupTokens: Set<String>): Set<String> {
            var cleaned = rawSlot.lowercase().trim()
            for (prefix in ENGINE_PREFIXES) {
                if (cleaned.startsWith(prefix)) cleaned = cleaned.removePrefix(prefix)
            }
            for (suffix in ENGINE_SUFFIXES) {
                if (cleaned.endsWith(suffix)) cleaned = cleaned.removeSuffix(suffix)
            }
            val tokens = cleaned.split('_', '-', ' ', '.').filter { it.isNotEmpty() }
            return tokens.filterNot { token ->
                token in modelStemTokens ||
                    token in commonGroupTokens ||
                    modelStemTokens.any { fuzzySameWord(token, it) } ||
                    commonGroupTokens.any { fuzzySameWord(token, it) }
            }.toSet()
        }

        private fun tokenizeStem(stem: String): Set<String> = stem.lowercase().split('_', '-', ' ', '.').filter { it.isNotEmpty() }.toSet()

        private fun fuzzySameWord(a: String, b: String): Boolean {
            if (a == b) return true
            if (minOf(a.length, b.length) < FUZZY_MIN_LEN) return false
            if (kotlin.math.abs(a.length - b.length) > 2) return false
            var i = 0
            var j = 0
            var diffs = 0
            while (i < a.length && j < b.length) {
                if (a[i] == b[j]) {
                    i++
                    j++
                } else {
                    diffs++
                    if (diffs > 2) return false
                    if (a.length > b.length) {
                        i++
                    } else if (b.length > a.length) {
                        j++
                    } else {
                        i++
                        j++
                    }
                }
            }
            return diffs + (a.length - i) + (b.length - j) <= 2
        }

        private fun listCompanionPngs(modelPath: Path): List<Path> {
            val dir = modelPath.toAbsolutePath().parent ?: return emptyList()
            if (!Files.isDirectory(dir)) return emptyList()
            return Files.list(dir).use { stream ->
                stream.filter { Files.isRegularFile(it) && it.fileName.toString().endsWith(".png", ignoreCase = true) }
                    .sorted()
                    .toList()
            }
        }

        private fun buildTextureSet(candidates: List<Path>, cache: MutableMap<Path, Texture2D?>): PbrTextureSet {
            fun pick(vararg tokens: String): Texture2D? {
                val match = candidates.firstOrNull { file ->
                    val lower = file.fileName.toString().lowercase()
                    tokens.any { token -> token in lower }
                } ?: return null
                return cache.getOrPut(match) { Texture2D.loadPng(match) }
            }
            return PbrTextureSet(
                baseColor = pick("basecolor", "base_color", "albedo", "diffuse"),
                aorm = pick("aorm", "orm", "metallicroughness"),
                emissive = pick("emissive", "emission", "glow"),
                normal = pick("normal"),
            )
        }

        private const val FUZZY_MIN_LEN = 5
    }
}
