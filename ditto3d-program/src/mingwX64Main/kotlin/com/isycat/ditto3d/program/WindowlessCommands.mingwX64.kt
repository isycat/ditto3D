@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.ditto3d.program

import platform.posix.freopen
import platform.posix.stderr
import platform.windows.ATTACH_PARENT_PROCESS
import platform.windows.AttachConsole
import platform.windows.CP_UTF8
import platform.windows.GetFileType
import platform.windows.GetStdHandle
import platform.windows.STD_ERROR_HANDLE
import platform.windows.SetConsoleOutputCP

/** Windows gives a program with windows no console. An error stream that was redirected to a file or a pipe is left alone. */
internal actual fun writeToConsole() {
    if (GetFileType(GetStdHandle(STD_ERROR_HANDLE)) != FILE_TYPE_UNKNOWN) return
    if (AttachConsole(ATTACH_PARENT_PROCESS) == 0) return
    SetConsoleOutputCP(CP_UTF8.toUInt())
    freopen("CONOUT$", "w", stderr)
}

private const val FILE_TYPE_UNKNOWN = 0u
