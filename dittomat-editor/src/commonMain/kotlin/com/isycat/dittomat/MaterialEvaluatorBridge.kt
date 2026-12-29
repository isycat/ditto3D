package com.isycat.dittomat

import com.isycat.ditto3d.kernel.DittoMatEvalStats
import com.isycat.ditto3d.kernel.DittoMatKernelEvalRequest
import com.isycat.ditto3d.kernel.DittoMatKernelEvalResult

/** [detail] evaluates apart from previews, which then never wait for it, and keeps nothing afterwards. */
internal expect fun evaluateNativeDittoMat(req: DittoMatKernelEvalRequest, detail: Boolean): DittoMatKernelEvalResult?

internal expect fun clearNativeDittoMatCache()

internal expect fun nativeDittoMatStats(reset: Boolean = false): DittoMatEvalStats?
