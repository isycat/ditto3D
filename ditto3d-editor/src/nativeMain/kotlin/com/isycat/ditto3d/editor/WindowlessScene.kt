@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.ditto3d.editor

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.unit.IntSize
import com.isycat.ditto3d.core.OrbitCamera
import com.isycat.ditto3d.core.ShadingMode
import com.isycat.ditto3d.core.ViewPreset
import com.isycat.ditto3d.core.isEffectivelyVisible
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.kernel.GlbTextureFormat
import com.isycat.ditto3d.viewport.NativeViewportOverlays
import com.isycat.editormodule.Command
import com.isycat.editormodule.Log
import com.isycat.editormodule.host.HostDialogs
import com.isycat.editormodule.host.HostDocuments
import com.isycat.editormodule.host.HostExtensions
import com.isycat.editormodule.host.HostSettings
import com.isycat.editormodule.host.systemHost
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import toolkit.files.FileKind
import toolkit.files.FilePath

private const val PROJECT = "ditto3d"

/** A file that is open without a window, to be written as another one or to be drawn. It opens and saves as it does in the editor. */
class WindowlessScene private constructor(private val doc: Ditto3dDocument) {
    private val meshes get() = doc.state.order.mapNotNull { doc.state.objectById(it) }.filter { it.isMesh }

    /** Writes the whole scene as a project, or one object in the format of another program. [objectName] says which of several. */
    suspend fun save(file: FilePath, objectName: String? = null, glbTextures: GlbTextureFormat = GlbTextureFormat.Webp) {
        val extension = file.extension.lowercase()
        if (extension == PROJECT) {
            checkNotNull(doc.content()) { Ditto3dStrings.importNoMesh(doc.file.name) }.write(doc.context.files, file)
            return
        }
        val format = checkNotNull(EXPORT_FORMATS.firstOrNull { it.fileExtension() == extension }) {
            Ditto3dStrings.commandCannotWrite(file.name, WRITES.joinToString())
        }
        doc.writeExport(chosenMesh(objectName), ExportDialogState(format, glbTextures = glbTextures), file)
    }

    private fun chosenMesh(name: String?): Long {
        val all = meshes
        check(all.isNotEmpty()) { Ditto3dStrings.importNoMesh(doc.file.name) }
        val fitting = if (name == null) all else all.filter { it.name == name }
        val names = all.joinToString { it.name }
        check(fitting.isNotEmpty()) { Ditto3dStrings.commandNoSuchObject(name.orEmpty(), names) }
        return checkNotNull(fitting.singleOrNull()) { Ditto3dStrings.commandWhichObject(names) }.id
    }

    /** The visible objects with their paint as a PNG, seen from [view]. */
    suspend fun picture(size: IntSize, view: ViewPreset): ByteArray {
        val visible = meshes.filter { doc.state.isEffectivelyVisible(it.id) }
        val bounds = checkNotNull(unionImportedBounds(visible.map { it.bounds })) { Ditto3dStrings.importNoMesh(doc.file.name) }
        val framed = doc.camera.snapTo(view).frameBounds(bounds)
        // The camera fits the height of a picture, so one that is narrower is seen from further away.
        val camera = if (size.width < size.height) framed.zoom(size.height.toFloat() / size.width) else framed
        return checkNotNull(draw(size, camera)) { Ditto3dStrings.commandNoPicture() }
    }

    /** Without the grid, the selection and the other marks of the view. */
    private suspend fun draw(size: IntSize, camera: OrbitCamera): ByteArray? {
        val shown = doc.renderRequest(doc.state, inSubEdit = false)
        val picture = shown.copy(
            width = size.width,
            height = size.height,
            camera = camera,
            meshes = shown.meshes.map { it.copy(selected = false, opacity = 1f) },
            style = shown.style.copy(
                shading = ShadingMode.StudioPbr,
                showGrid = false,
                gridSpots = null,
                showBackground = false,
            ),
            sceneOverlays = NativeViewportOverlays(),
        )
        return doc.actor.runOnKernel { scene -> doc.platform.viewport.render(scene, picture, asyncReadback = false)?.toPng() }
    }

    companion object {
        /** The extensions of the files that [save] writes. */
        val WRITES: List<String> = listOf(PROJECT) + EXPORT_FORMATS.map { it.fileExtension() }

        /** Opens [file], which is absolute, for as long as [action] takes. */
        suspend fun <T> use(file: FilePath, action: suspend (WindowlessScene) -> T): T {
            val type = Ditto3dDocumentType()
            val reads = type.extensions + type.imports
            check(systemHost.files.kind(file) == FileKind.FILE) { Ditto3dStrings.commandNotFound(file.text) }
            check(file.extension.lowercase() in reads) { Ditto3dStrings.commandCannotRead(file.name, reads.joinToString()) }
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
            val settings = HostSettings(null, Command.STANDARD, emptyList(), null)
            val extensions = HostExtensions.of(listOf(Ditto3dExtension()))
            val host = HostDocuments("ditto3D", extensions, Log(), NoDialogs, scope, null, settings, platform = systemHost)
            try {
                val doc = type.open(host.documentContext, file) as Ditto3dDocument
                try {
                    doc.paint.hiddenPaint.finish()
                    // Materials come with small maps at first.
                    doc.paint.fillDetail.finish()
                    return action(WindowlessScene(doc))
                } finally {
                    doc.close()
                    doc.platform.closing?.join()
                }
            } finally {
                host.documentContext.close()
                scope.cancel()
            }
        }
    }

    private object NoDialogs : HostDialogs {
        override suspend fun openFile(title: String, directory: FilePath?, patterns: List<String>, description: String): FilePath? = null
        override suspend fun saveFile(title: String, suggested: FilePath, patterns: List<String>, description: String): FilePath? = null
    }
}

/** The picture as a PNG file, or null when it cannot be encoded. */
fun ImageBitmap.toPng(): ByteArray? {
    val image = Image.makeFromBitmap(asSkiaBitmap())
    return try {
        image.encodeToData(EncodedImageFormat.PNG)?.bytes
    } finally {
        image.close()
    }
}
