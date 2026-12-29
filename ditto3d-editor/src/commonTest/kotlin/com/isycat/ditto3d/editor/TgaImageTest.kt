package com.isycat.ditto3d.editor

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class TgaImageTest {
    @Test
    fun decodesUncompressedChannelsAndOrigins() {
        // 3x2 BGRA, bottom-left origin -> row 0 in file is bottom row (y=1).
        val bgraBottom = tgaHeader(3, 2, type = 2, bpp = 32, desc = 0) + byteArrayOf(
            // bottom row: (b, g, r, a)
            10, 20, 30, 40,
            50, 60, 70, 80,
            90, 100, 110, 120,
            // top row:
            1, 2, 3, -1,
            4, 5, 6, -1,
            7, 8, 9, -1,
        )
        val img4 = assertNotNull(TgaImage.decode(bgraBottom))
        assertEquals(3, img4.width)
        assertEquals(2, img4.height)
        assertContentEquals(
            intArrayOf(
                argb(255, 3, 2, 1),
                argb(255, 6, 5, 4),
                argb(255, 9, 8, 7),
                argb(40, 30, 20, 10),
                argb(80, 70, 60, 50),
                argb(120, 110, 100, 90),
            ),
            img4.argb,
        )

        // 2x2 BGR, top-right origin (desc = 0x30): flips horizontally, keeps top-down vertically.
        val bgrTopRight = tgaHeader(2, 2, type = 2, bpp = 24, desc = 0x30) + byteArrayOf(
            1, 2, 3, 4, 5, 6,
            7, 8, 9, 10, 11, 12,
        )
        val img3 = assertNotNull(TgaImage.decode(bgrTopRight))
        assertContentEquals(
            intArrayOf(
                argb(255, 6, 5, 4),
                argb(255, 3, 2, 1),
                argb(255, 12, 11, 10),
                argb(255, 9, 8, 7),
            ),
            img3.argb,
        )

        // 3x1 grayscale, top-left origin.
        val gray = tgaHeader(3, 1, type = 3, bpp = 8, desc = 0x20) + byteArrayOf(0, 127, -1)
        val img1 = assertNotNull(TgaImage.decode(gray))
        assertContentEquals(
            intArrayOf(argb(255, 0, 0, 0), argb(255, 127, 127, 127), argb(255, 255, 255, 255)),
            img1.argb,
        )
    }

    @Test
    fun decodesRleSpanningRowsAndLiteralPackets() {
        // 3x2 BGR RLE, top-left origin:
        // Packet 1: repeat 4x (b=10, g=20, r=30) -> covers row 0 (3 px) + row 1 col 0 (1 px).
        // Packet 2: literal 2x -> (1, 2, 3), (4, 5, 6).
        val rleBgr = tgaHeader(3, 2, type = 10, bpp = 24, desc = 0x20) + byteArrayOf(
            (0x80 or 3).toByte(),
            10,
            20,
            30,
            1.toByte(),
            1,
            2,
            3,
            4,
            5,
            6,
        )
        val img = assertNotNull(TgaImage.decode(rleBgr))
        val fill = argb(255, 30, 20, 10)
        assertContentEquals(
            intArrayOf(fill, fill, fill, fill, argb(255, 3, 2, 1), argb(255, 6, 5, 4)),
            img.argb,
        )

        // 2x2 Grayscale RLE, bottom-right origin (desc = 0x10):
        val rleGray = tgaHeader(2, 2, type = 11, bpp = 8, desc = 0x10) + byteArrayOf(
            (0x80 or 1).toByte(),
            42,
            1.toByte(),
            10,
            20,
        )
        val imgGray = assertNotNull(TgaImage.decode(rleGray))
        assertContentEquals(
            intArrayOf(
                argb(255, 20, 20, 20),
                argb(255, 10, 10, 10),
                argb(255, 42, 42, 42),
                argb(255, 42, 42, 42),
            ),
            imgGray.argb,
        )
    }

    private fun tgaHeader(w: Int, h: Int, type: Int, bpp: Int, desc: Int): ByteArray = ByteArray(18).apply {
        this[2] = type.toByte()
        this[12] = (w and 0xFF).toByte()
        this[13] = (w ushr 8).toByte()
        this[14] = (h and 0xFF).toByte()
        this[15] = (h ushr 8).toByte()
        this[16] = bpp.toByte()
        this[17] = desc.toByte()
    }

    private fun argb(a: Int, r: Int, g: Int, b: Int): Int =
        ((a and 0xFF) shl 24) or ((r and 0xFF) shl 16) or ((g and 0xFF) shl 8) or (b and 0xFF)
}
