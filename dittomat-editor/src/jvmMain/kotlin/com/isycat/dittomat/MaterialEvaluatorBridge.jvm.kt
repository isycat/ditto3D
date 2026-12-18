package com.isycat.dittomat

import com.isycat.ditto3d.kernel.DittoMatEvalStats
import com.isycat.ditto3d.kernel.DittoMatKernelEvalRequest
import com.isycat.ditto3d.kernel.DittoMatKernelEvalResult
import com.isycat.ditto3d.kernel.DittoMatNativeEvaluator

internal actual fun evaluateNativeDittoMat(req: DittoMatKernelEvalRequest): DittoMatKernelEvalResult? =
    DittoMatNativeEvaluator.evaluate(req)

internal actual fun clearNativeDittoMatCache() = DittoMatNativeEvaluator.clearCache()

internal actual fun nativeDittoMatStats(reset: Boolean): DittoMatEvalStats? =
    if (DittoMatNativeEvaluator.isAvailable) DittoMatNativeEvaluator.stats(reset) else null
