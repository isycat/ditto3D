package com.isycat.ditto3d.app

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.withFrameNanos
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.viewport.Ditto3dTheme
import com.isycat.ditto3d.viewport.LocalMotion
import com.isycat.ditto3d.viewport.Motion
import com.isycat.ditto3d.viewport.MotionInput
import com.isycat.editormodule.extension.EditorExtension
import com.isycat.editormodule.frame.HostWindows
import com.isycat.editormodule.frame.SystemDialogs
import com.isycat.editormodule.frame.rememberHostWindowState
import com.isycat.editormodule.host.SessionHome
import com.isycat.editormodule.host.systemHost
import kotlinx.coroutines.delay
import toolkit.bugs.BugReports
import toolkit.bugs.BugSource
import toolkit.crash.Crashes
import toolkit.files.Preferences
import toolkit.files.Product
import toolkit.files.filePath
import toolkit.shell.AppUserModel
import toolkit.shell.FileAssociations
import toolkit.shell.FileOpener
import toolkit.shell.FileType
import toolkit.shell.Launcher
import toolkit.shell.LauncherSplash
import toolkit.shell.Outside
import toolkit.shell.OwnProcesses
import toolkit.shell.ProcessAge
import toolkit.ui.FirstPicture
import toolkit.ui.InterfaceSetup
import toolkit.ui.LastCrashNotice
import toolkit.ui.LocalAppIcon
import toolkit.ui.OffScreen
import toolkit.ui.OpeningCard
import toolkit.ui.StartSteps
import toolkit.ui.SwingPainting
import toolkit.ui.drawnIcon
import toolkit.ui.host.PrivateDesktop
import toolkit.ui.host.runApplication
import java.awt.AWTEvent
import java.awt.Canvas
import java.awt.Component
import java.awt.Container
import java.awt.Toolkit
import java.awt.Window
import java.awt.event.ContainerEvent
import java.awt.event.WindowEvent
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.time.Duration
import java.time.Instant
import java.util.ServiceLoader
import java.util.concurrent.CompletableFuture
import javax.swing.JFrame
import javax.swing.SwingUtilities
import kotlin.system.exitProcess

private const val PROGRAM_NAME = "ditto3D"
private const val OPENING_TIMINGS = "ditto3d-opening-times.txt"
private const val SPLASH_LOGO_SIZE = 256
private const val MILLIS_PER_SECOND = 1000.0
private val QUIET_SPLASH_FLAGS = listOf("--smoke", "--capture", "--ui-capture", "--write-splash", "--thumbnail")

internal object Ditto3dAppFiles : FileOpener {
    override val id: String = "ditto3d"
    override val name: String = "ditto3D"
    override val takesDefault: Boolean = true
    override val categories: List<String> = listOf("Graphics", "3DGraphics")
    override val fileTypes: List<FileType> = listOf(
        FileType(
            extension = "ditto3d",
            description = "ditto3D scene",
            mimeType = "application/x-ditto3d",
            identifier = "com.isycat.ditto3d.scene",
            declares = true,
            thumbnail = true,
        ),
        FileType(
            extension = "dittomat",
            description = "ditto3D material",
            mimeType = "application/x-dittomat",
            identifier = "com.isycat.ditto3d.material",
            declares = true,
            thumbnail = true,
        ),
    )
}

fun main(args: Array<String>) {
    Product.start(Ditto3dBrand.PRODUCT_ID, Ditto3dBrand.COMPANY)
    val cli = HeadlessCliOptions.parse(args)
    if (cli.timed) {
        StartSteps.program = PROGRAM_NAME
        startStep("main started")
    }
    OwnProcesses.contain()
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
    if (cli.thumbnail != null) {
        HeadlessCli.runThumbnail(cli.thumbnail)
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
    prepareDesktopProcess(cli.offScreen, cli.timed)
    val parts = CompletableFuture.supplyAsync {
        val preferences = if (OffScreen.running) null else Preferences.shared()
        Ditto3dApplication(ServiceLoader.load(EditorExtension::class.java), preferences)
    }
    // Prepare AWT/Swing properties and show the dark splash BEFORE any GraphicsEnvironment or Toolkit call,
    // so sun.awt.noerasebackground=true, sun.awt.disableMixing=true, and SwingPainting.dark apply from frame 0.
    val card = showOpeningSplash(cli.timed)
    if (!cli.offScreen) HighRefreshClock.install()
    val pace = PointerPace.install()
    val motion = if (cli.offScreen || cli.timed) null else Motion(MotionInput())
    pace.suppressWheel = { motion?.input?.recentlyFlying == true }

    val app = parts.join()
    val program = app.program
    val appPreferences = if (OffScreen.running) null else Preferences(Product.home().resolve(program.id))
    val initialFile = cli.openFile?.toAbsolutePath()?.normalize()?.takeIf { Files.isRegularFile(it) }
    // Join before entering runApplication so HostSettings' Compose MutableStates exist before the initial snapshot.

    runApplication {
        val scope = rememberCoroutineScope()
        val state = remember {
            if (cli.timed) startStep("composition started")
            card.step(Ditto3dStrings.splashOpening())
            val home = SessionHome(appPreferences, null, null)
            app.documents(scope, SystemDialogs, home, systemHost, onQuit = { shutdownDesktopApp(::exitApplication) }).also { docs ->
                BugReports.source = BugSource(
                    app = Ditto3dBrand.PRODUCT_ID,
                    version = appVersion(),
                    name = PROGRAM_NAME,
                    project = { docs.front?.file?.text },
                )
                initialFile?.let { docs.open(it.filePath) }
            }
        }
        val icon = drawnIcon(Ditto3dBrand::logo)
        val titleBarIcon = drawnIcon(Ditto3dBrand::markOnly)
        CompositionLocalProvider(LocalAppIcon provides titleBarIcon, LocalMotion provides motion) {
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
                if (cli.timed) remember { startStep("window made") }
                Ditto3dTheme { LastCrashNotice(program.name) }
                LaunchedEffect(Unit) { finishStartupAfterFirstFrame(card, cli, motion, ::exitApplication) }
            }
        }
    }
    if (!cli.offScreen) Crashes.ended()
    exitProcess(0)
}

private suspend fun finishStartupAfterFirstFrame(card: OpeningCard, cli: HeadlessCliOptions, motion: Motion?, exit: () -> Unit) {
    withFrameNanos {}
    card.close()
    FirstPicture.drawn()
    if (cli.timed) {
        println("$PROGRAM_NAME window drawn: ${sinceStart()} ms")
        exit()
        return
    }
    motion?.let { HidMotion.start(it.input) }
    if (!cli.offScreen && !cli.timed) {
        Launcher.path?.let { launcher ->
            CompletableFuture.runAsync {
                runCatching { FileAssociations.ensure(Ditto3dAppFiles, Path.of(launcher), Product.home()) }
            }
        }
    }
    cli.quitAfterSeconds?.let { quitSeconds ->
        delay((quitSeconds * MILLIS_PER_SECOND).toLong().coerceAtLeast(1L))
        exit()
    }
}

private fun shutdownDesktopApp(exit: () -> Unit) {
    HidMotion.stop()
    if (!OffScreen.running) Crashes.ended()
    exit()
}

private fun prepareDesktopProcess(offScreen: Boolean, timed: Boolean) {
    AppUserModel.claim()
    Outside.forPerson = true
    if (!offScreen) {
        Crashes.install(Ditto3dBrand.PRODUCT_ID)
        Thread.currentThread().uncaughtExceptionHandler = Thread.UncaughtExceptionHandler { thread, failure ->
            Crashes.exception(thread, failure)
            thread.threadGroup?.uncaughtException(thread, failure) ?: failure.printStackTrace()
        }
    }
    if (offScreen) {
        System.setProperty("toolkit.offScreen", "true")
        OffScreen.install()
    }
    if (timed) startStep("main entered")
}

private fun showOpeningSplash(timed: Boolean): OpeningCard {
    InterfaceSetup.prepare()
    if (timed) startStep("interface set up")
    SwingUtilities.invokeAndWait {
        SwingPainting.dark()
        installDarkWindowBackgrounds()
    }
    val card = OpeningCard.show(
        Ditto3dStrings.appName(),
        { Ditto3dBrand.markOnly(SPLASH_LOGO_SIZE) },
        listOf(Ditto3dStrings.splashStarting(), Ditto3dStrings.splashOpening()),
        Preferences.shared().directory.resolve(OPENING_TIMINGS).takeUnless { OffScreen.running },
        Ditto3dBrand.openingLook,
    )
    if (timed) reportCardTiming()
    SwingUtilities.invokeAndWait(SwingPainting::tiled)
    FirstPicture.hold()
    return card
}

private fun installDarkWindowBackgrounds() {
    val mask = AWTEvent.CONTAINER_EVENT_MASK or AWTEvent.WINDOW_EVENT_MASK
    Toolkit.getDefaultToolkit().addAWTEventListener(
        { event ->
            when (event) {
                is ContainerEvent -> if (event.id == ContainerEvent.COMPONENT_ADDED) paintDarkTree(event.child)
                is WindowEvent -> if (event.id == WindowEvent.WINDOW_OPENED) paintDarkTree(event.window)
            }
        },
        mask,
    )
}

private fun paintDarkTree(component: Component?) {
    when (component) {
        is JFrame -> {
            component.background = SwingPainting.BEHIND
            component.rootPane?.background = SwingPainting.BEHIND
            component.contentPane?.background = SwingPainting.BEHIND
            component.contentPane?.components?.forEach(::paintDarkTree)
        }
        is Window -> {
            component.background = SwingPainting.BEHIND
            component.components.forEach(::paintDarkTree)
        }
        is Canvas -> component.background = SwingPainting.BEHIND
        is Container -> component.components.forEach(::paintDarkTree)
    }
}

private fun reportCardTiming() {
    println("$PROGRAM_NAME card asked for: ${sinceStart()} ms")
    LauncherSplash.launched?.let { launched ->
        val splash = LauncherSplash.shown?.let { Duration.between(launched, it).toMillis() }
        val cardAt = Duration.between(launched, Instant.now()).toMillis()
        println("$PROGRAM_NAME after launch: splash shown ${splash ?: "never"} ms, card asked for $cardAt ms")
    }
}

private fun startStep(step: String) = println("$PROGRAM_NAME step $step: ${sinceStart()} ms")

private fun sinceStart(): Long = ProcessAge.millis() ?: -1L

private fun appVersion(): String =
    Ditto3dBrand::class.java.`package`?.implementationVersion?.takeIf { it.isNotBlank() } ?: "dev"
