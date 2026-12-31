package com.isycat.ditto3d.program

import toolkit.updates.UpdaterConfig

internal object Ditto3dNativeBrand {
    const val ID: String = "ditto3d"
    const val COMPANY: String = "isycat"
    const val NAME: String = "ditto3D"
    const val PROGRAM: String = "ditto3D"

    /** The signed releases of ditto3D's repository. */
    val updates: UpdaterConfig get() = UpdaterConfig("isycat/ditto3D")
}
