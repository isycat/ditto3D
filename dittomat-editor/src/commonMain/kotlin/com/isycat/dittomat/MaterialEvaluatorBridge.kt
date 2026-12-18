package com.isycat.dittomat

import com.isycat.ditto3d.kernel.DittoMatEvalStats
import com.isycat.ditto3d.kernel.DittoMatKernelEvalRequest
import com.isycat.ditto3d.kernel.DittoMatKernelEvalResult

internal expect fun evaluateNativeDittoMat(req: DittoMatKernelEvalRequest): DittoMatKernelEvalResult?

internal expect fun clearNativeDittoMatCache()

internal expect fun nativeDittoMatStats(reset: Boolean = false): DittoMatEvalStats?
