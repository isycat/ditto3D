package com.isycat.ditto3d.core.exchange.jpeg2000

import com.isycat.ditto3d.core.exchange.binary.UnreadableFileException
import kotlinx.coroutines.runBlocking
import java.util.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull

/** Reads pictures that OpenJPEG wrote. `make.py` beside them makes them again. */
class Jpeg2000Test {
    private fun bytes(name: String): ByteArray =
        assertNotNull(javaClass.getResourceAsStream("/jpeg2000/$name.jp2"), "$name.jp2 is missing").use { it.readBytes() }

    /** The same formula as in `make.py`. */
    private fun expected(size: Pair<Int, Int>, bits: Int, x: Int, y: Int, c: Int): Int {
        val (width, height) = size
        val top = (1 shl bits) - 1
        val slope = (x * 37 * (c + 1) + y * 91) * (top / 255 + 1) / 8
        val noise = ((x * 7919L + y * 104729L + c * 31L) * 2654435761L) shr 7
        val value = when {
            x > width / 2 && y > height / 2 -> noise
            (x / 13 + y / 9) % 2 == c % 2 -> slope.toLong()
            else -> top - slope.toLong() % (top + 1)
        }
        return (value % (top + 1)).toInt()
    }

    private fun check(name: String, width: Int, height: Int, components: Int, bits: Int) {
        val picture = runBlocking { readJpeg2000(bytes(name)) }
        assertEquals(listOf(width, height, components, bits), listOf(picture.width, picture.height, picture.samples.size, picture.bits))
        for (c in 0 until components) {
            for (y in 0 until height) {
                for (x in 0 until width) {
                    val value = picture.samples[c][y * width + x].toInt() and 0xFFFF
                    assertEquals(expected(width to height, bits, x, y, c), value, "$name, component $c at $x, $y")
                }
            }
        }
    }

    @Test
    fun sixteenBitsWithAlpha() = check("rgba16", 150, 130, components = 4, bits = 16)

    @Test
    fun mixedColors() = check("rgb8", 97, 61, components = 3, bits = 8)

    @Test
    fun fewerResolutions() = check("gray8", 33, 200, components = 1, bits = 8)

    @Test
    fun severalTiles() = check("tiles", 130, 90, components = 4, bits = 8)

    @Test
    fun layersPrecinctsAndMarkers() = check("layers", 90, 90, components = 1, bits = 16)

    @Test
    fun picturesOffTheOrigin() = check("offset", 71, 45, components = 1, bits = 8)

    @Test
    fun aSinglePixel() = check("tiny", 1, 1, components = 1, bits = 8)

    @Test
    fun lossyPicturesAreRefused() {
        assertFailsWith<UnreadableFileException> { runBlocking { readJpeg2000(bytes("lossy")) } }
    }

    @Test
    fun damagedPicturesNeverFailInAnotherWay() {
        val random = Random(2)
        for (name in listOf("gray8", "tiles", "layers", "offset")) {
            val sound = bytes(name)
            repeat(150) { round ->
                val damaged = if (round % 5 == 0) sound.copyOf(random.nextInt(sound.size)) else sound.copyOf()
                // Most of the damage goes into the settings at the beginning.
                val reach = if (round % 2 == 0) minOf(200, damaged.size) else damaged.size
                repeat(1 + random.nextInt(3)) { if (reach > 0) damaged[random.nextInt(reach)] = random.nextInt().toByte() }
                try {
                    runBlocking { readJpeg2000(damaged) }
                } catch (_: UnreadableFileException) {
                    return@repeat
                }
            }
        }
    }
}
