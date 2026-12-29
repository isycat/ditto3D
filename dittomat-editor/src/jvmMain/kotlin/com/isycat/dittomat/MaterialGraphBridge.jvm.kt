package com.isycat.dittomat

import com.isycat.ditto3d.kernel.MatGraphDetailEvaluator
import com.isycat.ditto3d.kernel.MatGraphEvalRequest
import com.isycat.ditto3d.kernel.MatGraphEvalResult
import com.isycat.ditto3d.kernel.MatGraphEvalStats
import com.isycat.ditto3d.kernel.MatGraphNativeEvaluator

internal actual fun evaluateNativeMatGraph(req: MatGraphEvalRequest, detail: Boolean): MatGraphEvalResult? = if (detail) {
    MatGraphDetailEvaluator.evaluate(req).also { MatGraphDetailEvaluator.clearCache() }
} else {
    MatGraphNativeEvaluator.evaluate(req)
}

internal actual fun clearNativeMatGraphCache() = MatGraphNativeEvaluator.clearCache()

internal actual fun nativeMatGraphStats(reset: Boolean): MatGraphEvalStats? =
    if (MatGraphNativeEvaluator.isAvailable) MatGraphNativeEvaluator.stats(reset) else null
