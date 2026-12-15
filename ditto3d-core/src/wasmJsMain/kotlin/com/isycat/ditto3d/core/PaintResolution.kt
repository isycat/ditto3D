package com.isycat.ditto3d.core

// The composite and first paint layer alone need 1 GiB at 2048, before GPU uploads and undo.
internal actual val defaultPaintResolution: Int = 1024
