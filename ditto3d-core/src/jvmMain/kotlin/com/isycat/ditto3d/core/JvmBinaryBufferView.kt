package com.isycat.ditto3d.core

import java.lang.foreign.MemorySegment
import java.lang.foreign.ValueLayout

/** Zero-copy JVM FFM implementation of [BinaryBufferView] backed directly by a native [MemorySegment]. */
class JvmBinaryBufferView(val segment: MemorySegment) : BinaryBufferView {
    override val byteSize: Long get() = segment.byteSize()
    override fun getByte(byteOffset: Long): Byte = segment.get(ValueLayout.JAVA_BYTE, byteOffset)
    override fun getShort(byteOffset: Long): Short = segment.get(ValueLayout.JAVA_SHORT_UNALIGNED, byteOffset)
    override fun getInt(byteOffset: Long): Int = segment.get(ValueLayout.JAVA_INT_UNALIGNED, byteOffset)
    override fun getFloat(byteOffset: Long): Float = segment.get(ValueLayout.JAVA_FLOAT_UNALIGNED, byteOffset)
}
