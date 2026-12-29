package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.DecodedRgbaImage

internal object TgaImage {
    private const val BYTE_MASK = 0xFF
    private const val TGA_HEADER_LEN = 18
    private const val TGA_UNCOMP_RGB = 2
    private const val TGA_UNCOMP_GRAY = 3
    private const val TGA_RLE_RGB = 10
    private const val TGA_RLE_GRAY = 11
    private const val TGA_TOP_ORIGIN_BIT = 0x20
    private const val RLE_FLAG = 0x80
    private const val RLE_COUNT_MASK = 0x7F
    private const val BYTES_PER_PIXEL = 4
    private const val RGB_CHANNELS = 3
    private const val ALPHA_CHANNEL_OFFSET = 3
    private const val SHIFT_R = 16
    private const val SHIFT_G = 8
    private const val SHIFT_A = 24
    private const val OPAQUE_ALPHA = BYTE_MASK shl SHIFT_A
    private const val GRAY_EXPAND = 0x010101
    private const val MAX_TGA_DIM = 8192
    private const val TGA_W_LO = 12
    private const val TGA_W_HI = 13
    private const val TGA_H_LO = 14
    private const val TGA_H_HI = 15
    private const val TGA_BPP_IDX = 16
    private const val TGA_DESC_IDX = 17
    private const val BITS_PER_BYTE = 8
    private val VALID_TGA_TYPES = setOf(TGA_UNCOMP_RGB, TGA_UNCOMP_GRAY, TGA_RLE_RGB, TGA_RLE_GRAY)
    private val VALID_TGA_CHANNELS = setOf(1, 3, 4)
    private const val RIGHT_ORIGIN_BIT = 0x10
    private const val INTERLEAVE_MASK = 0xc0

    private data class TgaHeader(
        val w: Int,
        val h: Int,
        val channels: Int,
        val rle: Boolean,
        val topOrigin: Boolean,
        val dataOffset: Int,
        val rightOrigin: Boolean,
    )

    private fun parseTgaHeader(bytes: ByteArray): TgaHeader? {
        if (bytes.size < TGA_HEADER_LEN) return null
        if (bytes[1] != 0.toByte() || bytes[TGA_DESC_IDX].toInt() and INTERLEAVE_MASK != 0) return null
        val idLen = bytes[0].toInt() and BYTE_MASK
        val imgType = bytes[2].toInt() and BYTE_MASK
        val w = (bytes[TGA_W_LO].toInt() and BYTE_MASK) or ((bytes[TGA_W_HI].toInt() and BYTE_MASK) shl SHIFT_G)
        val h = (bytes[TGA_H_LO].toInt() and BYTE_MASK) or ((bytes[TGA_H_HI].toInt() and BYTE_MASK) shl SHIFT_G)
        val bits = bytes[TGA_BPP_IDX].toInt() and BYTE_MASK
        val channels = bits / BITS_PER_BYTE
        val gray = imgType == TGA_UNCOMP_GRAY || imgType == TGA_RLE_GRAY
        if (bits % BITS_PER_BYTE != 0 || gray != (channels == 1)) return null
        val topOrigin = (bytes[TGA_DESC_IDX].toInt() and TGA_TOP_ORIGIN_BIT) != 0
        val dimsOk = w in 1..MAX_TGA_DIM && h in 1..MAX_TGA_DIM
        if (imgType !in VALID_TGA_TYPES || !dimsOk || channels !in VALID_TGA_CHANNELS) return null
        val rle = imgType == TGA_RLE_RGB || imgType == TGA_RLE_GRAY
        return TgaHeader(w, h, channels, rle, topOrigin, TGA_HEADER_LEN + idLen, bytes[TGA_DESC_IDX].toInt() and RIGHT_ORIGIN_BIT != 0)
    }

    fun decode(bytes: ByteArray): DecodedRgbaImage? {
        val header = parseTgaHeader(bytes) ?: return null
        val count = header.w * header.h
        val available = (bytes.size - header.dataOffset).toLong()
        val capacity = if (header.rle) available * (RLE_COUNT_MASK + 1) else available / header.channels
        if (capacity < count) return null
        val pixels = IntArray(count)
        return if (readPackets(bytes, header, pixels)) DecodedRgbaImage(header.w, header.h, pixels) else null
    }

    private fun readPackets(bytes: ByteArray, header: TgaHeader, pixels: IntArray): Boolean {
        if (!header.rle) return readUncompressed(bytes, header, pixels)
        val writer = PixelWriter(bytes, pixels, header)
        val count = pixels.size
        var at = header.dataOffset
        var written = 0
        while (written < count && at < bytes.size) {
            val packet = bytes[at++].toInt() and BYTE_MASK
            val length = (packet and RLE_COUNT_MASK) + 1
            val repeated = packet and RLE_FLAG != 0
            val size = header.channels * (if (repeated) 1 else length)
            if (length > count - written || size > bytes.size - at) return false
            writePacket(writer, at, written, length, repeated)
            written += length
            at += size
        }
        return written == count
    }

    private fun writePacket(writer: PixelWriter, at: Int, written: Int, length: Int, repeated: Boolean) {
        val header = writer.header
        val w = header.w
        val h = header.h
        var x = written % w
        var y = written / w
        val solid = if (repeated) writer.pixelAt(at) else 0
        if (header.rightOrigin) {
            for (i in 0 until length) {
                val row = if (header.topOrigin) y else h - 1 - y
                writer.writePixel(row * w + (w - 1 - x), if (repeated) solid else writer.pixelAt(at + i * header.channels))
                if (++x == w) {
                    x = 0
                    y++
                }
            }
            return
        }
        var rem = length
        var src = at
        while (rem > 0) {
            val span = rem.coerceAtMost(w - x)
            val dst = (if (header.topOrigin) y else h - 1 - y) * w + x
            if (repeated) {
                writer.fill(solid, dst, span)
            } else {
                writer.forward(src, dst, span)
                src += span * header.channels
            }
            x += span
            if (x == w) {
                x = 0
                y++
            }
            rem -= span
        }
    }

    private fun readUncompressed(bytes: ByteArray, header: TgaHeader, pixels: IntArray): Boolean {
        val w = header.w
        val h = header.h
        val ch = header.channels
        var at = header.dataOffset
        if (bytes.size - at < pixels.size * ch) return false
        val writer = PixelWriter(bytes, pixels, header)
        val rowBytes = w * ch
        for (y in 0 until h) {
            val rowOff = (if (header.topOrigin) y else h - 1 - y) * w
            if (header.rightOrigin) writer.backward(at, rowOff, w) else writer.forward(at, rowOff, w)
            at += rowBytes
        }
        return true
    }

    private class PixelWriter(private val bytes: ByteArray, private val pixels: IntArray, val header: TgaHeader) {
        private val channels = header.channels
        fun fill(solid: Int, dst: Int, count: Int) = pixels.fill(solid, dst, dst + count)

        fun writePixel(dst: Int, value: Int) {
            pixels[dst] = value
        }

        fun pixelAt(offset: Int): Int = pixel(bytes, offset, channels)

        fun forward(start: Int, dst: Int, count: Int) {
            var at = start
            when (channels) {
                BYTES_PER_PIXEL -> for (i in 0 until count) {
                    val b = bytes[at].toInt() and BYTE_MASK
                    val g = bytes[at + 1].toInt() and BYTE_MASK
                    val r = bytes[at + 2].toInt() and BYTE_MASK
                    val a = bytes[at + ALPHA_CHANNEL_OFFSET].toInt() and BYTE_MASK
                    pixels[dst + i] = (a shl SHIFT_A) or (r shl SHIFT_R) or (g shl SHIFT_G) or b
                    at += BYTES_PER_PIXEL
                }
                RGB_CHANNELS -> for (i in 0 until count) {
                    val b = bytes[at].toInt() and BYTE_MASK
                    val g = bytes[at + 1].toInt() and BYTE_MASK
                    val r = bytes[at + 2].toInt() and BYTE_MASK
                    pixels[dst + i] = OPAQUE_ALPHA or (r shl SHIFT_R) or (g shl SHIFT_G) or b
                    at += RGB_CHANNELS
                }
                else -> for (i in 0 until count) {
                    val g = bytes[at++].toInt() and BYTE_MASK
                    pixels[dst + i] = OPAQUE_ALPHA or (g * GRAY_EXPAND)
                }
            }
        }

        fun backward(start: Int, dst: Int, count: Int) {
            var at = start
            when (channels) {
                BYTES_PER_PIXEL -> for (x in count - 1 downTo 0) {
                    val b = bytes[at].toInt() and BYTE_MASK
                    val g = bytes[at + 1].toInt() and BYTE_MASK
                    val r = bytes[at + 2].toInt() and BYTE_MASK
                    val a = bytes[at + ALPHA_CHANNEL_OFFSET].toInt() and BYTE_MASK
                    pixels[dst + x] = (a shl SHIFT_A) or (r shl SHIFT_R) or (g shl SHIFT_G) or b
                    at += BYTES_PER_PIXEL
                }
                RGB_CHANNELS -> for (x in count - 1 downTo 0) {
                    val b = bytes[at].toInt() and BYTE_MASK
                    val g = bytes[at + 1].toInt() and BYTE_MASK
                    val r = bytes[at + 2].toInt() and BYTE_MASK
                    pixels[dst + x] = OPAQUE_ALPHA or (r shl SHIFT_R) or (g shl SHIFT_G) or b
                    at += RGB_CHANNELS
                }
                else -> for (x in count - 1 downTo 0) {
                    val g = bytes[at++].toInt() and BYTE_MASK
                    pixels[dst + x] = OPAQUE_ALPHA or (g * GRAY_EXPAND)
                }
            }
        }
    }

    private fun pixel(bytes: ByteArray, offset: Int, channels: Int): Int {
        val blue = bytes[offset].toInt() and BYTE_MASK
        val green = if (channels == 1) blue else bytes[offset + 1].toInt() and BYTE_MASK
        val red = if (channels == 1) blue else bytes[offset + 2].toInt() and BYTE_MASK
        val alpha = if (channels == BYTES_PER_PIXEL) bytes[offset + ALPHA_CHANNEL_OFFSET].toInt() and BYTE_MASK else BYTE_MASK
        return (alpha shl SHIFT_A) or (red shl SHIFT_R) or (green shl SHIFT_G) or blue
    }
}
