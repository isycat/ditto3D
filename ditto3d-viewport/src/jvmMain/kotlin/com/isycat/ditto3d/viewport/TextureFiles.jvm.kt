package com.isycat.ditto3d.viewport

import com.isycat.ditto3d.kernel.DittoNativeImages
import java.lang.foreign.MemorySegment
import java.lang.foreign.ValueLayout
import java.nio.ByteOrder
import java.nio.file.Files
import java.nio.file.Path

internal actual inline fun <T> withTextureLock(texture: Texture2D, block: () -> T): T = synchronized(texture, block)

private const val BGRA_PIXEL_BYTES = 4
private const val BGRA_ALPHA_OFF = 3
private const val WORD_SHIFT = 2
private const val BYTE_SHIFT_BITS = 3
private const val BYTE_ALIGN_MASK = 7
private const val MAX_BYTE_SHIFT = 24
private const val BYTE_MASK = 0xFF
private const val OPAQUE_ALPHA_MASK = 0xFF shl 24
private const val OPAQUE_ALPHA_BYTE: Byte = -1
private val IS_LITTLE_ENDIAN = ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN

private fun isByteAlignedShift(bitShift: Int): Boolean = (bitShift and BYTE_ALIGN_MASK) == 0 && bitShift in 0..MAX_BYTE_SHIFT

private class NativePixels(val segment: MemorySegment) : TexturePixelSource {
    override fun argbAt(index: Int): Int = segment.getAtIndex(ValueLayout.JAVA_INT, index.toLong())

    override fun copyArgbTo(destination: IntArray, count: Int) {
        MemorySegment.copy(segment, ValueLayout.JAVA_INT, 0L, destination, 0, count)
    }

    override fun copySampledSquareTo(dst: IntArray, grid: PreviewGrid, srcX: IntArray, yScale: Float) {
        val size = grid.dstWidth
        val srcW = grid.srcWidth
        val srcH = grid.srcHeight
        if (size == srcW && size == srcH) {
            MemorySegment.copy(segment, ValueLayout.JAVA_INT, 0L, dst, 0, size * size)
            return
        }
        for (y in 0 until size) {
            val row = y * size
            val py = (y * yScale).toInt().coerceIn(0, srcH - 1)
            val srcRow = py * srcW
            for (x in 0 until size) {
                dst[row + x] = segment.getAtIndex(ValueLayout.JAVA_INT, (srcRow + srcX[x]).toLong())
            }
        }
    }

    private fun copyExactPreviewBgraTo(count: Int, opaqueAlpha: Int, dstBgra: ByteArray) {
        val byteCount = count * BGRA_PIXEL_BYTES
        if (IS_LITTLE_ENDIAN && (opaqueAlpha == 0 || opaqueAlpha == OPAQUE_ALPHA_MASK)) {
            MemorySegment.copy(segment, ValueLayout.JAVA_BYTE, 0L, dstBgra, 0, byteCount)
            if (opaqueAlpha == OPAQUE_ALPHA_MASK) fillOpaqueAlpha(dstBgra, byteCount)
            return
        }
        var dst = 0
        for (i in 0 until count) {
            writeBgraPixel(dstBgra, dst, segment.getAtIndex(ValueLayout.JAVA_INT, i.toLong()) or opaqueAlpha)
            dst += BGRA_PIXEL_BYTES
        }
    }

    private fun fillOpaqueAlpha(dstBgra: ByteArray, byteCount: Int) {
        var alphaOff = BGRA_ALPHA_OFF
        while (alphaOff < byteCount) {
            dstBgra[alphaOff] = OPAQUE_ALPHA_BYTE
            alphaOff += BGRA_PIXEL_BYTES
        }
    }

    override fun copyPreviewBgraTo(grid: PreviewGrid, opaqueAlpha: Int, dstBgra: ByteArray) {
        val w = grid.dstWidth
        val h = grid.dstHeight
        val srcW = grid.srcWidth
        val srcH = grid.srcHeight
        if (w == srcW && h == srcH) {
            copyExactPreviewBgraTo(w * h, opaqueAlpha, dstBgra)
            return
        }
        if (grid.hasExactStep) {
            val stepX = (srcW / w).toLong()
            val stepY = srcH / h
            val halfX = stepX ushr 1
            val halfY = stepY ushr 1
            var dst = 0
            for (y in 0 until h) {
                var sx = (y * stepY + halfY).toLong() * srcW + halfX
                for (x in 0 until w) {
                    writeBgraPixel(dstBgra, dst, segment.getAtIndex(ValueLayout.JAVA_INT, sx) or opaqueAlpha)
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
                writeBgraPixel(dstBgra, dst, segment.getAtIndex(ValueLayout.JAVA_INT, (rowOff + srcX[x]).toLong()) or opaqueAlpha)
                dst += BGRA_PIXEL_BYTES
            }
        }
    }

    override fun copyChannelBytePreviewBgraTo(grid: PreviewGrid, bitShift: Int, dstBgra: ByteArray) {
        if (!IS_LITTLE_ENDIAN || !isByteAlignedShift(bitShift)) {
            copyChannelPreviewBgraTo(grid, { (it ushr bitShift) and BYTE_MASK }, dstBgra)
            return
        }
        val byteLane = (bitShift ushr BYTE_SHIFT_BITS).toLong()
        val w = grid.dstWidth
        val h = grid.dstHeight
        val srcW = grid.srcWidth
        val srcH = grid.srcHeight
        if (w == srcW && h == srcH) {
            val count = w * h
            var dst = 0
            for (i in 0 until count) {
                writeBgraGray(dstBgra, dst, segment.get(ValueLayout.JAVA_BYTE, (i.toLong() shl WORD_SHIFT) + byteLane).toInt())
                dst += BGRA_PIXEL_BYTES
            }
            return
        }
        if (grid.hasExactStep) {
            val stepX = (srcW / w).toLong()
            val stepY = srcH / h
            val halfX = stepX ushr 1
            val halfY = stepY ushr 1
            val stepXBytes = stepX shl WORD_SHIFT
            var dst = 0
            for (y in 0 until h) {
                var byteOff = (((y * stepY + halfY).toLong() * srcW + halfX) shl WORD_SHIFT) + byteLane
                for (x in 0 until w) {
                    writeBgraGray(dstBgra, dst, segment.get(ValueLayout.JAVA_BYTE, byteOff).toInt())
                    byteOff += stepXBytes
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
                val byteOff = ((rowOff + srcX[x]).toLong() shl WORD_SHIFT) + byteLane
                writeBgraGray(dstBgra, dst, segment.get(ValueLayout.JAVA_BYTE, byteOff).toInt())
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
                writeBgraGray(dstBgra, dst, extractByte.of(segment.getAtIndex(ValueLayout.JAVA_INT, i.toLong())))
                dst += BGRA_PIXEL_BYTES
            }
            return
        }
        if (grid.hasExactStep) {
            val stepX = (srcW / w).toLong()
            val stepY = srcH / h
            val halfX = stepX ushr 1
            val halfY = stepY ushr 1
            var dst = 0
            for (y in 0 until h) {
                var sx = (y * stepY + halfY).toLong() * srcW + halfX
                for (x in 0 until w) {
                    writeBgraGray(dstBgra, dst, extractByte.of(segment.getAtIndex(ValueLayout.JAVA_INT, sx)))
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
                writeBgraGray(dstBgra, dst, extractByte.of(segment.getAtIndex(ValueLayout.JAVA_INT, (rowOff + srcX[x]).toLong())))
                dst += BGRA_PIXEL_BYTES
            }
        }
    }
}

val Texture2D.nativePixels: MemorySegment? get() = (pixelSource as? NativePixels)?.segment

fun nativeTexture2D(width: Int, height: Int, segment: MemorySegment): Texture2D =
    Texture2D(width, height, pixelSource = NativePixels(segment))

fun Texture2D.Companion.loadPng(path: Path): Texture2D? {
    if (!Files.isRegularFile(path)) return null
    return Texture2D.decodePng(PictureFile(path.fileName.toString(), Files.readAllBytes(path)))
}

fun Texture2D.Companion.decodePng(file: PictureFile): Texture2D? {
    val decoded = DittoNativeImages.decodePngArgb(file.bytes) ?: return null
    return Texture2D(decoded.width, decoded.height, decoded.argbPixels, file = file)
}

fun PbrTextureSet.Companion.discoverBeside(modelPath: Path): PbrTextureSet =
    discoverBeside(listCompanionPngs(modelPath)) { Texture2D.loadPng(modelPath.resolveSibling(it)) }

fun PbrTextureSet.Companion.discoverMaterialSlots(modelPath: Path, materialNames: List<String>): List<PicturesBeside> =
    discoverMaterialSlots(modelPath.fileName.toString(), listCompanionPngs(modelPath), materialNames) {
        Texture2D.loadPng(modelPath.resolveSibling(it))
    }

private fun listCompanionPngs(modelPath: Path): List<String> {
    val dir = modelPath.toAbsolutePath().parent ?: return emptyList()
    if (!Files.isDirectory(dir)) return emptyList()
    return Files.list(dir).use { stream ->
        stream.filter { Files.isRegularFile(it) && it.fileName.toString().endsWith(".png", ignoreCase = true) }
            .map { it.fileName.toString() }
            .sorted()
            .toList()
    }
}
