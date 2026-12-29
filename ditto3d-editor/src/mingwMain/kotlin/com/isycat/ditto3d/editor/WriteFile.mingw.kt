@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.ditto3d.editor

import kotlinx.cinterop.CPointer
import kotlinx.cinterop.wcstr
import platform.posix.FILE
import platform.posix._wfopen

internal actual fun openForWriting(path: String): CPointer<FILE>? = _wfopen(path.wcstr, "wb".wcstr)
