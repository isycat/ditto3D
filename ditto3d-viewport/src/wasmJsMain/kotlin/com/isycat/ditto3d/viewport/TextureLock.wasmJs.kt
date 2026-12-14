package com.isycat.ditto3d.viewport

internal actual inline fun <T> withTextureLock(texture: Texture2D, block: () -> T): T = block()
