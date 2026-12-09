package com.isycat.ditto3d.app

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import androidx.compose.ui.window.WindowState
import com.isycat.ditto3d.core.BoundingBox
import com.isycat.ditto3d.core.OrbitCamera
import com.isycat.ditto3d.core.ShadingMode
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.editor.Ditto3dDocument
import com.isycat.ditto3d.kernel.DittoScene
import com.isycat.ditto3d.viewport.Ditto3dTheme
import com.isycat.ditto3d.viewport.PbrTextureSet
import com.isycat.ditto3d.viewport.RenderMeshInput
import com.isycat.ditto3d.viewport.ViewportRenderer
import com.isycat.editormodule.Command
import com.isycat.editormodule.Log
import com.isycat.editormodule.extension.EditorExtension
import com.isycat.editormodule.frame.HostScreen
import com.isycat.editormodule.frame.SystemDialogs
import com.isycat.editormodule.host.HostDocuments
import com.isycat.editormodule.host.HostExtensions
import com.isycat.editormodule.host.HostSettings
import com.isycat.editormodule.host.systemHost
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.swing.Swing
import org.jetbrains.skia.EncodedImageFormat
import toolkit.files.filePath
import toolkit.ui.EditorTheme
import toolkit.ui.LocalAppIcon
import toolkit.ui.drawnIcon
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.util.ServiceLoader
import javax.swing.SwingUtilities

data class HeadlessCliOptions(
    val smoke: Boolean = false,
    val offScreen: Boolean = false,
    val newScene: Boolean = false,
    val quitAfterSeconds: Double? = null,
    val writeSplashDir: Path? = null,
    val openFile: Path? = null,
    val captureFile: Path? = null,
    val uiCaptureFile: Path? = null,
    val width: Int = DEFAULT_CAPTURE_W,
    val height: Int = DEFAULT_CAPTURE_H,
    val forwardArgs: Array<String> = emptyArray(),
) {
    companion object {
        const val DEFAULT_CAPTURE_W: Int = 1280
        const val DEFAULT_CAPTURE_H: Int = 720

        fun parse(args: Array<String>): HeadlessCliOptions {
            val builder = OptionsBuilder()
            var i = 0
            while (i < args.size) {
                i += builder.consume(args, i)
            }
            return builder.build()
        }
    }
}

private class OptionsBuilder {
    private var smoke = false
    private var offScreen = false
    private var newScene = false
    private var quitAfterSeconds: Double? = null
    private var writeSplashDir: Path? = null
    private var openFile: Path? = null
    private var captureFile: Path? = null
    private var uiCaptureFile: Path? = null
    private var width = HeadlessCliOptions.DEFAULT_CAPTURE_W
    private var height = HeadlessCliOptions.DEFAULT_CAPTURE_H
    private val forward = mutableListOf<String>()

    fun consume(args: Array<String>, index: Int): Int {
        val arg = args[index]
        return when (arg) {
            "--smoke" -> 1.also { smoke = true }
            "--new-scene" -> 1.also { newScene = true }
            "--off-screen" -> 1.also {
                offScreen = true
                forward += arg
            }
            "--quit-after" -> 2.also {
                val value = requireArg(args, index + 1, "--quit-after requires seconds")
                quitAfterSeconds = value.toDouble()
                forward += arg
                forward += value
            }
            "--write-splash" -> 2.also {
                writeSplashDir = Path.of(requireArg(args, index + 1, "--write-splash requires a directory"))
            }
            "--open" -> 2.also {
                val value = requireArg(args, index + 1, "--open requires a file path")
                openFile = Path.of(value)
                forward += value
            }
            "--capture" -> 2.also {
                captureFile = Path.of(requireArg(args, index + 1, "--capture requires an output PNG path"))
            }
            "--ui-capture" -> 2.also {
                uiCaptureFile = Path.of(requireArg(args, index + 1, "--ui-capture requires an output PNG path"))
            }
            "--width" -> 2.also {
                width = requireArg(args, index + 1, "--width requires an integer").toInt()
            }
            "--height" -> 2.also {
                height = requireArg(args, index + 1, "--height requires an integer").toInt()
            }
            else -> 1.also { consumePositional(arg) }
        }
    }

    private fun consumePositional(arg: String) {
        if (!arg.startsWith("-") && openFile == null) {
            val candidate = runCatching { Path.of(arg) }.getOrNull()
            if (candidate != null && Files.isRegularFile(candidate)) {
                openFile = candidate
            }
        }
        forward += arg
    }

    fun build(): HeadlessCliOptions = HeadlessCliOptions(
        smoke = smoke,
        offScreen = offScreen,
        newScene = newScene,
        quitAfterSeconds = quitAfterSeconds,
        writeSplashDir = writeSplashDir,
        openFile = openFile,
        captureFile = captureFile,
        uiCaptureFile = uiCaptureFile,
        width = width,
        height = height,
        forwardArgs = forward.toTypedArray(),
    )

    private fun requireArg(args: Array<String>, index: Int, message: String): String = requireNotNull(args.getOrNull(index)) { message }
}

data class CaptureReport(
    val outputFile: File,
    val vertexCount: Int,
    val triangleCount: Int,
    val loadMs: Double,
    val renderMs: Double,
    val textured: Boolean,
)

/**
 * Headless CLI runner for `--smoke`, `--capture`, and `--ui-capture` without opening OS windows
 * or mutating user settings.
 */
object HeadlessCli {
    private const val SMOKE_W = 320
    private const val SMOKE_H = 240
    private const val SMOKE_CAMERA_DISTANCE = 4.5f
    private const val UI_W = 1440
    private const val UI_H = 900
    private const val FRAME_NANOS = 16_666_667L
    private const val FRAME_SLEEP_MS = 16L
    private const val WARMUP_FRAMES = 25
    private const val MAX_LOAD_WAIT_MS = 15_000L
    private const val SETTLE_FRAMES = 8
    private const val NANOS_PER_MS = 1_000_000.0

    fun runSmoke(): String {
        val extensions = ServiceLoader.load(EditorExtension::class.java).toList()
        check(extensions.any { it.id == "com.isycat.ditto3d" }) {
            "Ditto3dExtension not registered in META-INF/services"
        }

        DittoScene.open().use { scene ->
            val cubeId = scene.primitives.createCube(2f)
            val srv = scene.surface.syncSurfaceRenderView(cubeId)
            val rv = scene.views.syncRenderView(cubeId)
            val ov = scene.views.syncEditOverlay(cubeId)
            val renderer = ViewportRenderer()
            val pixels = renderer.render(
                targetWidth = SMOKE_W,
                targetHeight = SMOKE_H,
                camera = OrbitCamera(distance = SMOKE_CAMERA_DISTANCE),
                meshes = listOf(RenderMeshInput(cubeId, srv, ov, rv, selected = true)),
                shading = ShadingMode.StudioPbr,
                showGrid = true,
                showWireframeOverlay = true,
            )
            check(pixels.size == SMOKE_W * SMOKE_H)
            return "DITTO3D SMOKE OK (abi=${scene.abiVersion()}, verts=${srv.vertexCount}, tris=${srv.triCount})"
        }
    }

    fun runCapture(options: HeadlessCliOptions): CaptureReport {
        val outPath = requireNotNull(options.captureFile) { "Missing --capture output path" }
        DittoScene.open().use { scene ->
            val loadStart = System.nanoTime()
            var slotTextures: List<PbrTextureSet> = emptyList()
            val meshId = if (options.openFile != null) {
                val file = options.openFile.toAbsolutePath().normalize()
                require(Files.isRegularFile(file)) { "Input file does not exist: $file" }
                val ext = file.fileName.toString().substringAfterLast('.', "")
                val bytes = Files.readAllBytes(file)
                val imported = scene.interchange.importBytes(ext, bytes)
                check(imported > 0L) { "Kernel returned invalid mesh id for $file (${scene.surface.lastError()})" }
                val matNames = scene.surface.materialNames(imported)
                slotTextures = PbrTextureSet.discoverMaterialSlots(file, matNames)
                imported
            } else {
                scene.primitives.createCube(2f)
            }
            val srv = scene.surface.syncSurfaceRenderView(meshId)
            val loadMs = (System.nanoTime() - loadStart) / NANOS_PER_MS

            val bounds = if (srv.vertexCount > 0) {
                BoundingBox(
                    Vec3(srv.boundsMin[0], srv.boundsMin[1], srv.boundsMin[2]),
                    Vec3(srv.boundsMax[0], srv.boundsMax[1], srv.boundsMax[2]),
                )
            } else {
                BoundingBox.UNIT
            }
            val camera = OrbitCamera().frameBounds(bounds)

            val renderStart = System.nanoTime()
            val renderer = ViewportRenderer()
            renderer.render(
                targetWidth = options.width,
                targetHeight = options.height,
                camera = camera,
                meshes = listOf(RenderMeshInput(meshId, srv, selected = false, materialTextures = slotTextures)),
                shading = ShadingMode.StudioPbr,
                showGrid = true,
                showWireframeOverlay = false,
            )
            val outFile = outPath.toAbsolutePath().normalize().toFile()
            renderer.writePng(outFile)
            val renderMs = (System.nanoTime() - renderStart) / NANOS_PER_MS

            return CaptureReport(
                outputFile = outFile,
                vertexCount = srv.vertexCount,
                triangleCount = srv.triCount,
                loadMs = loadMs,
                renderMs = renderMs,
                textured = slotTextures.any { it.hasAny },
            )
        }
    }

    /**
     * Renders the real `HostScreen` shell (titlebar, tabs, docked panels, Start Page or opened document)
     * off-screen into a PNG file for automated visual verification.
     */
    fun runUiCapture(options: HeadlessCliOptions): File {
        val outPath = requireNotNull(options.uiCaptureFile) { "Missing --ui-capture output path" }
        val program = buildDitto3dProgram()
        val documents = createCaptureDocuments(program, options.openFile, options.newScene)
        val scene = createCaptureScene(documents, program)
        try {
            val image = renderCaptureFrames(scene, documents, expectDocument = options.openFile != null || options.newScene)
            val data = requireNotNull(image.encodeToData(EncodedImageFormat.PNG)) {
                "Failed to encode HostScreen UI capture PNG"
            }
            val outFile = outPath.toAbsolutePath().normalize().toFile()
            outFile.parentFile?.mkdirs()
            outFile.writeBytes(data.bytes)
            return outFile
        } finally {
            SwingUtilities.invokeAndWait {
                scene.close()
                documents.documentContext.close()
            }
        }
    }

    private fun createCaptureDocuments(
        program: com.isycat.editormodule.host.EditorProgram,
        openFile: Path?,
        newScene: Boolean,
    ): HostDocuments {
        val extensions = HostExtensions.of(ServiceLoader.load(EditorExtension::class.java).toList())
        val settings = HostSettings(null, Command.STANDARD + Command.LEFT_PANELS, program.keyScopes, program.mainView)
        val initialFile = openFile?.toAbsolutePath()?.normalize()
        var docsRef: HostDocuments? = null
        SwingUtilities.invokeAndWait {
            val docs = HostDocuments(
                program.name,
                extensions,
                Log(),
                SystemDialogs,
                CoroutineScope(Dispatchers.Swing),
                null,
                settings,
                onQuit = {},
                platform = systemHost,
                newMakesDocument = true,
            )
            when {
                initialFile != null -> {
                    require(Files.isRegularFile(initialFile)) { "Input file does not exist: $initialFile" }
                    docs.open(initialFile.filePath)
                }
                newScene -> docs.newDocument()
            }
            docsRef = docs
        }
        return requireNotNull(docsRef)
    }

    private fun createCaptureScene(documents: HostDocuments, program: com.isycat.editormodule.host.EditorProgram): ImageComposeScene {
        var sceneRef: ImageComposeScene? = null
        SwingUtilities.invokeAndWait {
            sceneRef = ImageComposeScene(UI_W, UI_H, Density(1f), Dispatchers.Swing) {
                val icon = drawnIcon(Ditto3dBrand::logo)
                CompositionLocalProvider(LocalAppIcon provides icon) {
                    EditorTheme {
                        Ditto3dTheme {
                            HostScreen(documents, program, null, WindowState(), onSearch = {})
                        }
                    }
                }
            }
        }
        return requireNotNull(sceneRef)
    }

    private fun renderCaptureFrames(
        scene: ImageComposeScene,
        documents: HostDocuments,
        expectDocument: Boolean,
    ): org.jetbrains.skia.Image {
        var frame = 0L
        var latest: org.jetbrains.skia.Image? = null
        fun stepFrame() {
            Thread.sleep(FRAME_SLEEP_MS)
            SwingUtilities.invokeAndWait { latest = scene.render(frame++ * FRAME_NANOS) }
        }
        repeat(WARMUP_FRAMES) { stepFrame() }
        if (expectDocument) {
            val deadline = System.currentTimeMillis() + MAX_LOAD_WAIT_MS
            while (System.currentTimeMillis() < deadline) {
                stepFrame()
                val doc = documents.front as? Ditto3dDocument
                if (doc != null && doc.frameBitmap != null && doc.uvBitmap != null) break
            }
            repeat(SETTLE_FRAMES) { stepFrame() }
        }
        return requireNotNull(latest)
    }
}
