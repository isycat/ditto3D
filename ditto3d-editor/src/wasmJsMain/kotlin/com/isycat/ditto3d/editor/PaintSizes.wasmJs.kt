package com.isycat.ditto3d.editor

/** The blended texture alone takes 3.5 GB at 8192, and the kernel can address 4 GB in a browser. */
internal actual val maxPaintResolution: Int = 4096
internal actual val paintMemoryLimit: Long = 4L shl 30
