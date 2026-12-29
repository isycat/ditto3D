@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.ditto3d.core

import kotlinx.cinterop.CPointer
import kotlinx.cinterop.UByteVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.plus
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.usePinned
import platform.posix.malloc
import platform.posix.memcpy

private const val READ_CHUNK = 16L shl 20

/** Bytes of a file for the kernel to read, which can be more than an array holds. */
class NativeCopy private constructor(val ptr: CPointer<UByteVar>) {
    fun free() = platform.posix.free(ptr)

    companion object {
        /** The caller frees it. */
        suspend fun read(source: ProjectSource, offset: Long, length: Long): NativeCopy {
            val memory = malloc(length.coerceAtLeast(1L).convert()) ?: error("Not enough memory to open the file")
            val copy = NativeCopy(memory.reinterpret())
            var complete = false
            try {
                var done = 0L
                while (done < length) {
                    val chunk = source.read(offset + done, minOf(length - done, READ_CHUNK).toInt())
                    chunk.usePinned { memcpy(copy.ptr + done, it.addressOf(0), chunk.size.convert()) }
                    done += chunk.size
                }
                complete = true
            } finally {
                if (!complete) copy.free()
            }
            return copy
        }
    }
}
