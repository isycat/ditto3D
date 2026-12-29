@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.ditto3d.program

import kotlinx.cinterop.toKString
import platform.posix.free
import platform.posix.realpath

internal actual fun ownProgram(): String? {
    val path = realpath("/proc/self/exe", null) ?: return null
    return try {
        path.toKString()
    } finally {
        free(path)
    }
}
