package com.isycat.ditto3d.viewport

import com.isycat.ditto3d.kernel.DittoNativeImages
import java.lang.foreign.MemorySegment
import java.lang.foreign.ValueLayout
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

class Texture2D(
    val width: Int,
    val height: Int,
    pixels: IntArray = IntArray(0),
    initialRevision: Long = 0L,
    val nativePixels: MemorySegment? = null,
) {
    private var cpuPixelsBacking: IntArray? = pixels.takeIf { it.isNotEmpty() || nativePixels == null }

    @Volatile
    private var cpuPixelsDirty: Boolean = nativePixels != null && pixels.isEmpty()

    /**
     * Lazily synchronized CPU ARGB pixel array: live GPU painting writes strictly into [nativePixels]
     * with zero JVM heap copies, while CPU fallbacks, 2D/UV previews, and tests automatically read
     * up-to-date pixels on demand.
     */
    val pixels: IntArray
        get() {
            syncCpuPixelsIfNeeded()
            return cpuPixelsBacking ?: IntArray(width * height).also { cpuPixelsBacking = it }
        }

    @Volatile
    var revision: Long = initialRevision
        private set

    private var needsFullUpload: Boolean = true
    private var dirtyX0: Int = 0
    private var dirtyY0: Int = 0
    private var dirtyX1: Int = width
    private var dirtyY1: Int = height
    private var hasPartialDirty: Boolean = false
    private val dirtyRectList = IntArray(MAX_DIRTY_RECTS * RECT_STRIDE)
    private var dirtyRectCount: Int = 0

    fun syncCpuPixelsIfNeeded() {
        val seg = nativePixels ?: return
        if (!cpuPixelsDirty) return
        synchronized(this) {
            if (!cpuPixelsDirty) return
            val count = width * height
            val dst = cpuPixelsBacking?.takeIf { it.size >= count } ?: IntArray(count).also { cpuPixelsBacking = it }
            MemorySegment.copy(seg, ValueLayout.JAVA_INT, 0L, dst, 0, count)
            cpuPixelsDirty = false
        }
    }

    /** Zero-copy dirty notification for off-heap [nativePixels] packed directly by `dittomesh`. */
    fun markDirtyRectsNative(rectsXywh: IntArray, count: Int, isFullRect: Boolean): Unit = synchronized(this) {
        cpuPixelsDirty = true
        if (isFullRect) {
            needsFullUpload = true
            hasPartialDirty = false
            dirtyRectCount = 0
            dirtyX0 = 0
            dirtyY0 = 0
            dirtyX1 = width
            dirtyY1 = height
            revision++
            return
        }
        if (count <= 0) return
        if (needsFullUpload) {
            // Preserve pending full-texture upload until GPU consumes it; never downgrade to a partial rect.
            revision++
            return
        }
        var any = false
        for (i in 0 until count) {
            val base = i * RECT_STRIDE
            val x0 = rectsXywh[base].coerceIn(0, width)
            val y0 = rectsXywh[base + 1].coerceIn(0, height)
            val x1 = (rectsXywh[base] + rectsXywh[base + 2]).coerceIn(x0, width)
            val y1 = (rectsXywh[base + 1] + rectsXywh[base + RECT_H_OFF]).coerceIn(y0, height)
            if (x1 > x0 && y1 > y0) {
                appendDirtyBoxLocked(x0, y0, x1, y1)
                any = true
            }
        }
        if (any) revision++
    }

    fun bumpRevision(): Unit = synchronized(this) {
        needsFullUpload = true
        hasPartialDirty = false
        dirtyRectCount = 0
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
        appendDirtyBoxLocked(x0, y0, x1, y1)
        revision++
    }

    fun markDirtyRects(rectsXywh: IntArray, count: Int): Unit = synchronized(this) {
        if (count <= 0) return
        var any = false
        for (i in 0 until count) {
            val base = i * RECT_STRIDE
            val x0 = rectsXywh[base].coerceIn(0, width)
            val y0 = rectsXywh[base + 1].coerceIn(0, height)
            val x1 = (rectsXywh[base] + rectsXywh[base + 2]).coerceIn(x0, width)
            val y1 = (rectsXywh[base + 1] + rectsXywh[base + 3]).coerceIn(y0, height)
            if (x1 > x0 && y1 > y0) {
                appendDirtyBoxLocked(x0, y0, x1, y1)
                any = true
            }
        }
        if (any) revision++
    }

    private fun appendDirtyBoxLocked(x0: Int, y0: Int, x1: Int, y1: Int) {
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
        if (dirtyRectCount in 0 until MAX_DIRTY_RECTS) {
            val dst = dirtyRectCount * RECT_STRIDE
            dirtyRectList[dst] = x0
            dirtyRectList[dst + 1] = y0
            dirtyRectList[dst + 2] = x1 - x0
            dirtyRectList[dst + RECT_H_OFF] = y1 - y0
            dirtyRectCount++
        } else {
            dirtyRectCount = -1
        }
    }

    fun consumeDirtyRect(): IntArray? = synchronized(this) {
        if (!hasPartialDirty) return null
        hasPartialDirty = false
        dirtyRectCount = 0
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
        if (needsFullUpload || !hasPartialDirty) {
            needsFullUpload = false
            hasPartialDirty = false
            dirtyRectCount = 0
            return rev to null
        }
        hasPartialDirty = false
        dirtyRectCount = 0
        val dw = dirtyX1 - dirtyX0
        val dh = dirtyY1 - dirtyY0
        val isSubRect = dw < width || dh < height
        val rect = if (dw > 0 && dh > 0 && isSubRect) intArrayOf(dirtyX0, dirtyY0, dw, dh) else null
        rev to rect
    }

    internal fun consumeRevisionAndDirtyRects(): Pair<Long, IntArray?> = synchronized(this) {
        val rev = revision
        if (needsFullUpload || !hasPartialDirty) {
            needsFullUpload = false
            hasPartialDirty = false
            dirtyRectCount = 0
            return rev to null
        }
        hasPartialDirty = false
        val cnt = dirtyRectCount
        dirtyRectCount = 0
        if (cnt > 0) {
            val copy = dirtyRectList.copyOf(cnt * RECT_STRIDE)
            return rev to copy
        }
        val dw = dirtyX1 - dirtyX0
        val dh = dirtyY1 - dirtyY0
        val isSubRect = dw < width || dh < height
        val rect = if (dw > 0 && dh > 0 && isSubRect) intArrayOf(dirtyX0, dirtyY0, dw, dh) else null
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
        private const val MAX_DIRTY_RECTS = 64
        private const val RECT_STRIDE = 4
        private const val RECT_H_OFF = 3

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
