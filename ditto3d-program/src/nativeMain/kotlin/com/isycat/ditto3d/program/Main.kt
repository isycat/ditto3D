@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.ditto3d.program

import com.isycat.ditto3d.editor.Ditto3dExtension
import com.isycat.ditto3d.editor.Ditto3dHostHooks
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.kernel.cinterop.dm_abi_version
import com.isycat.dittomat.DittoMatExtension
import com.isycat.editormodule.frame.SystemDialogs
import com.isycat.editormodule.frame.runEditor
import toolkit.files.Preferences
import toolkit.files.Product
import toolkit.shell.Outside

private val IMPORT_MESH_PATTERNS = listOf("*.glb", "*.gltf", "*.usd", "*.usda", "*.fbx", "*.obj", "*.3mf", "*.stl", "*.ditto3d")
private val IMAGE_PATTERNS = listOf("*.png", "*.webp", "*.tga", "*.jpg", "*.jpeg", "*.bmp")

/** ditto3D native desktop entry point on `editor-module-frame` (`runEditor`, zero JVM, DWM-cloaked first frame). */
fun main(args: Array<String>) {
    Product.start(Ditto3dNativeBrand.ID, Ditto3dNativeBrand.COMPANY)
    Outside.forPerson = true
    Ditto3dHostHooks.onPickImportFile = {
        SystemDialogs.openFile(
            title = Ditto3dStrings.actionImportMeshFile(),
            directory = null,
            patterns = IMPORT_MESH_PATTERNS,
            description = Ditto3dStrings.documentTypeName(),
        )
    }
    Ditto3dHostHooks.onPickImageFile = {
        SystemDialogs.openFile(
            title = Ditto3dStrings.actionLoadImage(),
            directory = null,
            patterns = IMAGE_PATTERNS,
            description = Ditto3dStrings.fileFilterImages(),
        )
    }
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
