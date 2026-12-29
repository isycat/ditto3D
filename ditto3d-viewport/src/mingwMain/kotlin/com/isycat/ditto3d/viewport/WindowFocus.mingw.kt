@file:OptIn(ExperimentalForeignApi::class)

package com.isycat.ditto3d.viewport

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.UIntVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.value
import platform.windows.GetCurrentProcessId
import platform.windows.GetForegroundWindow
import platform.windows.GetWindowThreadProcessId

/** Whether any of the program's windows is in front, a dialog or a detached panel too. */
internal actual fun platformWindowFocused(): Boolean = memScoped {
    val owner = alloc<UIntVar>()
    GetWindowThreadProcessId(GetForegroundWindow(), owner.ptr)
    owner.value == GetCurrentProcessId()
}
