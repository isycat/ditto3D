package com.isycat.ditto3d.editor

import platform.Foundation.NSProcessInfo

internal actual fun computerMemory(): Long = NSProcessInfo.processInfo.physicalMemory.toLong()
