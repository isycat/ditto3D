@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.ditto3d.program

import com.isycat.ditto3d.editor.Ditto3dExtension
import com.isycat.ditto3d.kernel.cinterop.dm_abi_version
import com.isycat.dittomat.DittoMatExtension
import com.isycat.editormodule.frame.runEditor
import toolkit.files.Preferences
import toolkit.files.Product
import toolkit.shell.Outside

/** ditto3D native desktop entry point on `editor-module-frame` (`runEditor`, zero JVM, DWM-cloaked first frame). */
fun main(args: Array<String>) {
    Product.start(Ditto3dNativeBrand.ID, Ditto3dNativeBrand.COMPANY)
    Outside.forPerson = true
    val abiVersion = dm_abi_version().toInt()
    val program = nativeDitto3dProgram(abiVersion)
    runEditor(
        program = program,
        args = args,
        modules = listOf(Ditto3dExtension(), DittoMatExtension()),
        icon = WindowIcon,
        settings = nativeDitto3dSettings(program, Preferences.shared()),
    )
}
