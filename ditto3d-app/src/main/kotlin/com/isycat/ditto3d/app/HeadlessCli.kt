package com.isycat.ditto3d.app

import com.isycat.ditto3d.core.BoundingBox
import com.isycat.ditto3d.core.OrbitCamera
import com.isycat.ditto3d.core.ShadingMode
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.kernel.DittoMeshNative
import com.isycat.ditto3d.kernel.DittoScene
import com.isycat.ditto3d.kernel.ZeroCopyRenderView
import com.isycat.ditto3d.viewport.RenderMeshInput
import com.isycat.ditto3d.viewport.ViewportRenderer
import com.isycat.editormodule.extension.EditorExtension
import java.io.File
import java.lang.foreign.ValueLayout
import java.nio.file.Files
import java.nio.file.Path
import java.util.ServiceLoader
import kotlin.math.max
import kotlin.math.min

data class HeadlessCliOptions(
    val smoke: Boolean = false,
    val openFile: Path? = null,
    val captureFile: Path? = null,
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
                width = width,
                height = height,
                forwardArgs = forward.toTypedArray(),
            )
        }

        private fun requireArg(args: Array<String>, index: Int, message: String): String = requireNotNull(args.getOrNull(index)) { message }
    }
}

data class CaptureReport(val outputFile: File, val vertexCount: Int, val triangleCount: Int, val loadMs: Double, val renderMs: Double)

/**
 * Headless CLI runner for `--smoke` and `--capture` without opening OS windows or mutating user settings.
 */
object HeadlessCli {
    private const val SMOKE_W = 320
    private const val SMOKE_H = 240
    private const val SMOKE_CAMERA_DISTANCE = 4.5f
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
            val meshId = if (options.openFile != null) {
                val file = options.openFile.toAbsolutePath().normalize()
                require(Files.isRegularFile(file)) { "Input file does not exist: $file" }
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
                meshes = listOf(RenderMeshInput(meshId, rv, selected = false)),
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
            )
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
