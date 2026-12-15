@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.ditto3d.core

import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.get

/** Zero-copy Kotlin/Native implementation of [BinaryBufferView] over a native C byte pointer. */
class NativeBinaryBufferView(val ptr: CPointer<ByteVar>?, override val byteSize: Long) : BinaryBufferView {
    override fun getByte(byteOffset: Long): Byte = ptr?.get(byteOffset) ?: 0

    override fun getShort(byteOffset: Long): Short {
        val p = ptr ?: return 0
        val b0 = p[byteOffset].toInt() and BYTE_MASK
        val b1 = p[byteOffset + 1L].toInt() and BYTE_MASK
        return (b0 or (b1 shl SHIFT_8)).toShort()
    }

    override fun getInt(byteOffset: Long): Int {
        val p = ptr ?: return 0
        val b0 = p[byteOffset].toInt() and BYTE_MASK
        val b1 = p[byteOffset + 1L].toInt() and BYTE_MASK
        val b2 = p[byteOffset + 2L].toInt() and BYTE_MASK
        val b3 = p[byteOffset + BYTE_3_OFF].toInt() and BYTE_MASK
        return b0 or (b1 shl SHIFT_8) or (b2 shl SHIFT_16) or (b3 shl SHIFT_24)
    }

    override fun getFloat(byteOffset: Long): Float = Float.fromBits(getInt(byteOffset))

    private companion object {
        const val BYTE_MASK = 0xFF
        const val SHIFT_8 = 8
        const val SHIFT_16 = 16
        const val SHIFT_24 = 24
        const val BYTE_3_OFF = 3L
    }
}
