package com.isycat.ditto3d.app

import androidx.compose.ui.geometry.Offset
import com.isycat.ditto3d.editor.Ditto3dDocumentType
import com.isycat.ditto3d.editor.IMAGE_PATTERNS
import com.isycat.editormodule.Carried
import com.isycat.editormodule.CarryTarget
import com.isycat.editormodule.DropEffect
import com.isycat.editormodule.LetGo
import com.isycat.editormodule.host.HostDocuments
import toolkit.files.FilePath
import toolkit.files.fileNameMatches

/** Files dropped on the start. */
internal class StartDrops(private val documents: HostDocuments) : CarryTarget {
    override fun over(what: Carried, at: Offset): DropEffect = if (what.text) DropEffect.NONE else DropEffect.COPY

    override fun left() = Unit

    override fun dropped(what: LetGo, at: Offset): Boolean = documents.takeDropped(what.files + what.directories)
}

/** Those of the dropped [files] that [takeDropped] does something with, by their names alone. */
fun HostDocuments.wantedOf(files: List<FilePath>): List<FilePath> {
    val opened = files.filter { extensions.typesFor(it).isNotEmpty() }
    return opened.ifEmpty { if (front == null) files.filter { fileNameMatches(it.name, IMAGE_PATTERNS) } else offered(files) }
}

/**
 * Gives dropped [files] to the document in front, or opens them. With none in front, images make a new scene. Images that come with a
 * model are its textures, and only the model opens.
 */
fun HostDocuments.takeDropped(files: List<FilePath>): Boolean {
    val wanted = wantedOf(files)
    if (front != null || wanted.isEmpty() || extensions.typesFor(wanted.first()).isNotEmpty()) return dropped(files)
    val scenes = extensions.files.filterIsInstance<Ditto3dDocumentType>().single()
    show(scenes.sceneOfImages(documentContext, wanted), scenes)
    return true
}
