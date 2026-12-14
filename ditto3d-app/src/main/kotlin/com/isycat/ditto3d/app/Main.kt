package com.isycat.ditto3d.app

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.isycat.ditto3d.editor.Ditto3dActionIcons
import com.isycat.ditto3d.editor.Ditto3dHostHooks
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.viewport.Ditto3dTheme
import com.isycat.ditto3d.viewport.HintedScrollColumn
import com.isycat.ditto3d.viewport.LocalMotion
import com.isycat.ditto3d.viewport.Motion
import com.isycat.dittomat.DittoMatHostHooks
import com.isycat.editormodule.Command
import com.isycat.editormodule.Log
import com.isycat.editormodule.extension.EditorExtension
import com.isycat.editormodule.frame.HostWindows
import com.isycat.editormodule.frame.SystemDialogs
import com.isycat.editormodule.frame.rememberHostWindowState
import com.isycat.editormodule.host.EditorProgram
import com.isycat.editormodule.host.HostDocuments
import com.isycat.editormodule.host.HostExtensions
import com.isycat.editormodule.host.HostSettings
import com.isycat.editormodule.host.systemHost
import kotlinx.coroutines.delay
import toolkit.appshell.InterfaceRows
import toolkit.appshell.PreferencesPage
import toolkit.crash.Crashes
import toolkit.files.Preferences
import toolkit.files.Product
import toolkit.files.filePath
import toolkit.shell.AppUserModel
import toolkit.shell.Outside
import toolkit.ui.FirstPicture
import toolkit.ui.Icons
import toolkit.ui.InterfaceSetup
import toolkit.ui.Label
import toolkit.ui.LastCrashNotice
import toolkit.ui.LocalAppIcon
import toolkit.ui.LocalColors
import toolkit.ui.LocalType
import toolkit.ui.OffScreen
import toolkit.ui.OpeningCard
import toolkit.ui.PreferencesPageHeader
import toolkit.ui.SwingPainting
import toolkit.ui.drawnIcon
import toolkit.ui.host.PrivateDesktop
import toolkit.ui.host.runApplication
import java.awt.FileDialog
import java.awt.Frame
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.ServiceLoader
import java.util.concurrent.CompletableFuture
import javax.swing.SwingUtilities
import kotlin.system.exitProcess

private const val OPENING_TIMINGS = "ditto3d-opening-times.txt"
private const val SPLASH_LOGO_SIZE = 256
private const val MILLIS_PER_SECOND = 1000.0
private val QUIET_SPLASH_FLAGS = listOf("--smoke", "--capture", "--ui-capture", "--write-splash")

fun buildDitto3dProgram(): EditorProgram = EditorProgram(
    id = Ditto3dBrand.PRODUCT_ID,
    name = Ditto3dStrings.appName(),
    icon = Ditto3dActionIcons.brandMark,
    accent = Ditto3dBrand.ACCENT_COMPOSE,
    pages = { state ->
        listOf(
            PreferencesPage(
                title = Ditto3dStrings.prefGeneralTitle(),
                icon = Icons.Settings,
                description = Ditto3dStrings.prefGeneralDesc(),
                id = "ditto3d.general",
            ) { modifier -> GeneralPreferencesPage(state, modifier) },
        )
    },
    start = { documents -> Ditto3dStartPage(documents) },
)

@Composable
private fun GeneralPreferencesPage(state: HostDocuments, modifier: Modifier) {
    val interfaceSettings = state.settings.interfaceSettings
    Column(modifier.fillMaxWidth()) {
        PreferencesPageHeader(
            resetTip = Ditto3dStrings.prefGeneralTitle(),
            enabled = interfaceSettings.changed,
            onReset = interfaceSettings::reset,
        ) {
            Label(
                Ditto3dStrings.prefGeneralDesc(),
                Modifier.weight(1f),
                style = LocalType.current.small,
                color = LocalColors.current.textMuted,
                maxLines = 2,
            )
        }
        HintedScrollColumn(Modifier.weight(1f).fillMaxWidth(), Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp)) {
            Spacer(Modifier.height(6.dp))
            InterfaceRows(interfaceSettings)
        }
    }
}

fun main(args: Array<String>) {
    Product.start(Ditto3dBrand.PRODUCT_ID, Ditto3dBrand.COMPANY)
    val cli = HeadlessCliOptions.parse(args)
    if (dispatchHeadlessCommand(cli)) return
    if (cli.offScreen) {
        PrivateDesktop.startThere(args)?.let { exitProcess(it) }
    }
    launchDesktopApp(cli)
}

private fun dispatchHeadlessCommand(cli: HeadlessCliOptions): Boolean {
    if (cli.writeSplashDir != null) {
        writeSplashAssets(cli.writeSplashDir)
        return true
    }
    if (cli.smoke) {
        println(HeadlessCli.runSmoke())
        return true
    }
    if (cli.captureFile != null) {
        val report = HeadlessCli.runCapture(cli)
        println(
            "DITTO3D CAPTURE OK -> ${report.outputFile} " +
                "(verts=${report.vertexCount}, tris=${report.triangleCount}, " +
                "textured=${report.textured}, load=${"%.1f".format(report.loadMs)}ms, render=${"%.1f".format(report.renderMs)}ms)",
        )
        return true
    }
    if (cli.uiCaptureFile != null) {
        val file = HeadlessCli.runUiCapture(cli)
        println("DITTO3D UI CAPTURE OK -> $file")
        exitProcess(0)
    }
    return false
}

private fun writeSplashAssets(dir: Path) {
    val target = dir.toAbsolutePath().normalize()
    Files.createDirectories(target)
    OpeningCard.writeSplash(
        target,
        Ditto3dStrings.appName(),
        Ditto3dBrand.markOnly(SPLASH_LOGO_SIZE),
        Ditto3dStrings.splashStarting(),
        Ditto3dBrand.openingLook,
        QUIET_SPLASH_FLAGS,
        "--off-screen",
    )
    copyPrimarySplashPreview(target)
}

private fun copyPrimarySplashPreview(dir: Path) {
    val manifest = dir.resolve("splash.txt")
    if (!Files.isRegularFile(manifest)) return
    val imageRows = Files.readAllLines(manifest)
        .map { it.trim() }
        .filter { it.startsWith("image ") }
        .map { it.split(' ') }
    val row100 = imageRows.firstOrNull { it.getOrNull(1) == "100" } ?: imageRows.firstOrNull() ?: return
    val emptyName = row100.getOrNull(8) ?: return
    val emptyFile = dir.resolve(emptyName)
    if (Files.isRegularFile(emptyFile)) {
        Files.copy(emptyFile, dir.resolve("splash.png"), StandardCopyOption.REPLACE_EXISTING)
    }
}

private fun launchDesktopApp(cli: HeadlessCliOptions) {
    prepareDesktopProcess(cli.offScreen)
    if (!cli.offScreen) HighRefreshClock.install()
    val pace = PointerPace.install()
    val motion = if (cli.offScreen) null else Motion(HidMotion.started())
    pace.suppressWheel = { motion?.input?.recentlyFlying == true }
    val program = buildDitto3dProgram()
    val parts = CompletableFuture.supplyAsync { loadHostParts(program) }
    val card = showOpeningSplash()

    val appPreferences = if (OffScreen.running) null else Preferences(Product.home().resolve(program.id))
    val initialFile = cli.openFile?.toAbsolutePath()?.normalize()?.takeIf { Files.isRegularFile(it) }
    // Join before entering runApplication so HostSettings' Compose MutableStates exist before the initial snapshot.
    val loaded = parts.join()

    runApplication {
        val scope = rememberCoroutineScope()
        val state = remember {
            card.step(Ditto3dStrings.splashOpening())
            HostDocuments(
                program.name,
                loaded.extensions,
                Log(),
                SystemDialogs,
                scope,
                appPreferences,
                loaded.settings,
                onQuit = { shutdownDesktopApp(::exitApplication) },
                platform = systemHost,
                newMakesDocument = true,
            ).also { docs ->
                Ditto3dHostHooks.onNewScene = { docs.newDocument() }
                Ditto3dHostHooks.onPickImportFile = ::pickImportMeshFile
                Ditto3dHostHooks.onPickImageFile = ::pickImageFile
                DittoMatHostHooks.onOpenDocument = { matDoc -> docs.show(matDoc) }
                initialFile?.let { docs.open(it.filePath) }
            }
        }
        val icon = drawnIcon(Ditto3dBrand::logo)
        CompositionLocalProvider(LocalAppIcon provides icon, LocalMotion provides motion) {
            HostWindows(
                state = state,
                program = program,
                windowState = rememberHostWindowState(appPreferences),
                icon = icon,
                around = { body ->
                    // Pump PointerPace on the window's own display VSync clock (not application scope!).
                    LaunchedEffect(pace) { pace.handOnFrames() }
                    CompositionLocalProvider(LocalMotion provides motion) { Ditto3dTheme { body() } }
                },
            ) {
                Ditto3dTheme { LastCrashNotice(program.name) }
                LaunchedEffect(Unit) { finishStartupAfterFirstFrame(card, cli.quitAfterSeconds, ::exitApplication) }
            }
        }
    }
    Crashes.ended()
    exitProcess(0)
}

private suspend fun finishStartupAfterFirstFrame(card: OpeningCard, quitSeconds: Double?, exit: () -> Unit) {
    withFrameNanos {}
    card.close()
    FirstPicture.drawn()
    if (quitSeconds != null) {
        delay((quitSeconds * MILLIS_PER_SECOND).toLong().coerceAtLeast(1L))
        exit()
    }
}

private fun shutdownDesktopApp(exit: () -> Unit) {
    HidMotion.stop()
    Crashes.ended()
    exit()
}

private fun prepareDesktopProcess(offScreen: Boolean) {
    AppUserModel.claim()
    Outside.forPerson = true
    Crashes.install(Ditto3dBrand.PRODUCT_ID)
    if (offScreen) {
        System.setProperty("toolkit.offScreen", "true")
        OffScreen.install()
    }
}

private fun showOpeningSplash(): OpeningCard {
    InterfaceSetup.prepare()
    SwingUtilities.invokeAndWait(SwingPainting::dark)
    val card = OpeningCard.show(
        Ditto3dStrings.appName(),
        { Ditto3dBrand.markOnly(SPLASH_LOGO_SIZE) },
        listOf(Ditto3dStrings.splashStarting(), Ditto3dStrings.splashOpening()),
        Preferences.shared().directory.resolve(OPENING_TIMINGS).takeUnless { OffScreen.running },
        Ditto3dBrand.openingLook,
    )
    SwingUtilities.invokeAndWait(SwingPainting::tiled)
    FirstPicture.hold()
    return card
}

private val IMPORT_EXTENSIONS = setOf("ditto3d", "glb", "gltf", "usd", "usda", "fbx", "obj", "3mf", "stl")
private val IMAGE_EXTENSIONS = setOf("png", "webp", "tga", "jpg", "jpeg", "bmp")

private fun pickImportMeshFile(): toolkit.files.FilePath? = pickFileWithExtensions("Import 3D Mesh", IMPORT_EXTENSIONS)

private fun pickImageFile(): toolkit.files.FilePath? = pickFileWithExtensions("Load Image (PNG, WebP, TGA)", IMAGE_EXTENSIONS)

private fun pickFileWithExtensions(title: String, extensions: Set<String>): toolkit.files.FilePath? {
    val dialog = FileDialog(null as Frame?, title, FileDialog.LOAD)
    dialog.file = extensions.joinToString(";") { "*.$it" }
    dialog.setFilenameFilter { _, name ->
        val ext = name.substringAfterLast('.', "").lowercase()
        ext in extensions
    }
    dialog.isVisible = true
    val dir = dialog.directory ?: return null
    val file = dialog.file ?: return null
    return Path.of(dir, file).filePath
}

private class LoadedHostParts(val settings: HostSettings<Command>, val extensions: HostExtensions)

private fun loadHostParts(program: EditorProgram): LoadedHostParts {
    val shared = if (OffScreen.running) null else Preferences.shared()
    val settings = HostSettings(
        shared,
        Command.STANDARD + Command.LEFT_PANELS,
        program.keyScopes,
        program.mainView,
    )
    val extensions = HostExtensions.of(ServiceLoader.load(EditorExtension::class.java).toList())
    return LoadedHostParts(settings, extensions)
}
