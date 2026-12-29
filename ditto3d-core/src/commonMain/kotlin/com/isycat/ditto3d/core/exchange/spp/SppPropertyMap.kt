package com.isycat.ditto3d.core.exchange.spp

import com.isycat.ditto3d.core.exchange.binary.ByteReader
import com.isycat.ditto3d.core.exchange.binary.count
import com.isycat.ditto3d.core.exchange.binary.f64
import com.isycat.ditto3d.core.exchange.binary.text
import com.isycat.ditto3d.core.exchange.binary.unreadable

/** Named values, as several files inside a project begin with. The layout is that of a map in Qt's public data stream format. */
internal class SppPropertyMap private constructor(
    private val values: Map<String, Any?>,
    /** The first byte after the map. */
    val end: Int,
) {
    fun int(key: String): Int? = (values[key] as? Long)?.takeIf { it in Int.MIN_VALUE..Int.MAX_VALUE }?.toInt()

    fun long(key: String): Long? = values[key] as? Long

    fun text(key: String): String? = values[key] as? String

    fun double(key: String): Double? = values[key] as? Double

    fun vector(key: String): DoubleArray? = values[key] as? DoubleArray

    companion object {
        private const val FLAG = 1
        private const val INT = 2
        private const val UNSIGNED = 3
        private const val LONG = 4
        private const val UNSIGNED_LONG = 5
        private const val DOUBLE = 6
        private const val TEXT = 10
        private const val TEXTS = 11
        private const val BYTES = 12
        private const val ADDRESS = 17
        private const val FLOAT = 38
        private const val VECTOR = 83
        private const val VECTOR_SIZE = 3

        /** What stands in place of a length when there is no text or data at all. */
        private const val ABSENT = 0xFFFFFFFFL

        fun read(bytes: ByteArray): SppPropertyMap {
            val input = ByteReader(bytes, bigEndian = true)
            val keyTypeAndNull = 9
            val count = input.count(keyTypeAndNull)
            val values = HashMap<String, Any?>()
            repeat(count) {
                val key = readText(input).orEmpty()
                val type = input.i32()
                input.skip(1)
                values[key] = readValue(input, type)
            }
            return SppPropertyMap(values, input.position)
        }

        private fun readValue(input: ByteReader, type: Int): Any? = when (type) {
            FLAG -> input.u8() != 0
            INT -> input.i32().toLong()
            UNSIGNED -> input.u32()
            LONG, UNSIGNED_LONG -> input.i64()
            // A single float is written as a double too.
            DOUBLE, FLOAT -> input.f64()
            TEXT -> readText(input)
            TEXTS -> repeat(input.count(Int.SIZE_BYTES)) { readText(input) }
            BYTES, ADDRESS -> readLength(input)?.let { input.skip(it) }
            VECTOR -> DoubleArray(VECTOR_SIZE) { input.f64() }
            else -> unreadable("The project has a setting of the unknown type $type")
        }

        private fun readLength(input: ByteReader): Int? {
            val length = input.u32()
            if (length == ABSENT) return null
            input.requireRoom(length, 1)
            return length.toInt()
        }

        private fun readText(input: ByteReader): String? {
            val length = readLength(input) ?: return null
            if (length % Char.SIZE_BYTES != 0) unreadable("The project has a damaged text")
            return CharArray(length / Char.SIZE_BYTES) { input.u16().toChar() }.concatToString()
        }
    }
}
