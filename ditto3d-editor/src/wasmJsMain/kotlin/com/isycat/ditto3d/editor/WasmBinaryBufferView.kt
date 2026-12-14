@file:OptIn(ExperimentalWasmJsInterop::class)

package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.BinaryBufferView

private external interface LinearMemory : JsAny {
    val buffer: JsAny
}

@JsModule("./memory-view.mjs")
private external fun memoryView(buffer: JsAny, address: Double, size: Double): MemoryRange

private external interface MemoryRange : JsAny {
    val buffer: JsAny
    fun getInt8(offset: Double): Byte
    fun getInt16(offset: Double, littleEndian: Boolean): Short
    fun getInt32(offset: Double, littleEndian: Boolean): Int
    fun getFloat32(offset: Double, littleEndian: Boolean): Float
}

/** A borrowed range. Memory growth replaces the DataView while preserving its bounds. */
class WasmBinaryBufferView(memory: JsAny, private val address: UInt, override val byteSize: Long) : BinaryBufferView {
    init {
        require(byteSize in 0..UInt.MAX_VALUE.toLong())
    }

    private val linearMemory = memory.unsafeCast<LinearMemory>()
    private var cached = memoryView(linearMemory.buffer, address.toDouble(), byteSize.toDouble())
    private val view: MemoryRange
        get() {
            if (cached.buffer !== linearMemory.buffer) cached = memoryView(linearMemory.buffer, address.toDouble(), byteSize.toDouble())
            return cached
        }

    override fun getByte(byteOffset: Long): Byte = view.getInt8(byteOffset.toDouble())
    override fun getShort(byteOffset: Long): Short = view.getInt16(byteOffset.toDouble(), true)
    override fun getInt(byteOffset: Long): Int = view.getInt32(byteOffset.toDouble(), true)
    override fun getFloat(byteOffset: Long): Float = view.getFloat32(byteOffset.toDouble(), true)
}
