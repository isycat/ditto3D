package com.isycat.ditto3d.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.isycat.ditto3d.editor.Ditto3dDocument
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.editormodule.host.HostDocuments
import toolkit.ui.LocalColors
import toolkit.ui.LocalType

/**
 * Standalone Start Page rendered inside `HostWindows` when no document tab is open.
 */
@Composable
fun Ditto3dStartPage(documents: HostDocuments) {
    val colors = LocalColors.current
    val type = LocalType.current

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.window)
            .padding(32.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            BasicText(
                text = Ditto3dStrings.appName(),
                style = type.display.copy(color = colors.text),
            )
            BasicText(
                text = Ditto3dStrings.documentTypeName(),
                style = type.body.copy(color = colors.textSecondary),
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TemplateCard(Ditto3dDocument.stripMnemonic(Ditto3dStrings.actionAddCube())) {
                    openTemplate(documents, "cube")
                }
                TemplateCard(Ditto3dDocument.stripMnemonic(Ditto3dStrings.actionAddSphere())) {
                    openTemplate(documents, "sphere")
                }
                TemplateCard(Ditto3dDocument.stripMnemonic(Ditto3dStrings.actionAddSculptGrid())) {
                    openTemplate(documents, "grid")
                }
            }

            if (documents.recent.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (path in documents.recent.take(8)) {
                        val rowShape = RoundedCornerShape(4.dp)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(rowShape)
                                .background(colors.panel)
                                .border(1.dp, colors.border, rowShape)
                                .clickable { documents.documentContext.open(path) }
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                        ) {
                            BasicText(
                                text = path.name,
                                style = type.body.copy(color = colors.text),
                                modifier = Modifier.weight(1f),
                            )
                            BasicText(
                                text = path.parent?.text.orEmpty(),
                                style = type.small.copy(color = colors.textMuted),
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun openTemplate(documents: HostDocuments, primitive: String) {
    val doc = Ditto3dDocument.createEmpty(documents.documentContext)
    doc.loadInitialPrimitive(primitive)
    documents.show(doc)
}

@Composable
private fun TemplateCard(title: String, onClick: () -> Unit) {
    val colors = LocalColors.current
    val type = LocalType.current
    val shape = RoundedCornerShape(6.dp)
    Box(
        modifier = Modifier
            .clip(shape)
            .background(colors.panelRaised)
            .border(1.dp, colors.border, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        BasicText(text = title, style = type.label.copy(color = colors.text))
    }
}
