package com.isycat.dittomat

import com.isycat.ditto3d.kernel.MatGraphEvalRequest
import com.isycat.ditto3d.kernel.MatGraphEvalResult
import com.isycat.ditto3d.kernel.MatGraphEvalStats

internal actual fun evaluateNativeMatGraph(req: MatGraphEvalRequest): MatGraphEvalResult? = null

internal actual fun clearNativeMatGraphCache() = Unit

internal actual fun nativeMatGraphStats(reset: Boolean): MatGraphEvalStats? = null
