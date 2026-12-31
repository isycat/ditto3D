@file:OptIn(ExperimentalForeignApi::class, ExperimentalNativeApi::class)

package com.isycat.ditto3d.program

import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.CPointerVar
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.get
import kotlinx.cinterop.toKString
import kotlin.experimental.ExperimentalNativeApi

/** Starts ditto3D from the one file that is released for Windows. Its launcher unpacks ditto3D.dll and calls this in its own process. */
@CName("toolkit_program_main")
fun programMain(count: Int, arguments: CPointer<CPointerVar<ByteVar>>?): Int {
    main(Array(count) { arguments?.get(it)?.toKString().orEmpty() })
    return 0
}
