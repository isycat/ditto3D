package com.isycat.ditto3d.editor

import platform.posix._SC_PAGESIZE
import platform.posix._SC_PHYS_PAGES
import platform.posix.sysconf

internal actual fun computerMemory(): Long {
    val pages = sysconf(_SC_PHYS_PAGES)
    val bytes = sysconf(_SC_PAGESIZE)
    return if (pages > 0 && bytes > 0) pages * bytes else 0
}
