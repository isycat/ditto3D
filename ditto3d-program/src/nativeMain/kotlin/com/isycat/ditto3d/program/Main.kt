@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlin.experimental.ExperimentalNativeApi::class)

package com.isycat.ditto3d.program

import com.isycat.ditto3d.editor.Ditto3dExtension
import com.isycat.ditto3d.editor.Ditto3dHostHooks
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.kernel.cinterop.dm_abi_version
import com.isycat.dittomat.DittoMatExtension
import com.isycat.editormodule.frame.SystemDialogs
import com.isycat.editormodule.frame.runEditor
import kotlinx.cinterop.toKString
import platform.posix.fclose
import platform.posix.fopen
import platform.posix.fputs
import platform.posix.getenv
import toolkit.bugs.BugFiling
import toolkit.bugs.BugSource
import toolkit.files.FilePath
import toolkit.files.Preferences
import toolkit.files.Product
import toolkit.shell.Outside
import kotlin.native.setUnhandledExceptionHook
import kotlin.native.terminateWithUnhandledException
import kotlin.system.exitProcess

private val IMPORT_MESH_PATTERNS = listOf("*.glb", "*.gltf", "*.usd", "*.usda", "*.fbx", "*.obj", "*.3mf", "*.stl", "*.ditto3d")
private val IMAGE_PATTERNS = listOf("*.png", "*.webp", "*.tga", "*.jpg", "*.jpeg", "*.bmp")

/** ditto3D native desktop entry point on `editor-module-frame` (`runEditor`, zero JVM, DWM-cloaked first frame). */
fun main(args: Array<String>) {
    installNativeCrashLogHook()
    Product.start(Ditto3dNativeBrand.ID, Ditto3dNativeBrand.COMPANY)
    NativeThumbnailer.handleIfRequested(args)?.let { exitProcess(it) }
    Outside.forPerson = true
    if ("--off-screen" !in args && "--smoke" !in args) {
        ensureNativeFileAssociations()
    }
    installNativeFilePickers()
    val abiVersion = dm_abi_version().toInt()
    val program = nativeDitto3dProgram(abiVersion)
    BugFiling.source = BugSource(
        app = Ditto3dNativeBrand.ID,
        version = "native-abi-$abiVersion",
        name = Ditto3dNativeBrand.NAME,
    )
    runEditor(
        program = program,
        args = args,
        modules = listOf(Ditto3dExtension(), DittoMatExtension()),
        icon = BesideWindowIcon.loadOrFallback(),
        titleBarIcon = BesideWindowIcon.loadTitleBarOrFallback(),
        settings = nativeDitto3dSettings(program, Preferences.shared()),
    )
}

private fun installNativeFilePickers() {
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
    Ditto3dHostHooks.onPickMaterialFile = {
        SystemDialogs.openFile(
            title = "Import Material",
            directory = null,
            patterns = listOf("*.dittomat", "*.mtlx"),
            description = "Materials (.dittomat, .mtlx)",
        )
    }
    Ditto3dHostHooks.onPickExportFile = { title, suggested, patterns, description ->
        SystemDialogs.saveFile(
            title = title,
            suggested = FilePath.of(suggested),
            patterns = patterns,
            description = description,
        )
    }
    Ditto3dHostHooks.onPickExport3mfFile = { suggested ->
        SystemDialogs.saveFile(
            title = Ditto3dStrings.export3mfTitle(),
            suggested = FilePath.of(suggested),
            patterns = listOf("*.3mf"),
            description = Ditto3dStrings.export3mfFilter(),
        )
    }
}

private fun installNativeCrashLogHook() {
    setUnhandledExceptionHook { throwable ->
        writeNativeCrashLog(throwable)
        terminateWithUnhandledException(throwable)
    }
}

private fun writeNativeCrashLog(throwable: Throwable) {
    val home = getenv("HOME")?.toKString()?.takeIf { it.isNotBlank() }
        ?: getenv("USERPROFILE")?.toKString()?.takeIf { it.isNotBlank() }
        ?: return
    val base = home.trimEnd('/', '\\')
    val trace = "Uncaught Kotlin/Native exception:\n${throwable.stackTraceToString()}\n\n"
    val targets = listOf("$base/.ditto3d/ditto3d/logs/crash.log", "$base/.ditto3d/crash.log")
    val fp = targets.firstNotNullOfOrNull { fopen(it, "a") } ?: return
    try {
        fputs(trace, fp)
    } finally {
        fclose(fp)
    }
}
