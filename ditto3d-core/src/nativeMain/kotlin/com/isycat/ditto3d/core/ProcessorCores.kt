package com.isycat.ditto3d.core

import kotlin.experimental.ExperimentalNativeApi

@OptIn(ExperimentalNativeApi::class)
internal actual val processorCores: Int get() = Platform.getAvailableProcessors()
