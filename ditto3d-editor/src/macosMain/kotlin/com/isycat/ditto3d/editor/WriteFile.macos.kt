@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.ditto3d.editor

import kotlinx.cinterop.CPointer
import platform.posix.FILE
import platform.posix.fopen

internal actual fun openForWriting(path: String): CPointer<FILE>? = fopen(path, "wb")
