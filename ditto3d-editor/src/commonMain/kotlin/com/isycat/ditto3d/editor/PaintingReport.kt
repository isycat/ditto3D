package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.painting.PaintingNote
import com.isycat.ditto3d.i18n.Ditto3dStrings

/** What the artist should know about a painting that was imported. */
internal class PaintingReport(
    /** Whether the layers can look different from the finished textures, which then stand hidden on top of them. */
    val looksDifferent: Boolean,
    /** The materials whose layers show too little, so that the finished textures stand visible on top of them. */
    val showingFinished: Set<String>,
    /** The materials whose paint was left out, since the model doesn't have them. */
    val withoutPlace: Set<String>,
    val notes: List<PaintingNote>,
)

private const val NAMED_NOTES = 5

/** Says how a painting differs here from the program that it came from, if it does. */
internal fun SceneEditorDocument.tellAbout(name: String, report: PaintingReport) {
    val names = report.notes.map { it.name.ifBlank { it.detail } }.filter { it.isNotBlank() }.distinct()
    val changed = when {
        names.isEmpty() -> null
        names.size <= NAMED_NOTES -> Ditto3dStrings.importPaintingChanged(names = names.joinToString())
        else -> Ditto3dStrings.importPaintingChangedMore(
            names = names.take(NAMED_NOTES).joinToString(),
            count = names.size - NAMED_NOTES,
        )
    }
    val different = if (report.looksDifferent) Ditto3dStrings.importPaintingLooksDifferent(name = name) else null
    val finished = report.showingFinished.ifEmpty { null }
        ?.let { Ditto3dStrings.importPaintingShowsFinished(materials = it.joinToString()) }
    val lost = report.withoutPlace.ifEmpty { null }?.let { Ditto3dStrings.importPaintingWithoutPlace(materials = it.joinToString()) }
    notice(listOfNotNull(lost, finished, different, changed).joinToString(" "))
}
