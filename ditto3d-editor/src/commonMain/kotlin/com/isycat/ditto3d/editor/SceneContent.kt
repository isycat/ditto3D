package com.isycat.ditto3d.editor

import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.kernel.MeshExportFormat
import com.isycat.editormodule.extension.DocumentSnapshot
import toolkit.files.FilePath
import toolkit.files.FileStore

/** The scene as it is now, to be written to a file. Null for a scene with nothing in it. */
internal fun SceneEditorDocument.content(): DocumentSnapshot? = if (state.order.isEmpty()) null else SceneContent(this)

/** Takes the scene at a moment when no edit is running, and [mark]s it there. */
internal suspend fun SceneEditorDocument.takeSettledProject(mark: () -> Unit): TakenProject {
    projectLayers.liveEdits.finish()
    return history.unrecorded {
        mark()
        takeProject()
    }
}

private class SceneContent(private val doc: SceneEditorDocument) : DocumentSnapshot {
    private val primaryId = doc.savedMesh
    private val primaryName = primaryId?.let { doc.state.objectById(it)?.name } ?: doc.title

    /** What the last write contains. Edits can follow while the file is still being written. */
    private var written = SaveMark(doc)

    override suspend fun write(files: FileStore, file: FilePath) {
        if (isProject(file)) {
            val project = doc.takeSettledProject { written = SaveMark(doc) }.toFile()
            try {
                project.write(files, file)
            } finally {
                project.free()
            }
            return
        }
        checkNotNull(primaryId) { Ditto3dStrings.importNoMesh(primaryName) }
        val bytes = exported {
            when {
                file.extension.equals("3mf", ignoreCase = true) -> doc.projectLayers.exportPaintedThreeMf(primaryId, primaryName)
                file.extension.equals("glb", ignoreCase = true) -> doc.projectLayers.exportPaintedGlb(primaryId)
                else -> doc.exportMesh(primaryId, MeshExportFormat.fromExtension(file.extension))
            }
        }
        files.write(file, bytes)
    }

    private suspend fun <T> exported(export: suspend () -> T): T {
        doc.projectLayers.liveEdits.finish()
        return doc.history.unrecorded {
            written = SaveMark(doc)
            export()
        }
    }

    override fun savedAs(file: FilePath) {
        doc.filePath = file
        doc.untitled = false
        written.keep(doc)
    }
}

/** How far a scene has come, to tell later whether it has changes that a file lacks. */
internal class SaveMark(doc: SceneEditorDocument) {
    private val step = doc.history.here
    private val materials = doc.projectLayers.materials.revision
    private val outsideHistory = doc.changesOutsideHistory

    override fun equals(other: Any?): Boolean =
        other is SaveMark && step == other.step && materials == other.materials && outsideHistory == other.outsideHistory

    override fun hashCode(): Int = step.hashCode()

    /** Takes everything up to here as saved. */
    fun keep(doc: SceneEditorDocument) {
        doc.savedChangesOutsideHistory = outsideHistory
        val library = doc.projectLayers.materials
        if (library.revision == materials) library.unsaved = false
        doc.history.markSaved(step)
    }
}
