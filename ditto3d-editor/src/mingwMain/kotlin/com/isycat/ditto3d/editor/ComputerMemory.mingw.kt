@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.ditto3d.editor

import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.sizeOf
import platform.windows.GlobalMemoryStatusEx
import platform.windows.MEMORYSTATUSEX

internal actual fun computerMemory(): Long = memScoped {
    val status = alloc<MEMORYSTATUSEX>()
    status.dwLength = sizeOf<MEMORYSTATUSEX>().toUInt()
    if (GlobalMemoryStatusEx(status.ptr) != 0) status.ullTotalPhys.toLong() else 0
}
