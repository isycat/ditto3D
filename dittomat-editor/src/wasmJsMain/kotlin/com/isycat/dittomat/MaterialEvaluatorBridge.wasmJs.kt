package com.isycat.dittomat

import com.isycat.ditto3d.kernel.DittoMatEvalStats
import com.isycat.ditto3d.kernel.DittoMatKernelEvalRequest
import com.isycat.ditto3d.kernel.DittoMatKernelEvalResult

internal actual fun evaluateNativeDittoMat(req: DittoMatKernelEvalRequest, detail: Boolean): DittoMatKernelEvalResult? = null

internal actual fun clearNativeDittoMatCache() = Unit

internal actual fun nativeDittoMatStats(reset: Boolean): DittoMatEvalStats? = null
