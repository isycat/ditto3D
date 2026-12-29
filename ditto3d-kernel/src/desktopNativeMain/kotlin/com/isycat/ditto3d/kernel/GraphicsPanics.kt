package com.isycat.ditto3d.kernel

import com.isycat.ditto3d.renderer.Renderer
import com.isycat.ditto3d.renderer.onPanic
import com.isycat.ditto3d.renderer.panicOnPurpose

/** The failures of the graphics library that end the program. */
object GraphicsPanics {
    /** Has [told] called where such a failure happens, before the program ends. */
    fun tell(told: (String) -> Unit) = Renderer.onPanic(told)

    /** Ends the program that way, to check that it is reported. */
    fun panicOnPurpose() = Renderer.panicOnPurpose()
}
