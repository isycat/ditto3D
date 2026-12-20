package com.isycat.ditto3d.app

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import androidx.compose.ui.window.WindowState
import com.isycat.ditto3d.core.BoundingBox
import com.isycat.ditto3d.core.GizmoMode
import com.isycat.ditto3d.core.MacroMode
import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.core.OrbitCamera
import com.isycat.ditto3d.core.ShadingMode
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.editor.Ditto3dDocument
import com.isycat.ditto3d.editor.Ditto3dHostHooks
import com.isycat.ditto3d.editor.runPaintDemoStroke
import com.isycat.ditto3d.editor.runSculptDemoSync
import com.isycat.ditto3d.kernel.DittoScene
import com.isycat.ditto3d.viewport.Ditto3dTheme
import com.isycat.ditto3d.viewport.PbrTextureSet
import com.isycat.ditto3d.viewport.RenderMeshInput
import com.isycat.ditto3d.viewport.ViewportRenderer
import com.isycat.ditto3d.viewport.discoverMaterialSlots
import com.isycat.dittomat.DittoMatData
import com.isycat.dittomat.DittoMatDocument
import com.isycat.dittomat.DittoMatEvaluator
import com.isycat.dittomat.DittoMatHostHooks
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
import toolkit.files.FilePath
import toolkit.files.filePath
import toolkit.shell.FileOpener
import toolkit.shell.FileType
import toolkit.shell.ThumbnailCache
import toolkit.ui.EditorTheme
import toolkit.ui.LocalAppIcon
import toolkit.ui.drawnIcon
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.util.ServiceLoader
import javax.swing.SwingUtilities

data class ThumbnailRequest(val input: Path, val output: Path, val size: Int = DEFAULT_THUMB_SIZE) {
    companion object {
        const val DEFAULT_THUMB_SIZE: Int = 256
    }
}

data class HeadlessCliOptions(
    val smoke: Boolean = false,
    val offScreen: Boolean = false,
    val timed: Boolean = false,
    val newScene: Boolean = false,
    val openMaterial: Boolean = false,
    val sculptDemo: Boolean = false,
    val mode: String? = null,
    val quitAfterSeconds: Double? = null,
    val writeSplashDir: Path? = null,
    val openFile: Path? = null,
    val captureFile: Path? = null,
    val uiCaptureFile: Path? = null,
    val thumbnail: ThumbnailRequest? = null,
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
    private var timed = false
    private var newScene = false
    private var openMaterial = false
    private var sculptDemo = false
    private var mode: String? = null
    private var quitAfterSeconds: Double? = null
    private var writeSplashDir: Path? = null
    private var openFile: Path? = null
    private var captureFile: Path? = null
    private var uiCaptureFile: Path? = null
    private var thumbnail: ThumbnailRequest? = null
    private var width = HeadlessCliOptions.DEFAULT_CAPTURE_W
    private var height = HeadlessCliOptions.DEFAULT_CAPTURE_H
    private val forward = mutableListOf<String>()

    fun consume(args: Array<String>, index: Int): Int {
        val arg = args[index]
        if (consumeFlag(arg)) return 1
        return consumeValueOption(args, index, arg)
    }

    private fun consumeFlag(arg: String): Boolean = when (arg) {
        "--smoke" -> true.also { smoke = true }
        "--new-scene" -> true.also { newScene = true }
        "--open-mat", "--open-material" -> true.also { openMaterial = true }
        "--sculpt-demo" -> true.also { sculptDemo = true }
        "--off-screen" -> true.also {
            offScreen = true
            forward += arg
        }
        "--timed" -> true.also {
            timed = true
            forward += arg
        }
        else -> false
    }

    private fun consumeValueOption(args: Array<String>, index: Int, arg: String): Int {
        val eqIdx = arg.indexOf('=')
        if (eqIdx > 0 && arg.startsWith("--")) {
            val key = arg.substring(0, eqIdx)
            val value = arg.substring(eqIdx + 1)
            if (applyKeyValue(key, value)) return 1
        }
        return when (arg) {
            "--mode" -> 2.also { mode = requireArg(args, index + 1, "--mode requires a mode name") }
            "--quit-after" -> 2.also {
                val value = requireArg(args, index + 1, "--quit-after requires seconds")
                quitAfterSeconds = value.toDouble()
                forward += arg
                forward += value
            }
            "--write-splash" -> 2.also { writeSplashDir = Path.of(requireArg(args, index + 1, "--write-splash requires a directory")) }
            "--open" -> 2.also {
                val value = requireArg(args, index + 1, "--open requires a file path")
                openFile = Path.of(value)
                forward += value
            }
            "--capture" -> 2.also { captureFile = Path.of(requireArg(args, index + 1, "--capture requires an output PNG path")) }
            "--ui-capture" -> 2.also { uiCaptureFile = Path.of(requireArg(args, index + 1, "--ui-capture requires an output PNG path")) }
            "--thumbnail" -> consumeThumbnailOption(args, index)
            "--width" -> 2.also { width = requireArg(args, index + 1, "--width requires an integer").toInt() }
            "--height" -> 2.also { height = requireArg(args, index + 1, "--height requires an integer").toInt() }
            else -> 1.also { consumePositional(arg) }
        }
    }

    private fun consumeThumbnailOption(args: Array<String>, index: Int): Int {
        val input = Path.of(requireArg(args, index + 1, "--thumbnail requires <input> <output.png> [size]"))
        val output = Path.of(requireArg(args, index + 2, "--thumbnail requires <input> <output.png> [size]"))
        val parsedSize = args.getOrNull(index + THUMBNAIL_SIZE_ARG_OFFSET)?.toIntOrNull()
        thumbnail = ThumbnailRequest(input, output, parsedSize ?: ThumbnailRequest.DEFAULT_THUMB_SIZE)
        return if (parsedSize != null) THUMBNAIL_ARGS_WITH_SIZE else THUMBNAIL_ARGS_WITHOUT_SIZE
    }

    private fun applyKeyValue(key: String, value: String): Boolean = when (key) {
        "--mode" -> true.also { mode = value }
        "--quit-after" -> true.also {
            quitAfterSeconds = value.toDouble()
            forward += key
            forward += value
        }
        "--write-splash" -> true.also { writeSplashDir = Path.of(value) }
        "--open" -> true.also {
            openFile = Path.of(value)
            forward += value
        }
        "--capture" -> true.also { captureFile = Path.of(value) }
        "--ui-capture" -> true.also { uiCaptureFile = Path.of(value) }
        "--width" -> true.also { width = value.toInt() }
        "--height" -> true.also { height = value.toInt() }
        else -> false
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
        timed = timed,
        newScene = newScene,
        openMaterial = openMaterial,
        sculptDemo = sculptDemo,
        mode = mode,
        quitAfterSeconds = quitAfterSeconds,
        writeSplashDir = writeSplashDir,
        openFile = openFile,
        captureFile = captureFile,
        uiCaptureFile = uiCaptureFile,
        thumbnail = thumbnail,
        width = width,
        height = height,
        forwardArgs = forward.toTypedArray(),
    )

    private fun requireArg(args: Array<String>, index: Int, message: String): String = requireNotNull(args.getOrNull(index)) { message }

    private companion object {
        const val THUMBNAIL_SIZE_ARG_OFFSET = 3
        const val THUMBNAIL_ARGS_WITHOUT_SIZE = 3
        const val THUMBNAIL_ARGS_WITH_SIZE = 4
    }
}

data class CaptureReport(
    val outputFile: File,
    val vertexCount: Int,
    val triangleCount: Int,
    val loadMs: Double,
    val renderMs: Double,
    val textured: Boolean,
)

object HeadlessCli {
    private const val SMOKE_W = 320
    private const val SMOKE_H = 240
    private const val SMOKE_CAMERA_DISTANCE = 4.5f
    private const val UI_W = 1440
    private const val UI_H = 900
    private const val FRAME_NANOS = 16_666_667L
    private const val FRAME_SLEEP_MS = 16L
    private const val WARMUP_FRAMES = 24
    private const val MAX_LOAD_WAIT_MS = 15_000L
    private const val SETTLE_FRAMES = 8
    private const val NANOS_PER_MS = 1_000_000.0
    private const val MIN_THUMB_SIZE = 64
    private const val MAX_THUMB_SIZE = 512
    private const val SHADER_BALL_DISTANCE = 3.0f
    private const val SHADER_BALL_SUBDIVISIONS = 3

    fun runThumbnail(request: ThumbnailRequest): File {
        val file = request.input.toAbsolutePath().normalize()
        require(Files.isRegularFile(file)) { "Input file does not exist: $file" }
        val px = request.size.coerceIn(MIN_THUMB_SIZE, MAX_THUMB_SIZE)
        val ext = file.fileName.toString().substringAfterLast('.', "").lowercase()
        val outFile = request.output.toAbsolutePath().normalize().toFile()
        DittoScene.open().use { scene ->
            val (meshId, textures, camera) = if (ext == "dittomat") {
                val data = DittoMatData.fromJson(Files.readString(file))
                val mat = DittoMatEvaluator.evaluate(data, size = px)
                val sphereId = scene.primitives.createIcosphere(1f, SHADER_BALL_SUBDIVISIONS)
                Triple(sphereId, listOf(mat), OrbitCamera(distance = SHADER_BALL_DISTANCE))
            } else {
                val bytes = Files.readAllBytes(file)
                val imported = scene.interchange.importBytes(ext, bytes)
                check(imported > 0L) { "Kernel returned invalid mesh id for $file (${scene.surface.lastError()})" }
                val matNames = scene.surface.materialNames(imported)
                val slotTextures = PbrTextureSet.discoverMaterialSlots(file, matNames)
                val srv = scene.surface.syncSurfaceRenderView(imported)
                val bounds = if (srv.vertexCount > 0) {
                    BoundingBox(
                        Vec3(srv.boundsMin[0], srv.boundsMin[1], srv.boundsMin[2]),
                        Vec3(srv.boundsMax[0], srv.boundsMax[1], srv.boundsMax[2]),
                    )
                } else {
                    BoundingBox.UNIT
                }
                Triple(imported, slotTextures, OrbitCamera().frameBounds(bounds))
            }
            val srv = scene.surface.syncSurfaceRenderView(meshId)
            val renderer = ViewportRenderer()
            renderer.render(
                targetWidth = px,
                targetHeight = px,
                camera = camera,
                meshes = listOf(RenderMeshInput(meshId, srv, selected = false, materialTextures = textures)),
                shading = ShadingMode.StudioPbr,
                showGrid = false,
                showWireframeOverlay = false,
            )
            renderer.writePng(outFile)
            runCatching { ThumbnailCache.put(file, outFile.readBytes()) }
            return outFile
        }
    }

    fun runSmoke(): String {
        val extensions = ditto3dEditors(ServiceLoader.load(EditorExtension::class.java))
        check(extensions.any { it.id == "com.isycat.ditto3d" }) {
            "Ditto3dExtension not registered in META-INF/services"
        }
        check(extensions.any { it.id == "com.isycat.dittomat" }) {
            "DittoMatExtension not registered in META-INF/services"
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

    fun runUiCapture(options: HeadlessCliOptions): File {
        val outPath = requireNotNull(options.uiCaptureFile) { "Missing --ui-capture output path" }
        val program = buildDitto3dProgram()
        val documents = createCaptureDocuments(program, options)
        val scene = createCaptureScene(documents, program)
        try {
            val expectDoc = options.openFile != null || options.newScene || options.openMaterial || options.sculptDemo
            val image = renderCaptureFrames(scene, documents, expectDocument = expectDoc, requestedMode = options.mode)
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

    private fun createCaptureDocuments(program: com.isycat.editormodule.host.EditorProgram, options: HeadlessCliOptions): HostDocuments {
        val extensions = HostExtensions.of(ditto3dEditors(ServiceLoader.load(EditorExtension::class.java)))
        val settings = HostSettings(null, Command.STANDARD + Command.LEFT_PANELS, program.keyScopes, program.mainView)
        val initialFile = options.openFile?.toAbsolutePath()?.normalize()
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
            Ditto3dHostHooks.onNewScene = { docs.newDocument() }
            DittoMatHostHooks.onOpenDocument = { matDoc -> docs.show(matDoc) }
            when {
                options.openMaterial -> {
                    val matDoc = DittoMatDocument(
                        context = docs.documentContext,
                        initialFile = FilePath.of("Brushed_Copper.dittomat"),
                        isUntitled = true,
                        initialData = DittoMatData.defaultPresets().first { it.name == "Brushed Copper" },
                    )
                    docs.show(matDoc)
                }
                initialFile != null -> {
                    require(Files.isRegularFile(initialFile)) { "Input file does not exist: $initialFile" }
                    docs.open(initialFile.filePath)
                }
                options.sculptDemo -> {
                    val doc = Ditto3dDocument.createEmpty(docs.documentContext, titleOverride = "Sculpting Studio")
                    docs.show(doc)
                    doc.runSculptDemoSync()
                }
                options.newScene -> docs.newDocument()
            }
            docsRef = docs
        }
        return requireNotNull(docsRef)
    }

    private fun applyRequestedMode(doc: Ditto3dDocument, mode: String) {
        when (mode.lowercase()) {
            "uv" -> doc.studio.setMacroMode(MacroMode.Uv)
            "nodes" -> doc.studio.setMacroMode(MacroMode.Nodes)
            "rig" -> doc.studio.setMacroMode(MacroMode.Rig)
            "sculpt" -> doc.studio.setToolMode(ModelToolMode.Sculpt)
            "paint" -> doc.studio.setToolMode(ModelToolMode.Paint)
            "paint-stroke" -> doc.runPaintDemoStroke()
            "move" -> doc.view.setGizmoMode(GizmoMode.Move)
            "edit-face" -> {
                doc.view.setEditContext(com.isycat.ditto3d.core.EditContext.Face)
                doc.view.setGizmoMode(GizmoMode.Move)
            }
        }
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
        requestedMode: String? = null,
    ): org.jetbrains.skia.Image {
        var frame = 0L
        var latest: org.jetbrains.skia.Image? = null
        var modeApplied = requestedMode == null
        fun stepFrame() {
            Thread.sleep(FRAME_SLEEP_MS)
            SwingUtilities.invokeAndWait {
                if (!modeApplied) {
                    val active3d = documents.front as? Ditto3dDocument
                    if (active3d != null && active3d.state.order.isNotEmpty()) {
                        applyRequestedMode(active3d, requireNotNull(requestedMode))
                        modeApplied = true
                    }
                }
                latest = scene.render(frame++ * FRAME_NANOS)
            }
        }
        repeat(WARMUP_FRAMES) { stepFrame() }
        if (expectDocument) {
            val deadline = System.currentTimeMillis() + MAX_LOAD_WAIT_MS
            while (System.currentTimeMillis() < deadline) {
                stepFrame()
                val ready = modeApplied && when (val front = documents.front) {
                    is Ditto3dDocument ->
                        front.hasRenderedFrame &&
                            (front.state.macroMode != MacroMode.Uv || front.uvOverlaySnapshot != null)
                    is DittoMatDocument -> front.hasRenderedFrame
                    else -> false
                }
                if (ready) break
            }
            repeat(SETTLE_FRAMES) { stepFrame() }
        }
        return requireNotNull(latest)
    }
}
