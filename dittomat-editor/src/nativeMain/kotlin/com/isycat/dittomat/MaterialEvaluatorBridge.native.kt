package com.isycat.dittomat

import com.isycat.ditto3d.kernel.DittoMatEvalStats
import com.isycat.ditto3d.kernel.DittoMatKernelEvalRequest
import com.isycat.ditto3d.kernel.DittoMatKernelEvalResult
import com.isycat.ditto3d.kernel.NativeDittoMatEvaluator

private val nativeEvaluator = NativeDittoMatEvaluator()

internal actual fun evaluateNativeDittoMat(req: DittoMatKernelEvalRequest): DittoMatKernelEvalResult? = nativeEvaluator.evaluate(req)

internal actual fun clearNativeDittoMatCache() = nativeEvaluator.clearCache()

internal actual fun nativeDittoMatStats(reset: Boolean): DittoMatEvalStats? = nativeEvaluator.stats(reset)
