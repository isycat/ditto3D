@file:OptIn(ExperimentalForeignApi::class)

package com.isycat.ditto3d.viewport

import kotlinx.cinterop.CFunction
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.invoke
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.value
import platform.posix.RTLD_NOW
import platform.posix.dlopen
import platform.posix.dlsym

internal actual fun setSystemPointerHidden(hidden: Boolean) {
    XFixesPointer.opened?.setHidden(hidden)
}

private typealias DisplayCall = CFunction<(COpaquePointer?) -> Int>
private typealias WindowCall = CFunction<(COpaquePointer?, ULong) -> Unit>
private typealias VersionCall = CFunction<(COpaquePointer?, CPointer<IntVar>, CPointer<IntVar>) -> Int>

/**
 * X11's pointer, hidden through the XFixes extension on a connection of its own: the server shows the pointer again
 * should the program end while it is hidden.
 */
private class XFixesPointer(
    private val display: COpaquePointer,
    private val root: ULong,
    private val hide: CPointer<WindowCall>,
    private val show: CPointer<WindowCall>,
    private val flush: CPointer<DisplayCall>,
) {
    fun setHidden(hidden: Boolean) {
        if (hidden) hide(display, root) else show(display, root)
        flush(display)
    }

    companion object {
        /** Null where the display or the extension is missing: the pointer then stays as it is. */
        val opened: XFixesPointer? by lazy { open() }

        private const val HIDING_SINCE = 4

        private fun open(): XFixesPointer? {
            val x11 = dlopen("libX11.so.6", RTLD_NOW) ?: return null
            val fixes = dlopen("libXfixes.so.3", RTLD_NOW) ?: return null
            val connect = dlsym(x11, "XOpenDisplay")?.reinterpret<CFunction<(COpaquePointer?) -> COpaquePointer?>>()
            val rootOf = dlsym(x11, "XDefaultRootWindow")?.reinterpret<CFunction<(COpaquePointer?) -> ULong>>()
            val flush = dlsym(x11, "XFlush")?.reinterpret<DisplayCall>()
            val version = dlsym(fixes, "XFixesQueryVersion")?.reinterpret<VersionCall>()
            val hide = dlsym(fixes, "XFixesHideCursor")?.reinterpret<WindowCall>()
            val show = dlsym(fixes, "XFixesShowCursor")?.reinterpret<WindowCall>()
            if (connect == null || rootOf == null || flush == null) return null
            if (version == null || hide == null || show == null) return null
            val display = connect(null) ?: return null
            return if (canHide(version, display)) XFixesPointer(display, rootOf(display), hide, show, flush) else null
        }

        private fun canHide(version: CPointer<VersionCall>, display: COpaquePointer): Boolean = memScoped {
            val major = alloc<IntVar>().apply { value = HIDING_SINCE }
            val minor = alloc<IntVar>()
            version(display, major.ptr, minor.ptr) != 0 && major.value >= HIDING_SINCE
        }
    }
}
