package com.isycat.dittomat

import com.isycat.ditto3d.kernel.MatGraphEvalRequest
import com.isycat.ditto3d.kernel.MatGraphEvalResult
import com.isycat.ditto3d.kernel.MatGraphEvalStats

internal expect fun evaluateNativeMatGraph(req: MatGraphEvalRequest, detail: Boolean): MatGraphEvalResult?

internal expect fun clearNativeMatGraphCache()

internal expect fun nativeMatGraphStats(reset: Boolean = false): MatGraphEvalStats?
