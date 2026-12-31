@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.ditto3d.program

import com.isycat.ditto3d.app.documentsKeptAgainstCrashes
import com.isycat.ditto3d.core.painting.PaintingReaders
import com.isycat.ditto3d.core.substance.Substances
import com.isycat.ditto3d.editor.Ditto3dExtension
import com.isycat.ditto3d.editor.Ditto3dHostHooks
import com.isycat.ditto3d.editor.Ditto3dPreferencesPages
import com.isycat.ditto3d.editor.IMAGE_PATTERNS
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.kernel.cinterop.dm_abi_version
import com.isycat.dittomat.DittoMatExtension
import com.isycat.editormodule.frame.WindowDialogs
import com.isycat.editormodule.frame.runEditor
import com.isycat.editormodule.host.HostDialogs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.launch
import toolkit.bugs.BugFiling
import toolkit.bugs.BugSource
import toolkit.crash.Crashes
import toolkit.files.FilePath
import toolkit.files.Preferences
import toolkit.files.Product
import toolkit.shell.Outside
import kotlin.system.exitProcess

private const val SHOW_FPS_FLAG = "--show-fps"
private const val QUIT_AFTER_FLAG = "--quit-after"
private val IMPORT_MESH_PATTERNS = listOf("*.glb", "*.gltf", "*.usd", "*.usda", "*.fbx", "*.obj", "*.3mf", "*.stl", "*.ditto3d") +
    PaintingReaders.extensions.map { "*.$it" }

/** ditto3D native desktop entry point on `editor-module-frame` (`runEditor`, zero JVM, DWM-cloaked first frame). */
fun main(args: Array<String>) {
    Product.start(Ditto3dNativeBrand.ID, Ditto3dNativeBrand.COMPANY)
    Substances.reader = SubstanceProgram.beside()
    NativeThumbnailer.handleIfRequested(args)?.let { exitProcess(it) }
    if (WindowlessCommands.areRequested(args)) {
        // The window's own frame does this for a run with a window.
        RunRecord.begin()
        Crashes.install(Ditto3dNativeBrand.ID)
        val code = WindowlessCommands.handleIfRequested(args)
        Crashes.ended()
        exitProcess(code ?: 0)
    }
    RunRecord.begin()
    Outside.forPerson = true
    Ditto3dHostHooks.showFps = SHOW_FPS_FLAG in args
    installNativeFilePickers(WindowDialogs)
    SpaceMouse.start()
    val abiVersion = dm_abi_version().toInt()
    val preferences = Preferences.shared()
    Ditto3dPreferencesPages.keepIn(preferences)
    val program = nativeDitto3dProgram(abiVersion, BuildFacts.VERSION, RecentPictures::of) { CrashNotice() }
    BugFiling.source = BugSource(
        app = Ditto3dNativeBrand.ID,
        version = BuildFacts.DESCRIPTION,
        name = Ditto3dNativeBrand.NAME,
    )
    val failAt = args.indexOf(FailOnPurpose.FLAG)
    val failure = args.getOrNull(failAt + 1)?.takeIf { failAt >= 0 }?.let(FailOnPurpose::of)
    runEditor(
        program = program,
        args = args.filterIndexed { at, word -> word != SHOW_FPS_FLAG && (failAt < 0 || at !in failAt..failAt + 1) }.toTypedArray(),
        modules = listOf(Ditto3dExtension(), DittoMatExtension()),
        icon = BesideWindowIcon.loadOrFallback(),
        titleBarIcon = BesideWindowIcon.loadTitleBarOrFallback(),
        settings = nativeDitto3dSettings(program, preferences),
        makeDocuments = { session ->
            RunRecord.follow(session)
            // Not before runEditor, where a run ends that only tries out a downloaded version. A run that ends by itself is
            // a check. Both leave the system's file types alone.
            if (QUIT_AFTER_FLAG !in args) session.scope.launch(Dispatchers.IO) { ensureNativeFileAssociations() }
            failure?.start(session)
            session.documentsKeptAgainstCrashes(RunRecord::quitting)
        },
    )
}

/** Every file ditto3D asks for by itself is asked for through [dialogs]. */
private fun installNativeFilePickers(dialogs: HostDialogs) {
    Ditto3dHostHooks.onPickImportFile = {
        dialogs.openFile(
            title = Ditto3dStrings.actionImportMeshFile(),
            directory = null,
            patterns = IMPORT_MESH_PATTERNS,
            description = Ditto3dStrings.documentTypeName(),
        )
    }
    Ditto3dHostHooks.onPickImageFile = {
        dialogs.openFile(
            title = Ditto3dStrings.actionLoadImage(),
            directory = null,
            patterns = IMAGE_PATTERNS + "*.sbsar",
            description = Ditto3dStrings.fileFilterImages(),
        )
    }
    Ditto3dHostHooks.onPickPictureFile = {
        dialogs.openFile(
            title = Ditto3dStrings.pickPicture(),
            directory = null,
            patterns = IMAGE_PATTERNS,
            description = Ditto3dStrings.fileFilterImages(),
        )
    }
    Ditto3dHostHooks.onPickMaterialFile = {
        dialogs.openFile(
            title = Ditto3dStrings.paintImportMaterialTitle(),
            directory = null,
            patterns = listOf("*.dittomat", "*.mtlx", "*.sbs", "*.sbsar"),
            description = Ditto3dStrings.fileFilterMaterials(),
        )
    }
    Ditto3dHostHooks.onPickExportFile = { title, suggested, patterns, description ->
        dialogs.saveFile(
            title = title,
            suggested = FilePath.of(suggested),
            patterns = patterns,
            description = description,
        )
    }
    Ditto3dHostHooks.onPickExport3mfFile = { suggested ->
        dialogs.saveFile(
            title = Ditto3dStrings.export3mfTitle(),
            suggested = FilePath.of(suggested),
            patterns = listOf("*.3mf"),
            description = Ditto3dStrings.export3mfFilter(),
        )
    }
}
