package com.isycat.dittomat

import com.isycat.ditto3d.kernel.MatGraphEvalRequest
import com.isycat.ditto3d.kernel.MatGraphEvalResult
import com.isycat.ditto3d.kernel.MatGraphEvalStats
import com.isycat.ditto3d.kernel.NativeMatGraphEvaluator

private val nativeMatGraphRunner = NativeMatGraphEvaluator()
private val detailRunner = NativeMatGraphEvaluator()

internal actual fun evaluateNativeMatGraph(req: MatGraphEvalRequest, detail: Boolean): MatGraphEvalResult? = if (detail) {
    detailRunner.evaluate(req).also { detailRunner.clearCache() }
} else {
    nativeMatGraphRunner.evaluate(req)
}

internal actual fun clearNativeMatGraphCache() = nativeMatGraphRunner.clearCache()

internal actual fun nativeMatGraphStats(reset: Boolean): MatGraphEvalStats? = nativeMatGraphRunner.stats(reset)
