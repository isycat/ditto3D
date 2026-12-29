package com.isycat.dittomat

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Button
import com.isycat.compose.ditto.PanelSpec
import com.isycat.compose.ditto.pressable
import com.isycat.dittomat.i18n.DittoMatStrings
import toolkit.ui.Icons
import toolkit.ui.Label
import toolkit.ui.LocalColors
import toolkit.ui.LocalType

/** What the import could not carry over. A click shows the node. */
internal fun importNotesPanel(doc: DittoMatDocument): PanelSpec =
    matPanel(MatPanel.ImportNotes, "${DittoMatStrings.matImportNotes()} (${doc.importNotes.size})", Icons.File) {
        for (note in doc.importNotes) {
            val nodeId = note.nodeId
            val press = nodeId?.let { id -> Modifier.pressable(RoundedCornerShape(4.dp)) { doc.showGraphNode(note.path, id) } }
            Label(
                note.text,
                style = LocalType.current.small,
                color = LocalColors.current.text,
                maxLines = NOTE_LINES,
                modifier = Modifier.fillMaxWidth().then(press ?: Modifier),
            )
        }
        Button(DittoMatStrings.matImportDismiss(), { doc.importNotes = emptyList() })
    }

private const val NOTE_LINES = 4

private val MatImportNote.text: String
    get() {
        val note = when (issue) {
            MatImportIssue.Skipped -> DittoMatStrings.matImportSkipped(name)
            MatImportIssue.Replaced -> DittoMatStrings.matImportReplaced(name)
            MatImportIssue.Similar -> DittoMatStrings.matImportSimilar(name = name, node = detail)
            MatImportIssue.Uncalculated -> DittoMatStrings.matImportUncalculated(name = name, parameters = detail)
            MatImportIssue.Output -> DittoMatStrings.matImportOutput(name)
            MatImportIssue.TooMany -> DittoMatStrings.matImportTooMany(name)
        }
        return if (count > 1) DittoMatStrings.matImportCount(note = note, count = count) else note
    }
