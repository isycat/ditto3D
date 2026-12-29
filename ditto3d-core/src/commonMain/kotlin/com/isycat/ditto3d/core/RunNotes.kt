package com.isycat.ditto3d.core

import kotlin.concurrent.Volatile

/** Takes note of what a run of ditto3D does, so that the report of a crash or freeze can say it. Any thread may call it. */
interface RunKeeper {
    /** The person started or finished [action]. */
    fun did(action: String)

    /** The 3D view draws with the graphics card [name]. */
    fun drawsWith(name: String)

    /** The graphics card or its driver failed. The program goes on. */
    fun graphicsFailed(what: String)
}

/** Where the parts of ditto3D say what they are doing. Without a [keeper], as in the browser and in tests, it goes nowhere. */
object RunNotes {
    @Volatile
    var keeper: RunKeeper? = null

    fun did(action: String) {
        keeper?.did(action)
    }
}
