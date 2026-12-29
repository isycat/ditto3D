package com.isycat.dittomat

import com.isycat.ditto3d.kernel.DittoMatEvalStats
import com.isycat.ditto3d.kernel.DittoMatKernelEvalRequest
import com.isycat.ditto3d.kernel.DittoMatKernelEvalResult
import com.isycat.ditto3d.kernel.NativeDittoMatEvaluator

private val nativeEvaluator = NativeDittoMatEvaluator()
private val detailEvaluator = NativeDittoMatEvaluator()

internal actual fun evaluateNativeDittoMat(req: DittoMatKernelEvalRequest, detail: Boolean): DittoMatKernelEvalResult? = if (detail) {
    detailEvaluator.evaluate(req).also { detailEvaluator.clearCache() }
} else {
    nativeEvaluator.evaluate(req)
}

internal actual fun clearNativeDittoMatCache() = nativeEvaluator.clearCache()

internal actual fun nativeDittoMatStats(reset: Boolean): DittoMatEvalStats? = nativeEvaluator.stats(reset)
