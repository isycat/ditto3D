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
    private const val ALPHA_CHANNEL_OFFSET = 3
    private const val SHIFT_R = 16
    private const val SHIFT_G = 8
    private const val SHIFT_A = 24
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
        val w = header.w
        val h = header.h
        val ch = header.channels
        val count = pixels.size
        var at = header.dataOffset
        var written = 0
        var x = 0
        var y = 0
        while (written < count && at < bytes.size) {
            val packet = bytes[at++].toInt() and BYTE_MASK
            val length = (packet and RLE_COUNT_MASK) + 1
            val repeated = packet and RLE_FLAG != 0
            val size = ch * (if (repeated) 1 else length)
            if (length > count - written || size > bytes.size - at) return false
            val solid = if (repeated) pixel(bytes, at, ch) else 0
            for (i in 0 until length) {
                val row = if (header.topOrigin) y else h - 1 - y
                val column = if (header.rightOrigin) w - 1 - x else x
                pixels[row * w + column] = if (repeated) solid else pixel(bytes, at + i * ch, ch)
                if (++x == w) {
                    x = 0
                    y++
                }
            }
            written += length
            at += size
        }
        return written == count
    }

    private fun readUncompressed(bytes: ByteArray, header: TgaHeader, pixels: IntArray): Boolean {
        val w = header.w
        val h = header.h
        val ch = header.channels
        var at = header.dataOffset
        if (bytes.size - at < pixels.size * ch) return false
        for (y in 0 until h) {
            val rowOff = (if (header.topOrigin) y else h - 1 - y) * w
            if (header.rightOrigin) {
                for (x in w - 1 downTo 0) {
                    pixels[rowOff + x] = pixel(bytes, at, ch)
                    at += ch
                }
            } else {
                for (x in 0 until w) {
                    pixels[rowOff + x] = pixel(bytes, at, ch)
                    at += ch
                }
            }
        }
        return true
    }

    private fun pixel(bytes: ByteArray, offset: Int, channels: Int): Int {
        val blue = bytes[offset].toInt() and BYTE_MASK
        val green = if (channels == 1) blue else bytes[offset + 1].toInt() and BYTE_MASK
        val red = if (channels == 1) blue else bytes[offset + 2].toInt() and BYTE_MASK
        val alpha = if (channels == BYTES_PER_PIXEL) bytes[offset + ALPHA_CHANNEL_OFFSET].toInt() and BYTE_MASK else BYTE_MASK
        return (alpha shl SHIFT_A) or (red shl SHIFT_R) or (green shl SHIFT_G) or blue
    }
}
