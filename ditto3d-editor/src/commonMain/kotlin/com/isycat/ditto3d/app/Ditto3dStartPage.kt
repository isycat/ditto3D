package com.isycat.ditto3d.app

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.isycat.ditto3d.editor.Ditto3dActionIcons
import com.isycat.ditto3d.editor.Ditto3dDocumentType
import com.isycat.ditto3d.editor.recentFileLocation
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.viewport.Ditto3dTheme
import com.isycat.ditto3d.viewport.HintedScrollColumn
import com.isycat.dittomat.DittoMatData
import com.isycat.dittomat.DittoMatDocument
import com.isycat.editormodule.host.HostDocuments
import toolkit.files.FilePath
import toolkit.ui.Button
import toolkit.ui.Icon
import toolkit.ui.Icons
import toolkit.ui.Label
import toolkit.ui.LocalAppIcon
import toolkit.ui.LocalColors
import toolkit.ui.LocalType
import toolkit.ui.rememberHover

/**
 * Full-window file/project Start Page (zero editor panels):
 * brand header, New scene / New material (.dittomat) / Open… actions, unsaved recovery,
 * Recent files (always shown), and studio Samples.
 */
@Composable
fun Ditto3dStartPage(documents: HostDocuments) {
    Ditto3dTheme {
        Ditto3dStartPageContent(documents)
    }
}

@Composable
private fun Ditto3dStartPageContent(documents: HostDocuments) {
    val colors = LocalColors.current
    val type = LocalType.current

    val homeFocus = remember { FocusRequester() }
    LaunchedEffect(documents) { homeFocus.requestFocus() }
    val scenes = documents.extensions.files.filterIsInstance<Ditto3dDocumentType>().single()
    Box(
        modifier = Modifier
            .fillMaxSize()
            .focusRequester(homeFocus)
            .focusable()
            .background(colors.window),
        contentAlignment = Alignment.Center,
    ) {
        HintedScrollColumn(
            modifier = Modifier.widthIn(max = 580.dp).fillMaxWidth(),
            contentModifier = Modifier.padding(horizontal = 28.dp, vertical = 32.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val appIcon = LocalAppIcon.current
                if (appIcon != null) {
                    Image(
                        painter = appIcon,
                        contentDescription = Ditto3dStrings.appName(),
                        modifier = Modifier.size(42.dp),
                    )
                } else {
                    val tile = RoundedCornerShape(9.dp)
                    Image(
                        painter = rememberVectorPainter(Ditto3dActionIcons.organicMesh),
                        contentDescription = Ditto3dStrings.appName(),
                        colorFilter = ColorFilter.tint(colors.accent),
                        modifier = Modifier.size(42.dp).padding(1.dp).background(Color(0xFF1D1C28), tile)
                            .border(1.dp, Color(0xFF363545), tile).padding(5.dp),
                    )
                }
                Spacer(Modifier.width(14.dp))
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Label(Ditto3dStrings.appName(), style = type.title, color = colors.text)
                    Label(Ditto3dStrings.startSubtitle(), style = type.small, color = colors.textMuted, maxLines = 2)
                }
            }

            Spacer(Modifier.height(24.dp))

            if (documents.leftUnsaved.isNotEmpty()) {
                RecoveryCard(documents)
                Spacer(Modifier.height(16.dp))
            }

            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                StartChoiceCard(
                    icon = Icons.Plus,
                    title = Ditto3dStrings.startNewScene(),
                    detail = Ditto3dStrings.startNewSceneDetail(),
                    shortcut = "Ctrl+N",
                    onClick = { documents.new(scenes) },
                )
                StartChoiceCard(
                    icon = Icons.Layers,
                    title = Ditto3dStrings.startNewMaterial(),
                    detail = Ditto3dStrings.startNewMaterialDetail(),
                    shortcut = null,
                    onClick = { openNewMaterial(documents) },
                )
                StartChoiceCard(
                    icon = Icons.Directory,
                    title = Ditto3dStrings.startOpenFile(),
                    detail = Ditto3dStrings.startOpenFileDetail(),
                    shortcut = "Ctrl+O",
                    onClick = { documents.chooseFile() },
                )
            }

            StartSectionHeading(Ditto3dStrings.startRecent())
            if (documents.recent.isEmpty()) {
                Label(
                    text = Ditto3dStrings.startRecentEmpty(),
                    style = type.small,
                    color = colors.textMuted,
                    modifier = Modifier.padding(vertical = 4.dp),
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    for (path in documents.recent.take(MAX_RECENT_ITEMS)) {
                        val recentIcon = if (path.extension.equals("dittomat", ignoreCase = true)) {
                            Icons.Layers
                        } else {
                            Ditto3dActionIcons.organicMesh
                        }
                        StartChoiceCard(
                            icon = recentIcon,
                            title = path.name,
                            detail = recentFileLocation(path),
                            shortcut = null,
                            onClick = { documents.open(path) },
                        )
                    }
                }
            }

            StartSectionHeading(Ditto3dStrings.startSamples())
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                StartChoiceCard(
                    icon = Icons.Raise,
                    title = Ditto3dStrings.startSampleSculpt(),
                    detail = Ditto3dStrings.startSampleSculptDetail(),
                    shortcut = null,
                    onClick = { documents.show(scenes.sculptSample(documents.documentContext), scenes) },
                )
                StartChoiceCard(
                    icon = Icons.BoxCollider,
                    title = Ditto3dStrings.startSampleHardsurface(),
                    detail = Ditto3dStrings.startSampleHardsurfaceDetail(),
                    shortcut = null,
                    onClick = { documents.show(scenes.hardSurfaceSample(documents.documentContext), scenes) },
                )
            }
        }
    }
}

@Composable
private fun StartSectionHeading(title: String) {
    val colors = LocalColors.current
    val type = LocalType.current
    Label(
        text = title,
        style = type.heading.copy(fontWeight = FontWeight.Bold),
        color = colors.accent,
        modifier = Modifier.fillMaxWidth().padding(top = 24.dp, bottom = 10.dp),
    )
}

@Composable
private fun RecoveryCard(documents: HostDocuments) {
    val colors = LocalColors.current
    val type = LocalType.current
    val shape = RoundedCornerShape(8.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.panelRaised)
            .border(1.dp, colors.warning.copy(alpha = 0.55f), shape)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Label(
            text = "${Ditto3dStrings.startRecoverTitle()} (${documents.leftUnsaved.size})",
            style = type.body,
            color = colors.text,
            modifier = Modifier.weight(1f),
        )
        Button(Ditto3dStrings.startRecoverOpen(), primary = true) { documents.openLeftUnsaved() }
        Button(Ditto3dStrings.startRecoverDiscard()) { documents.letLeftUnsavedGo() }
    }
}

@Composable
private fun StartChoiceCard(icon: ImageVector, title: String, detail: String, shortcut: String?, onClick: () -> Unit) {
    val colors = LocalColors.current
    val type = LocalType.current
    val hover = rememberHover()
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (hover.hovered) colors.hover else colors.panelRaised)
            .hoverable(hover.source)
            .clickable(hover.source, indication = null, onClick = onClick)
            .pointerHoverIcon(PointerIcon.Hand)
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            icon,
            size = 20.dp,
            tint = if (hover.hovered) colors.accentStrong else colors.accent,
        )
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Label(title, style = type.body.copy(fontWeight = FontWeight.SemiBold), color = colors.text)
            if (detail.isNotBlank()) {
                Label(detail, style = type.small, color = colors.textMuted)
            }
        }
        if (shortcut != null) {
            Spacer(Modifier.width(12.dp))
            Label(shortcut, style = type.small, color = colors.textMuted)
        }
    }
}

private const val MAX_RECENT_ITEMS = 8

fun openNewMaterial(documents: HostDocuments) {
    val doc = DittoMatDocument(
        context = documents.documentContext,
        initialFile = FilePath.of("Brushed_Copper.dittomat"),
        isUntitled = true,
        initialData = DittoMatData.defaultPresets().first { it.name == "Brushed Copper" },
    )
    documents.show(doc)
}
