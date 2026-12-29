package com.isycat.ditto3d.editor

/** Bytes of memory that this computer has, or 0 when it does not say. */
internal expect fun computerMemory(): Long

private val memory = computerMemory()

internal actual val maxPaintResolution: Int = maxPaintResolutionWith(memory)
internal actual val paintMemoryLimit: Long = paintMemoryLimitWith(memory)
