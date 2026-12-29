package com.isycat.ditto3d.program

import platform.Foundation.NSBundle

internal actual fun ownProgram(): String? = NSBundle.mainBundle.executablePath
