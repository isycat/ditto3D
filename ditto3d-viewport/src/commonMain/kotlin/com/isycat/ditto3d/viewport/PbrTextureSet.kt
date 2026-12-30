package com.isycat.ditto3d.viewport

import kotlin.concurrent.Volatile
import kotlin.math.floor
import kotlin.math.roundToInt

/** Source and target dimensions for sampling a preview bitmap directly from a [TexturePixelSource]. */
class PreviewGrid(val srcWidth: Int, val srcHeight: Int, val dstWidth: Int, val dstHeight: Int) {
    private val hasPositiveTarget: Boolean get() = dstWidth > 0 && dstHeight > 0

    internal val hasExactStep: Boolean
        get() = hasPositiveTarget && srcWidth % dstWidth == 0 && srcHeight % dstHeight == 0
}

/** Extracts a single 0..255 channel byte from a packed ARGB pixel without boxing. */
fun interface ChannelByte {
    fun of(argb: Int): Int
}

fun interface TexturePixelSource {
    fun argbAt(index: Int): Int

    fun copyArgbTo(destination: IntArray, count: Int) {
        for (index in 0 until count) destination[index] = argbAt(index)
    }

    fun copySampledSquareTo(dst: IntArray, grid: PreviewGrid, srcX: IntArray, yScale: Float) {
        val size = grid.dstWidth
        val srcW = grid.srcWidth
        val srcH = grid.srcHeight
        for (y in 0 until size) {
            val row = y * size
            val py = (y * yScale).toInt().coerceIn(0, srcH - 1)
            val srcRow = py * srcW
            for (x in 0 until size) {
                dst[row + x] = argbAt(srcRow + srcX[x])
            }
        }
    }

    fun copyPreviewBgraTo(grid: PreviewGrid, opaqueAlpha: Int, dstBgra: ByteArray) {
        val w = grid.dstWidth
        val h = grid.dstHeight
        val srcW = grid.srcWidth
        val srcH = grid.srcHeight
        if (grid.hasExactStep) {
            val stepX = srcW / w
            val stepY = srcH / h
            val halfX = stepX ushr 1
            val halfY = stepY ushr 1
            var dst = 0
            for (y in 0 until h) {
                var sx = (y * stepY + halfY) * srcW + halfX
                for (x in 0 until w) {
                    writeBgraPixel(dstBgra, dst, argbAt(sx) or opaqueAlpha)
                    sx += stepX
                    dst += BGRA_PIXEL_BYTES
                }
            }
            return
        }
        val srcX = IntArray(w) { ((it * 2 + 1) * srcW) / (2 * w) }
        var dst = 0
        for (y in 0 until h) {
            val rowOff = (((y * 2 + 1) * srcH) / (2 * h)) * srcW
            for (x in 0 until w) {
                writeBgraPixel(dstBgra, dst, argbAt(rowOff + srcX[x]) or opaqueAlpha)
                dst += BGRA_PIXEL_BYTES
            }
        }
    }

    fun copyChannelBytePreviewBgraTo(grid: PreviewGrid, bitShift: Int, dstBgra: ByteArray) {
        val w = grid.dstWidth
        val h = grid.dstHeight
        val srcW = grid.srcWidth
        val srcH = grid.srcHeight
        if (grid.hasExactStep) {
            val stepX = srcW / w
            val stepY = srcH / h
            val halfX = stepX ushr 1
            val halfY = stepY ushr 1
            var dst = 0
            for (y in 0 until h) {
                var sx = (y * stepY + halfY) * srcW + halfX
                for (x in 0 until w) {
                    writeBgraGray(dstBgra, dst, argbAt(sx) ushr bitShift)
                    sx += stepX
                    dst += BGRA_PIXEL_BYTES
                }
            }
            return
        }
        val srcX = IntArray(w) { ((it * 2 + 1) * srcW) / (2 * w) }
        var dst = 0
        for (y in 0 until h) {
            val rowOff = (((y * 2 + 1) * srcH) / (2 * h)) * srcW
            for (x in 0 until w) {
                writeBgraGray(dstBgra, dst, argbAt(rowOff + srcX[x]) ushr bitShift)
                dst += BGRA_PIXEL_BYTES
            }
        }
    }

    fun copyChannelPreviewBgraTo(grid: PreviewGrid, extractByte: ChannelByte, dstBgra: ByteArray) {
        val w = grid.dstWidth
        val h = grid.dstHeight
        val srcW = grid.srcWidth
        val srcH = grid.srcHeight
        if (grid.hasExactStep) {
            val stepX = srcW / w
            val stepY = srcH / h
            val halfX = stepX ushr 1
            val halfY = stepY ushr 1
            var dst = 0
            for (y in 0 until h) {
                var sx = (y * stepY + halfY) * srcW + halfX
                for (x in 0 until w) {
                    writeBgraGray(dstBgra, dst, extractByte.of(argbAt(sx)))
                    sx += stepX
                    dst += BGRA_PIXEL_BYTES
                }
            }
            return
        }
        val srcX = IntArray(w) { ((it * 2 + 1) * srcW) / (2 * w) }
        var dst = 0
        for (y in 0 until h) {
            val rowOff = (((y * 2 + 1) * srcH) / (2 * h)) * srcW
            for (x in 0 until w) {
                writeBgraGray(dstBgra, dst, extractByte.of(argbAt(rowOff + srcX[x])))
                dst += BGRA_PIXEL_BYTES
            }
        }
    }
}

/** Direct [IntArray] pixel source avoiding per-pixel SAM dispatch and index scaling on 1:1 previews. */
private class IntArrayPixelSource(private val data: IntArray) : TexturePixelSource {
    override fun argbAt(index: Int): Int = data[index]

    override fun copyArgbTo(destination: IntArray, count: Int) {
        data.copyInto(destination, endIndex = count)
    }

    override fun copySampledSquareTo(dst: IntArray, grid: PreviewGrid, srcX: IntArray, yScale: Float) {
        val size = grid.dstWidth
        val srcW = grid.srcWidth
        val srcH = grid.srcHeight
        if (size == srcW && size == srcH) {
            data.copyInto(dst, endIndex = size * size)
            return
        }
        for (y in 0 until size) {
            val row = y * size
            val py = (y * yScale).toInt().coerceIn(0, srcH - 1)
            val srcRow = py * srcW
            for (x in 0 until size) {
                dst[row + x] = data[srcRow + srcX[x]]
            }
        }
    }

    override fun copyPreviewBgraTo(grid: PreviewGrid, opaqueAlpha: Int, dstBgra: ByteArray) {
        val w = grid.dstWidth
        val h = grid.dstHeight
        val srcW = grid.srcWidth
        val srcH = grid.srcHeight
        if (w == srcW && h == srcH) {
            val count = w * h
            var dst = 0
            for (i in 0 until count) {
                writeBgraPixel(dstBgra, dst, data[i] or opaqueAlpha)
                dst += BGRA_PIXEL_BYTES
            }
            return
        }
        if (grid.hasExactStep) {
            val stepX = srcW / w
            val stepY = srcH / h
            val halfX = stepX ushr 1
            val halfY = stepY ushr 1
            var dst = 0
            for (y in 0 until h) {
                var sx = (y * stepY + halfY) * srcW + halfX
                for (x in 0 until w) {
                    writeBgraPixel(dstBgra, dst, data[sx] or opaqueAlpha)
                    sx += stepX
                    dst += BGRA_PIXEL_BYTES
                }
            }
            return
        }
        val srcX = IntArray(w) { ((it * 2 + 1) * srcW) / (2 * w) }
        var dst = 0
        for (y in 0 until h) {
            val rowOff = (((y * 2 + 1) * srcH) / (2 * h)) * srcW
            for (x in 0 until w) {
                writeBgraPixel(dstBgra, dst, data[rowOff + srcX[x]] or opaqueAlpha)
                dst += BGRA_PIXEL_BYTES
            }
        }
    }

    override fun copyChannelBytePreviewBgraTo(grid: PreviewGrid, bitShift: Int, dstBgra: ByteArray) {
        val w = grid.dstWidth
        val h = grid.dstHeight
        val srcW = grid.srcWidth
        val srcH = grid.srcHeight
        if (w == srcW && h == srcH) {
            val count = w * h
            var dst = 0
            for (i in 0 until count) {
                writeBgraGray(dstBgra, dst, data[i] ushr bitShift)
                dst += BGRA_PIXEL_BYTES
            }
            return
        }
        if (grid.hasExactStep) {
            val stepX = srcW / w
            val stepY = srcH / h
            val halfX = stepX ushr 1
            val halfY = stepY ushr 1
            var dst = 0
            for (y in 0 until h) {
                var sx = (y * stepY + halfY) * srcW + halfX
                for (x in 0 until w) {
                    writeBgraGray(dstBgra, dst, data[sx] ushr bitShift)
                    sx += stepX
                    dst += BGRA_PIXEL_BYTES
                }
            }
            return
        }
        val srcX = IntArray(w) { ((it * 2 + 1) * srcW) / (2 * w) }
        var dst = 0
        for (y in 0 until h) {
            val rowOff = (((y * 2 + 1) * srcH) / (2 * h)) * srcW
            for (x in 0 until w) {
                writeBgraGray(dstBgra, dst, data[rowOff + srcX[x]] ushr bitShift)
                dst += BGRA_PIXEL_BYTES
            }
        }
    }

    override fun copyChannelPreviewBgraTo(grid: PreviewGrid, extractByte: ChannelByte, dstBgra: ByteArray) {
        val w = grid.dstWidth
        val h = grid.dstHeight
        val srcW = grid.srcWidth
        val srcH = grid.srcHeight
        if (w == srcW && h == srcH) {
            val count = w * h
            var dst = 0
            for (i in 0 until count) {
                writeBgraGray(dstBgra, dst, extractByte.of(data[i]))
                dst += BGRA_PIXEL_BYTES
            }
            return
        }
        if (grid.hasExactStep) {
            val stepX = srcW / w
            val stepY = srcH / h
            val halfX = stepX ushr 1
            val halfY = stepY ushr 1
            var dst = 0
            for (y in 0 until h) {
                var sx = (y * stepY + halfY) * srcW + halfX
                for (x in 0 until w) {
                    writeBgraGray(dstBgra, dst, extractByte.of(data[sx]))
                    sx += stepX
                    dst += BGRA_PIXEL_BYTES
                }
            }
            return
        }
        val srcX = IntArray(w) { ((it * 2 + 1) * srcW) / (2 * w) }
        var dst = 0
        for (y in 0 until h) {
            val rowOff = (((y * 2 + 1) * srcH) / (2 * h)) * srcW
            for (x in 0 until w) {
                writeBgraGray(dstBgra, dst, extractByte.of(data[rowOff + srcX[x]]))
                dst += BGRA_PIXEL_BYTES
            }
        }
    }
}

private const val BGRA_PIXEL_BYTES = 4
private const val BGRA_ALPHA_OFF = 3
private const val BGRA_ALPHA_SHIFT = 24
private const val OPAQUE_ALPHA_BYTE: Byte = -1

internal fun writeBgraPixel(bytes: ByteArray, offset: Int, argb: Int) {
    bytes[offset] = argb.toByte()
    bytes[offset + 1] = (argb ushr Byte.SIZE_BITS).toByte()
    bytes[offset + 2] = (argb ushr Short.SIZE_BITS).toByte()
    bytes[offset + BGRA_ALPHA_OFF] = (argb ushr BGRA_ALPHA_SHIFT).toByte()
}

internal fun writeBgraGray(bytes: ByteArray, offset: Int, grayByte: Int) {
    val v = grayByte.toByte()
    bytes[offset] = v
    bytes[offset + 1] = v
    bytes[offset + 2] = v
    bytes[offset + BGRA_ALPHA_OFF] = OPAQUE_ALPHA_BYTE
}

internal expect inline fun <T> withTextureLock(texture: Texture2D, block: () -> T): T

/** A picture as it was read from disk, so that a project can keep it unchanged. */
class PictureFile(val name: String, val bytes: ByteArray)

class Texture2D(
    val width: Int,
    val height: Int,
    pixels: IntArray = IntArray(0),
    initialRevision: Long = 0L,
    internal val pixelSource: TexturePixelSource? = null,
    /** What this was decoded from, for a texture that came with a model. */
    val file: PictureFile? = null,
) {
    private var cpuPixelsBacking: IntArray? = pixels.takeIf { it.isNotEmpty() || pixelSource == null }

    @Volatile
    private var cpuPixelsDirty: Boolean = pixelSource != null && pixels.isEmpty()

    /**
     * Lazily synchronized CPU ARGB pixel array: live GPU painting writes strictly into [pixelSource]
     * with zero JVM heap copies, while CPU fallbacks and tests automatically read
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
    internal var previewScratch: ByteArray? = null

    internal fun previewSource(): TexturePixelSource {
        if (cpuPixelsDirty && pixelSource != null) return pixelSource
        return IntArrayPixelSource(pixels)
    }

    fun syncCpuPixelsIfNeeded() {
        val seg = pixelSource ?: return
        if (!cpuPixelsDirty) return
        withTextureLock(this) {
            if (!cpuPixelsDirty) return
            val count = width * height
            val dst = cpuPixelsBacking?.takeIf { it.size >= count } ?: IntArray(count).also { cpuPixelsBacking = it }
            seg.copyArgbTo(dst, count)
            cpuPixelsDirty = false
        }
    }

    /** Zero-copy dirty notification for off-heap [pixelSource] packed directly by `dittomesh`. */
    fun markDirtyRectsNative(rectsXywh: IntArray, count: Int, isFullRect: Boolean): Unit = withTextureLock(this) {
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

    fun bumpRevision(): Unit = withTextureLock(this) {
        needsFullUpload = true
        hasPartialDirty = false
        dirtyRectCount = 0
        dirtyX0 = 0
        dirtyY0 = 0
        dirtyX1 = width
        dirtyY1 = height
        revision++
    }

    fun markDirtyRect(x: Int, y: Int, w: Int, h: Int): Unit = withTextureLock(this) {
        val x0 = x.coerceIn(0, width)
        val y0 = y.coerceIn(0, height)
        val x1 = (x + w).coerceIn(x0, width)
        val y1 = (y + h).coerceIn(y0, height)
        if (x1 <= x0 || y1 <= y0) return
        appendDirtyBoxLocked(x0, y0, x1, y1)
        revision++
    }

    fun markDirtyRects(rectsXywh: IntArray, count: Int): Unit = withTextureLock(this) {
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

    fun consumeDirtyRect(): IntArray? = withTextureLock(this) {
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

    internal fun consumeRevisionAndDirty(): Pair<Long, IntArray?> = withTextureLock(this) {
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

    internal fun consumeRevisionAndDirtyRects(): Pair<Long, IntArray?> = withTextureLock(this) {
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
    }
}

/** The textures of a material that were found beside its model. Those of its surface may be a picture for each channel, in gray. */
data class PicturesBeside(
    val textures: PbrTextureSet = PbrTextureSet(),
    val occlusion: Texture2D? = null,
    val roughness: Texture2D? = null,
    val metal: Texture2D? = null,
) {
    val hasAny: Boolean get() = textures.hasAny || occlusion != null || roughness != null || metal != null
}

data class PbrTextureSet(
    val baseColor: Texture2D? = null,
    val aorm: Texture2D? = null,
    val emissive: Texture2D? = null,
    val normal: Texture2D? = null,
    val openPbr: Texture2D? = null,
    val udimCols: Int = 1,
    val udimRows: Int = 1,
    /** Whether the alpha of [emissive] tells how bright it is: its colour as it is at 255, up to [STRONGEST_GLOW] times that at 0. */
    val hasGlowStrength: Boolean = false,
) {
    val hasAny: Boolean get() = baseColor != null || aorm != null || emissive != null || normal != null || openPbr != null

    /** With the strength that the name of the emissive picture tells, if it does. */
    fun withNamedGlow(): PbrTextureSet {
        val glow = emissive ?: return this
        val strength = glow.file?.name?.let(::glowStrengthOf) ?: return this
        val alpha = ((STRONGEST_GLOW - strength) / (STRONGEST_GLOW - 1f) * BYTE_MAX).roundToInt() shl ALPHA_SHIFT
        val from = glow.pixels
        val strong = IntArray(from.size) { (from[it] and COLOUR_MASK) or alpha }
        return copy(emissive = Texture2D(glow.width, glow.height, strong, file = glow.file), hasGlowStrength = true)
    }

    private data class TextureGroup(val key: String, val tokens: Set<String>, val files: List<String>)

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
            "metalness",
            "ao",
            "occlusion",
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

        internal fun discoverBeside(pngs: List<String>, load: (String) -> Texture2D?): PbrTextureSet {
            if (pngs.isEmpty()) return PbrTextureSet()
            val primary = pickPrimaryGroup(groupCompanionPngs(pngs), modelStemTokens = emptySet())
            return picturesOf(primary?.files.orEmpty(), mutableMapOf(), load).textures
        }

        /**
         * Resolves companion PBR texture sets per FBX material slot name (for example mapping
         * `MI_bumblebear` -> `bumlebear_main_*` and `MI_bumblebear_accessories` -> `bumlebear_accessories_*`),
         * sharing decoded [Texture2D] instances across slots. A slot that no pictures belong to gets an empty set.
         */
        fun discoverMaterialSlots(
            modelFileName: String,
            pngs: List<String>,
            materialNames: List<String>,
            load: (String) -> Texture2D?,
        ): List<PicturesBeside> {
            if (pngs.isEmpty()) return emptyList()
            val cache = mutableMapOf<String, Texture2D?>()
            val groups = groupCompanionPngs(pngs)
            if (materialNames.isEmpty()) {
                val primary = pickPrimaryGroup(groups, tokenizeStem(modelFileName.substringBeforeLast('.')))
                val single = picturesOf(primary?.files.orEmpty(), cache, load)
                return if (single.hasAny) listOf(single) else emptyList()
            }
            val modelStemTokens = tokenizeStem(modelFileName.substringBeforeLast('.'))
            val matchedGroups = resolveGroupsForSlots(groups, materialNames, modelStemTokens)
            return matchedGroups.map { group ->
                picturesOf(group?.files.orEmpty(), cache, load)
            }
        }

        internal fun resolveSlotGroupKeys(modelFileName: String, pngFileNames: List<String>, materialNames: List<String>): List<String?> {
            val groups = groupCompanionPngs(pngFileNames)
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
            val specific = materialNames.map { specificTokens(it, modelStemTokens, commonGroupTokens) }

            // Slots with a word of their own (e.g. accessories, wings, eyes) take the pictures with the same word.
            val named = specific.map { words ->
                groups
                    .map { group -> group to (group.tokens - commonGroupTokens).count { it in words } }
                    .filter { it.second > 0 }
                    .maxByOrNull { it.second }
                    ?.first
            }

            // The main pictures belong to the slots that are named most like the model itself (e.g. MI_bumblebear -> bumlebear_main).
            // Any other slot is without pictures.
            val primary = pickPrimaryGroup(groups, modelStemTokens)
            val isTaken = primary in named
            val spare = if (isTaken) pickPrimaryGroup(groups - named.filterNotNull().toSet(), modelStemTokens) ?: primary else primary
            val fewest = specific.filterIndexed { index, _ -> named[index] == null }.minOfOrNull { it.size }
            return named.mapIndexed { index, group ->
                val words = specific[index].size
                group ?: spare.takeIf { words == if (isTaken) 0 else fewest }
            }
        }

        private fun pickPrimaryGroup(groups: List<TextureGroup>, modelStemTokens: Set<String>): TextureGroup? =
            groups.firstOrNull { group -> group.tokens.any { it in PRIMARY_HINTS } }
                ?: groups.maxByOrNull { group -> group.tokens.count { it in modelStemTokens } }

        /** The pictures that show a channel of a material, by what else their names say. */
        private fun groupCompanionPngs(pngs: List<String>): List<TextureGroup> = pngs
            .filter { name -> MAP_NAMES.any { it in name } }
            .groupBy(::extractGroupKey)
            .entries
            .sortedBy { it.key }
            .map { (key, files) -> TextureGroup(key = key, tokens = tokenizeStem(key), files = files) }

        private fun extractGroupKey(fileName: String): String {
            val stem = fileName.substringBeforeLast('.').lowercase().replace(GLOW_STRENGTH, "").replace(OPEN_PBR_ENDING, "")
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

        private fun picturesOf(
            candidates: List<String>,
            cache: MutableMap<String, Texture2D?>,
            load: (String) -> Texture2D?,
        ): PicturesBeside {
            fun pick(names: Regex): Texture2D? {
                val match = candidates.firstOrNull { names in it } ?: return null
                return cache.getOrPut(match) { load(match) }
            }
            val textures = PbrTextureSet(
                baseColor = pick(BASE_NAMES),
                aorm = pick(AORM_NAMES),
                emissive = pick(EMISSIVE_NAMES),
                normal = pick(NORMAL_NAMES),
            ).withNamedGlow()
            if (textures.aorm != null) return PicturesBeside(textures)
            return PicturesBeside(textures, pick(OCCLUSION_NAMES), pick(ROUGHNESS_NAMES), pick(METAL_NAMES))
        }

        /** Null for a glow whose name tells no strength above 1. */
        private fun glowStrengthOf(name: String): Float? {
            val strength = GLOW_STRENGTH.find(name.substringBeforeLast('.'))?.groupValues?.get(1)?.toFloatOrNull() ?: return null
            return strength.coerceAtMost(STRONGEST_GLOW).takeIf { it > 1f }
        }

        /** The ending of the name of a glow that is [strength] times brighter than its picture. */
        fun glowEnding(strength: String): String = "_x$strength"

        const val STRONGEST_GLOW = 16f
        private const val BYTE_MAX = 0xFF
        private const val ALPHA_SHIFT = 24
        private const val COLOUR_MASK = 0xFFFFFF
        private const val FUZZY_MIN_LEN = 5
        private val BASE_NAMES = Regex("basecolor|base_color|albedo|diffuse", RegexOption.IGNORE_CASE)

        /** "orm" has to be a word of its own, because it also lies in "normal" and "platform". */
        private val AORM_NAMES = Regex("(?i:aorm|metallicroughness)|(?i:(?<![a-z])orm(?![a-z]))|(?<=[a-z])ORM(?![a-z])")
        private val EMISSIVE_NAMES = Regex("emissive|emission|glow", RegexOption.IGNORE_CASE)
        private val NORMAL_NAMES = Regex("(?<!coat)(?<!coat_)normal", RegexOption.IGNORE_CASE)

        private val OCCLUSION_NAMES = Regex("(?i:occlusion)|(?i:(?<![a-z])ao(?![a-z]))|(?<=[a-z])AO(?![a-z])")

        /** That of the surface itself, and not of a coat or fuzz on it. */
        private val ROUGHNESS_NAMES = Regex("(?<!coat)(?<!coat_)(?<!fuzz_)(?<!sheen_)roughness(?!_aniso)", RegexOption.IGNORE_CASE)
        private val METAL_NAMES = Regex("metalness|metallic", RegexOption.IGNORE_CASE)
        private val MAP_NAMES =
            listOf(BASE_NAMES, AORM_NAMES, EMISSIVE_NAMES, NORMAL_NAMES, OCCLUSION_NAMES, ROUGHNESS_NAMES, METAL_NAMES)

        private val OPEN_PBR_ENDING =
            Regex("[_. -](base_color|base_metalness|specular_roughness|geometry_normal|ambient_occlusion|emission_color)$")
        private val GLOW_STRENGTH = Regex("_x(\\d+\\.\\d+)$")
    }
}
