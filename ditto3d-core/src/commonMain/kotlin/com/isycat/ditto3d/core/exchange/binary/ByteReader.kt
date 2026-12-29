package com.isycat.ditto3d.core.exchange.binary

/** A file that can't be read, because it is damaged or uses something this reader doesn't know. */
class UnreadableFileException(message: String) : IllegalArgumentException(message)

internal fun unreadable(message: String): Nothing = throw UnreadableFileException(message)

/**
 * Reads numbers and texts from the bytes between [position] and [end], and never outside of them: a file that promises more than it
 * has gives an [UnreadableFileException].
 */
internal class ByteReader(val bytes: ByteArray, start: Int = 0, val end: Int = bytes.size, internal val bigEndian: Boolean = false) {
    var position: Int = start
        private set

    val remaining: Int get() = end - position

    init {
        if (start < 0 || end > bytes.size || start > end) unreadable("A part of the file lies outside of it")
    }

    fun seek(to: Int) {
        if (to < 0 || to > end) unreadable("Position $to is outside of the data")
        position = to
    }

    /** Passes over [count] bytes and gives the position of the first of them. */
    fun skip(count: Int): Int {
        if (count < 0 || count > remaining) unreadable("The data ends too early")
        val at = position
        position += count
        return at
    }

    fun u8(): Int = bytes[skip(1)].toInt() and BYTE_MASK

    fun u16(): Int {
        val at = skip(Short.SIZE_BYTES)
        val b0 = bytes[at].toInt() and BYTE_MASK
        val b1 = bytes[at + 1].toInt() and BYTE_MASK
        return if (bigEndian) (b0 shl Byte.SIZE_BITS) or b1 else (b1 shl Byte.SIZE_BITS) or b0
    }

    fun i32(): Int {
        val at = skip(Int.SIZE_BYTES)
        return if (bigEndian) i32BeAt(bytes, at) else i32LeAt(bytes, at)
    }

    fun u32(): Long = i32().toLong() and INT_MASK

    fun i64(): Long {
        val at = skip(Long.SIZE_BYTES)
        return if (bigEndian) {
            (i32BeAt(bytes, at).toLong() shl Int.SIZE_BITS) or (i32BeAt(bytes, at + Int.SIZE_BYTES).toLong() and INT_MASK)
        } else {
            (i32LeAt(bytes, at + Int.SIZE_BYTES).toLong() shl Int.SIZE_BITS) or (i32LeAt(bytes, at).toLong() and INT_MASK)
        }
    }

    /** An unsigned number of [size] bytes. One of 8 bytes above the range of a Long comes out negative. */
    fun number(size: Int): Long {
        val at = skip(size)
        var value = 0L
        for (i in 0 until size) {
            val byte = bytes[if (bigEndian) at + i else at + size - 1 - i]
            value = (value shl Byte.SIZE_BITS) or (byte.toLong() and BYTE_MASK.toLong())
        }
        return value
    }

    fun requireRoom(count: Long, bytesEach: Int) {
        if (count < 0 || count > remaining / maxOf(bytesEach, 1)) unreadable("The data ends too early")
    }
}

private const val BYTE_MASK = 0xFF
private const val INT_MASK = 0xFFFF_FFFFL
private const val BYTE_2 = 2
private const val BYTE_3 = 3
private const val SHIFT_8 = 8
private const val SHIFT_16 = 16
private const val SHIFT_24 = 24

private fun i32LeAt(bytes: ByteArray, at: Int): Int = (bytes[at].toInt() and BYTE_MASK) or
    ((bytes[at + 1].toInt() and BYTE_MASK) shl SHIFT_8) or
    ((bytes[at + BYTE_2].toInt() and BYTE_MASK) shl SHIFT_16) or
    ((bytes[at + BYTE_3].toInt() and BYTE_MASK) shl SHIFT_24)

private fun i32BeAt(bytes: ByteArray, at: Int): Int = ((bytes[at].toInt() and BYTE_MASK) shl SHIFT_24) or
    ((bytes[at + 1].toInt() and BYTE_MASK) shl SHIFT_16) or
    ((bytes[at + BYTE_2].toInt() and BYTE_MASK) shl SHIFT_8) or
    (bytes[at + BYTE_3].toInt() and BYTE_MASK)

/** Reads a 32-bit float at [at] without advancing [ByteReader.position], safe across threads. */
internal fun ByteReader.f32At(at: Int): Float {
    if (at < 0 || at + Int.SIZE_BYTES > end) unreadable("The data ends too early")
    return Float.fromBits(if (bigEndian) i32BeAt(bytes, at) else i32LeAt(bytes, at))
}

internal fun ByteReader.f32(): Float = Float.fromBits(i32())

internal fun ByteReader.f64(): Double = Double.fromBits(i64())

internal fun ByteReader.floats(count: Int): FloatArray {
    requireRoom(count.toLong(), Float.SIZE_BYTES)
    val start = skip(count * Float.SIZE_BYTES)
    val out = FloatArray(count)
    if (bigEndian) {
        for (i in 0 until count) out[i] = Float.fromBits(i32BeAt(bytes, start + i * Float.SIZE_BYTES))
    } else {
        for (i in 0 until count) out[i] = Float.fromBits(i32LeAt(bytes, start + i * Float.SIZE_BYTES))
    }
    return out
}

/** A number of things that still have to fit into the data, with at least [bytesEach] bytes for each. */
internal fun ByteReader.count(bytesEach: Int): Int {
    val count = u32()
    requireRoom(count, bytesEach)
    return count.toInt()
}

internal fun ByteReader.take(count: Int): ByteArray {
    val at = skip(count)
    return bytes.copyOfRange(at, at + count)
}

internal fun ByteReader.text(byteCount: Int): String {
    val at = skip(byteCount)
    return bytes.decodeToString(at, at + byteCount)
}
