package com.isycat.ditto3d.core

/** Size of a number in the kernel's structs, all of whose fields are four bytes. */
internal const val STRUCT_WORD = 4

private const val BYTE_MASK = 0xFF

internal fun ByteArray.putInt(at: Int, value: Int) = repeat(STRUCT_WORD) { this[at + it] = (value ushr (it * Byte.SIZE_BITS)).toByte() }

internal fun ByteArray.intAt(at: Int): Int =
    (0 until STRUCT_WORD).fold(0) { sum, i -> sum or ((this[at + i].toInt() and BYTE_MASK) shl (i * Byte.SIZE_BITS)) }
