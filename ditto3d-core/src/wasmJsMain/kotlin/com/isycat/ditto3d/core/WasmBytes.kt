@file:OptIn(ExperimentalWasmJsInterop::class, UnsafeWasmMemoryApi::class)

package com.isycat.ditto3d.core

import kotlin.wasm.unsafe.Pointer
import kotlin.wasm.unsafe.UnsafeWasmMemoryApi
import kotlin.wasm.unsafe.wasmMemory
import kotlin.wasm.unsafe.withScopedMemoryAllocator

fun ByteArray.toJsBytes(): JsAny = newBytes(size).also { out ->
    if (isEmpty()) return@also
    val chunkCap = minOf(size, CHUNK_BYTES)
    withScopedMemoryAllocator { memory ->
        val base = memory.allocate(chunkCap).address
        var offset = 0
        while (offset < size) {
            val chunk = minOf(chunkCap, size - offset)
            val words = chunk ushr WORD_SHIFT
            for (w in 0 until words) {
                val rel = w shl WORD_SHIFT
                Pointer(base + rel.toUInt()).storeInt(packLeInt(offset + rel))
            }
            for (i in (words shl WORD_SHIFT) until chunk) {
                Pointer(base + i.toUInt()).storeByte(this[offset + i])
            }
            copyFromWasmBytes(wasmMemory, base.toInt(), out, offset, chunk)
            offset += chunk
        }
    }
}

fun JsAny.toBytes(): ByteArray {
    val len = length(this)
    if (len == 0) return ByteArray(0)
    val out = ByteArray(len)
    val chunkCap = minOf(len, CHUNK_BYTES)
    withScopedMemoryAllocator { memory ->
        val base = memory.allocate(chunkCap).address
        var offset = 0
        while (offset < len) {
            val chunk = minOf(chunkCap, len - offset)
            copyToWasmBytes(this, offset, wasmMemory, base.toInt(), chunk)
            val words = chunk ushr WORD_SHIFT
            for (w in 0 until words) {
                val rel = w shl WORD_SHIFT
                val packed = Pointer(base + rel.toUInt()).loadInt()
                val b = offset + rel
                out[b] = packed.toByte()
                out[b + 1] = (packed ushr SHIFT_8).toByte()
                out[b + OFFSET_2] = (packed ushr SHIFT_16).toByte()
                out[b + OFFSET_3] = (packed ushr SHIFT_24).toByte()
            }
            for (i in (words shl WORD_SHIFT) until chunk) {
                out[offset + i] = Pointer(base + i.toUInt()).loadByte()
            }
            offset += chunk
        }
    }
    return out
}

fun FloatArray.toJsFloats(): JsAny = newFloats(size).also { out ->
    if (isEmpty()) return@also
    val chunkCap = minOf(size, CHUNK_WORDS)
    withScopedMemoryAllocator { memory ->
        val base = memory.allocate(chunkCap shl WORD_SHIFT).address
        var offset = 0
        while (offset < size) {
            val chunk = minOf(chunkCap, size - offset)
            for (i in 0 until chunk) {
                Pointer(base + (i shl WORD_SHIFT).toUInt()).storeInt(this[offset + i].toRawBits())
            }
            copyFromWasmWords(wasmMemory, base.toInt(), out, offset, chunk)
            offset += chunk
        }
    }
}

fun IntArray.toJsInts(): JsAny = newInts(size).also { out ->
    if (isEmpty()) return@also
    val chunkCap = minOf(size, CHUNK_WORDS)
    withScopedMemoryAllocator { memory ->
        val base = memory.allocate(chunkCap shl WORD_SHIFT).address
        var offset = 0
        while (offset < size) {
            val chunk = minOf(chunkCap, size - offset)
            for (i in 0 until chunk) {
                Pointer(base + (i shl WORD_SHIFT).toUInt()).storeInt(this[offset + i])
            }
            copyFromWasmWords(wasmMemory, base.toInt(), out, offset, chunk)
            offset += chunk
        }
    }
}

/** The first [count] numbers of an `Int32Array`. */
fun JsAny.toInts(count: Int = length(this)): IntArray {
    if (count <= 0) return IntArray(0)
    val out = IntArray(count)
    val chunkCap = minOf(count, CHUNK_WORDS)
    withScopedMemoryAllocator { memory ->
        val base = memory.allocate(chunkCap shl WORD_SHIFT).address
        var offset = 0
        while (offset < count) {
            val chunk = minOf(chunkCap, count - offset)
            copyToWasmWords(this, offset, wasmMemory, base.toInt(), chunk)
            for (i in 0 until chunk) {
                out[offset + i] = Pointer(base + (i shl WORD_SHIFT).toUInt()).loadInt()
            }
            offset += chunk
        }
    }
    return out
}

/** The first [count] numbers of a `Float32Array`. */
fun JsAny.toFloats(count: Int = length(this)): FloatArray {
    if (count <= 0) return FloatArray(0)
    val out = FloatArray(count)
    val chunkCap = minOf(count, CHUNK_WORDS)
    withScopedMemoryAllocator { memory ->
        val base = memory.allocate(chunkCap shl WORD_SHIFT).address
        var offset = 0
        while (offset < count) {
            val chunk = minOf(chunkCap, count - offset)
            copyToWasmWords(this, offset, wasmMemory, base.toInt(), chunk)
            for (i in 0 until chunk) {
                out[offset + i] = Float.fromBits(Pointer(base + (i shl WORD_SHIFT).toUInt()).loadInt())
            }
            offset += chunk
        }
    }
    return out
}

private fun ByteArray.packLeInt(offset: Int): Int = (this[offset].toInt() and BYTE_MASK) or
    ((this[offset + 1].toInt() and BYTE_MASK) shl SHIFT_8) or
    ((this[offset + OFFSET_2].toInt() and BYTE_MASK) shl SHIFT_16) or
    ((this[offset + OFFSET_3].toInt() and BYTE_MASK) shl SHIFT_24)

private const val CHUNK_BYTES = 65_536
private const val WORD_SHIFT = 2
private const val CHUNK_WORDS = CHUNK_BYTES ushr WORD_SHIFT
private const val OFFSET_2 = 2
private const val OFFSET_3 = 3
private const val BYTE_MASK = 0xFF
private const val SHIFT_8 = 8
private const val SHIFT_16 = 16
private const val SHIFT_24 = 24

private fun newBytes(size: Int): JsAny = js("new Uint8Array(size)")
private fun newFloats(size: Int): JsAny = js("new Float32Array(size)")
private fun newInts(size: Int): JsAny = js("new Int32Array(size)")
private fun length(array: JsAny): Int = js("array.length")

private fun copyFromWasmBytes(memory: JsAny, address: Int, target: JsAny, dstOffset: Int, length: Int): Unit =
    js("{ target.set(new Uint8Array(memory.buffer, address >>> 0, length), dstOffset); }")

private fun copyToWasmBytes(source: JsAny, srcOffset: Int, memory: JsAny, address: Int, length: Int): Unit =
    js("{ new Uint8Array(memory.buffer, address >>> 0, length).set(source.subarray(srcOffset, srcOffset + length)); }")

/** Copies [words] of four bytes from [address] on in the program's memory to [target], a typed array, from its [dstWordOffset] on. */
fun copyFromWasmWords(memory: JsAny, address: Int, target: JsAny, dstWordOffset: Int, words: Int): Unit = js(
    "{ new Uint8Array(target.buffer, target.byteOffset + dstWordOffset * 4, words * 4)" +
        ".set(new Uint8Array(memory.buffer, address >>> 0, words * 4)); }",
)

private fun copyToWasmWords(source: JsAny, srcWordOffset: Int, memory: JsAny, address: Int, words: Int): Unit = js(
    "{ new Uint8Array(memory.buffer, address >>> 0, words * 4)" +
        ".set(new Uint8Array(source.buffer, source.byteOffset + srcWordOffset * 4, words * 4)); }",
)
