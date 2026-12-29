@file:OptIn(ExperimentalWasmJsInterop::class)

package com.isycat.ditto3d.core

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

class WasmBytesTest {
    @Test
    fun byteArraysRoundTripAcrossAlignedAndTailSizes() {
        val sizes = intArrayOf(0, 1, 2, 3, 4, 5, 7, 15, 16, 17, 31, 32, 33, 64, 65, 257)
        for (size in sizes) {
            val expected = ByteArray(size) { i -> ((i * 73 + 19) and 0xFF).toByte() }
            val jsBytes = expected.toJsBytes()
            assertContentEquals(expected, jsBytes.toBytes(), "Aligned round-trip failed for size=$size")
        }
    }

    @Test
    fun unalignedUint8SubarrayConvertsAccurately() {
        val backing = ByteArray(40) { i -> ((i * 31 + 7) and 0xFF).toByte() }
        val jsBacking = backing.toJsBytes()
        for (offset in 1..3) {
            val sub = subarray(jsBacking, offset, 29)
            val expected = backing.copyOfRange(offset, 29)
            assertContentEquals(expected, sub.toBytes(), "Unaligned subarray round-trip failed for offset=$offset")
        }
    }

    @Test
    fun floatAndIntArraysTransferAccurately() {
        val sizes = intArrayOf(0, 1, 3, 4, 5, 16, 19)
        for (size in sizes) {
            val ints = IntArray(size) { i -> i * 100_003 - 50_000 }
            assertContentEquals(ints, ints.toJsInts().toInts(), "IntArray transfer failed for size=$size")
            val floats = FloatArray(size) { i -> i * 0.25f - 3.5f }
            val jsFloats = floats.toJsFloats()
            assertContentEquals(floats, jsFloats.toFloats(), "FloatArray round-trip failed for size=$size")
            for (i in 0 until size) {
                assertEquals(floats[i], getFloatAt(jsFloats, i), "FloatArray transfer failed at $i for size=$size")
            }
        }
    }

    @Test
    fun multiChunkArraysRoundTripAccurately() {
        val bytes = ByteArray(150_003) { i -> ((i * 131 + 17) and 0xFF).toByte() }
        assertContentEquals(bytes, bytes.toJsBytes().toBytes(), "Multi-chunk ByteArray round-trip failed")

        val ints = IntArray(40_005) { i -> i * 7919 - 1_000_000 }
        assertContentEquals(ints, ints.toJsInts().toInts(ints.size), "Multi-chunk IntArray round-trip failed")

        val floats = FloatArray(40_005) { i -> (i - 20_000) * 0.125f }
        val jsFloats = floats.toJsFloats()
        assertContentEquals(floats, jsFloats.toFloats(), "Multi-chunk FloatArray round-trip failed")
        for (i in intArrayOf(0, 1, 16_383, 16_384, 32_767, 32_768, 40_004)) {
            assertEquals(floats[i], getFloatAt(jsFloats, i), "Multi-chunk FloatArray transfer failed at $i")
        }
    }
}

private fun subarray(array: JsAny, start: Int, end: Int): JsAny = js("array.subarray(start, end)")
private fun getFloatAt(array: JsAny, index: Int): Float = js("array[index]")
