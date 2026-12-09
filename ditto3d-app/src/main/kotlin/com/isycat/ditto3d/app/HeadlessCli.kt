package com.isycat.ditto3d.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.ui.Alignment
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.isycat.ditto3d.core.BoundingBox
import com.isycat.ditto3d.core.OrbitCamera
import com.isycat.ditto3d.core.ShadingMode
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.editor.Ditto3dDocument
import com.isycat.ditto3d.editor.InspectorPanel
import com.isycat.ditto3d.editor.SceneHierarchyPanel
import com.isycat.ditto3d.editor.UvViewportPanel
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.kernel.DittoMeshNative
import com.isycat.ditto3d.kernel.DittoScene
import com.isycat.ditto3d.kernel.ZeroCopyRenderView
import com.isycat.ditto3d.viewport.PbrTextureSet
import com.isycat.ditto3d.viewport.RenderMeshInput
import com.isycat.ditto3d.viewport.ViewportRenderer
import com.isycat.editormodule.Log
import com.isycat.editormodule.extension.DocumentContext
import com.isycat.editormodule.extension.EditorDocument
import com.isycat.editormodule.extension.EditorExtension
import com.isycat.editormodule.extension.PanelPlace
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.jetbrains.skia.EncodedImageFormat
import toolkit.files.FilePath
import toolkit.ui.EditorTheme
import toolkit.ui.LocalColors
import toolkit.ui.LocalType
import java.io.File
import java.lang.foreign.ValueLayout
import java.nio.file.Files
import java.nio.file.Path
import java.util.ServiceLoader
import kotlin.math.max
import kotlin.math.min
import kotlin.reflect.KClass

data class HeadlessCliOptions(
    val smoke: Boolean = false,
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
            var smoke = false
            var openFile: Path? = null
            var captureFile: Path? = null
            var uiCaptureFile: Path? = null
            var width = DEFAULT_CAPTURE_W
            var height = DEFAULT_CAPTURE_H
            val forward = mutableListOf<String>()

            var i = 0
            while (i < args.size) {
                when (val arg = args[i]) {
                    "--smoke" -> smoke = true
                    "--open" -> {
                        i += 1
                        val value = requireArg(args, i, "--open requires a file path")
                        openFile = Path.of(value)
                        forward += value
                    }
                    "--capture" -> {
                        i += 1
                        captureFile = Path.of(requireArg(args, i, "--capture requires an output PNG path"))
                    }
                    "--ui-capture" -> {
                        i += 1
                        uiCaptureFile = Path.of(requireArg(args, i, "--ui-capture requires an output PNG path"))
                    }
                    "--width" -> {
                        i += 1
                        width = requireArg(args, i, "--width requires an integer").toInt()
                    }
                    "--height" -> {
                        i += 1
                        height = requireArg(args, i, "--height requires an integer").toInt()
                    }
                    else -> {
                        if (!arg.startsWith("--") && openFile == null) {
                            openFile = Path.of(arg)
                        }
                        forward += arg
                    }
                }
                i += 1
            }

            return HeadlessCliOptions(
                smoke = smoke,
                openFile = openFile,
                captureFile = captureFile,
                uiCaptureFile = uiCaptureFile,
                width = width,
                height = height,
                forwardArgs = forward.toTypedArray(),
            )
        }

        private fun requireArg(args: Array<String>, index: Int, message: String): String = requireNotNull(args.getOrNull(index)) { message }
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
    private const val UI_RENDER_WAIT_MS = 350L
    private const val NANOS_PER_MS = 1_000_000.0
    private const val OFFSET_Y = 4L
    private const val OFFSET_Z = 8L

    fun runSmoke(): String {
        val extensions = ServiceLoader.load(EditorExtension::class.java).toList()
        check(extensions.any { it.id == "com.isycat.ditto3d" }) {
            "Ditto3dExtension not registered in META-INF/services"
        }

        DittoScene.open().use { scene ->
            val cubeId = scene.primitives.createCube(2f)
            val rv = scene.views.syncRenderView(cubeId)
            val ov = scene.views.syncEditOverlay(cubeId)
            val renderer = ViewportRenderer()
            val pixels = renderer.render(
                targetWidth = SMOKE_W,
                targetHeight = SMOKE_H,
                camera = OrbitCamera(distance = SMOKE_CAMERA_DISTANCE),
                meshes = listOf(RenderMeshInput(cubeId, rv, ov, selected = true)),
                shading = ShadingMode.StudioPbr,
                showGrid = true,
                showWireframeOverlay = true,
            )
            check(pixels.size == SMOKE_W * SMOKE_H)
            return "DITTO3D SMOKE OK (abi=${scene.abiVersion()}, verts=${rv.vertexCount}, tris=${rv.triCount})"
        }
    }

    fun runCapture(options: HeadlessCliOptions): CaptureReport {
        val outPath = requireNotNull(options.captureFile) { "Missing --capture output path" }
        DittoScene.open().use { scene ->
            val loadStart = System.nanoTime()
            var textures = PbrTextureSet()
            val meshId = if (options.openFile != null) {
                val file = options.openFile.toAbsolutePath().normalize()
                require(Files.isRegularFile(file)) { "Input file does not exist: $file" }
                textures = PbrTextureSet.discoverBeside(file)
                val ext = file.fileName.toString().substringAfterLast('.', "")
                val bytes = Files.readAllBytes(file)
                val imported = scene.interchange.importBytes(ext, bytes)
                check(imported > 0L) { "Kernel returned invalid mesh id for $file" }
                imported
            } else {
                scene.primitives.createCube(2f)
            }
            val rv = scene.views.syncRenderView(meshId)
            val loadMs = (System.nanoTime() - loadStart) / NANOS_PER_MS

            val bounds = computeBounds(rv)
            val camera = OrbitCamera().frameBounds(bounds)

            val renderStart = System.nanoTime()
            val renderer = ViewportRenderer()
            renderer.render(
                targetWidth = options.width,
                targetHeight = options.height,
                camera = camera,
                meshes = listOf(RenderMeshInput(meshId, rv, selected = false, textures = textures)),
                shading = ShadingMode.StudioPbr,
                showGrid = true,
                showWireframeOverlay = false,
            )
            val outFile = outPath.toAbsolutePath().normalize().toFile()
            renderer.writePng(outFile)
            val renderMs = (System.nanoTime() - renderStart) / NANOS_PER_MS

            return CaptureReport(
                outputFile = outFile,
                vertexCount = rv.vertexCount,
                triangleCount = rv.triCount,
                loadMs = loadMs,
                renderMs = renderMs,
                textured = textures.hasAny,
            )
        }
    }

    fun runUiCapture(options: HeadlessCliOptions): File {
        val outPath = requireNotNull(options.uiCaptureFile) { "Missing --ui-capture output path" }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val stubCtx = HeadlessDocumentContext(scope)
        val initialFile = options.openFile?.toAbsolutePath()?.normalize()
        val doc = Ditto3dDocument(
            context = stubCtx,
            initialFile = FilePath.of(initialFile?.toString() ?: "Untitled.d3d"),
            isUntitled = initialFile == null,
        )
        try {
            runBlocking {
                if (initialFile != null) {
                    val bytes = Files.readAllBytes(initialFile)
                    val ext = initialFile.fileName.toString().substringAfterLast('.', "")
                    val stem = initialFile.fileName.toString().substringBeforeLast('.')
                    doc.loadBytesSync(ext, stem, bytes, sourcePath = initialFile)
                } else {
                    doc.loadInitialPrimitive("cube")
                }
                delay(UI_RENDER_WAIT_MS)
            }
            val place = object : PanelPlace {
                override val documents: DocumentContext = stubCtx
                override val front: EditorDocument = doc
            }
            val scene = ImageComposeScene(width = UI_W, height = UI_H, density = Density(1f)) {
                HeadlessEditorFrame(doc, place)
            }
            scene.render(0L)
            runBlocking { delay(UI_RENDER_WAIT_MS) }
            val image = scene.render(1_000_000L)
            val data = requireNotNull(image.encodeToData(EncodedImageFormat.PNG)) { "Failed to encode UI screenshot PNG" }
            val outFile = outPath.toAbsolutePath().normalize().toFile()
            outFile.parentFile?.mkdirs()
            outFile.writeBytes(data.bytes)
            scene.close()
            return outFile
        } finally {
            doc.close()
        }
    }

    private fun computeBounds(view: ZeroCopyRenderView): BoundingBox {
        if (view.vertexCount <= 0) return BoundingBox.UNIT
        var minX = Float.POSITIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var minZ = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        var maxZ = Float.NEGATIVE_INFINITY
        val stride = DittoMeshNative.MOONSHINE_VERTEX_BYTES
        val verts = view.moonshineVertices
        for (i in 0 until view.vertexCount) {
            val base = i.toLong() * stride
            val x = verts.get(ValueLayout.JAVA_FLOAT, base)
            val y = verts.get(ValueLayout.JAVA_FLOAT, base + OFFSET_Y)
            val z = verts.get(ValueLayout.JAVA_FLOAT, base + OFFSET_Z)
            minX = min(minX, x)
            minY = min(minY, y)
            minZ = min(minZ, z)
            maxX = max(maxX, x)
            maxY = max(maxY, y)
            maxZ = max(maxZ, z)
        }
        return BoundingBox(Vec3(minX, minY, minZ), Vec3(maxX, maxY, maxZ))
    }
}

@androidx.compose.runtime.Composable
private fun HeadlessEditorFrame(doc: Ditto3dDocument, place: PanelPlace) {
    val hierarchy = SceneHierarchyPanel()
    val inspector = InspectorPanel()
    val uvPanel = UvViewportPanel()

    EditorTheme {
        val colors = LocalColors.current
        val type = LocalType.current
        Column(Modifier.fillMaxSize().background(colors.window)) {
            Row(
                modifier = Modifier.fillMaxWidth().height(34.dp).background(colors.header)
                    .border(1.dp, colors.border).padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BasicText("${Ditto3dStrings.appName()}  —  ${doc.title}", style = type.heading.copy(color = colors.text))
            }
            Row(Modifier.weight(1f).fillMaxWidth()) {
                Column(Modifier.width(240.dp).fillMaxHeight().border(1.dp, colors.border)) {
                    Box(Modifier.fillMaxWidth().background(colors.header).padding(horizontal = 10.dp, vertical = 6.dp)) {
                        BasicText(hierarchy.title, style = type.label.copy(color = colors.textSecondary))
                    }
                    hierarchy.Content(place, Modifier.weight(1f).fillMaxWidth())
                }
                Column(Modifier.weight(1f).fillMaxHeight()) {
                    doc.Content(Modifier.weight(1f).fillMaxWidth())
                    Column(Modifier.height(210.dp).fillMaxWidth().border(1.dp, colors.border)) {
                        Box(Modifier.fillMaxWidth().background(colors.header).padding(horizontal = 10.dp, vertical = 5.dp)) {
                            BasicText(uvPanel.title, style = type.label.copy(color = colors.textSecondary))
                        }
                        uvPanel.Content(place, Modifier.weight(1f).fillMaxWidth())
                    }
                }
                Column(Modifier.width(290.dp).fillMaxHeight().border(1.dp, colors.border)) {
                    Box(Modifier.fillMaxWidth().background(colors.header).padding(horizontal = 10.dp, vertical = 6.dp)) {
                        BasicText(inspector.title, style = type.label.copy(color = colors.textSecondary))
                    }
                    inspector.Content(place, Modifier.weight(1f).fillMaxWidth())
                }
            }
        }
    }
}

private class HeadlessDocumentContext(override val scope: CoroutineScope) : DocumentContext {
    override val log: Log = Log()
    private val sharedValues = mutableMapOf<KClass<*>, Any>()

    override fun show(document: EditorDocument) = Unit

    override fun close(document: EditorDocument) = Unit

    override fun <T : Any> shared(type: KClass<T>, make: () -> T): T {
        val existing = sharedValues[type]
        if (existing != null) return type.java.cast(existing)
        return make().also { sharedValues[type] = it }
    }
}
