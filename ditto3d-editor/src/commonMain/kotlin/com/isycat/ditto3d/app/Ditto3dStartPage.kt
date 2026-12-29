package com.isycat.ditto3d.app

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import com.isycat.compose.ditto.Diagram
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.Preset
import com.isycat.compose.ditto.PresetGroup
import com.isycat.compose.ditto.RecentDocument
import com.isycat.compose.ditto.StartAction
import com.isycat.ditto3d.editor.Ditto3dActionIcons
import com.isycat.ditto3d.editor.Ditto3dDocumentType
import com.isycat.ditto3d.editor.recentFileLocation
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.dittomat.DittoMatData
import com.isycat.dittomat.DittoMatDocument
import com.isycat.editormodule.Command
import com.isycat.editormodule.frame.HostStart
import com.isycat.editormodule.host.EditorProgram
import com.isycat.editormodule.host.HostDocuments
import toolkit.files.FilePath
import toolkit.ui.Icons
import toolkit.ui.keyCaps

private const val MOST_RECENT = 8

private val sphere = Diagram {
    line("M21 36A27 27 0 1 0 75 36A27 27 0 1 0 21 36Z")
    accent("M21 36C30 46 66 46 75 36")
    accent("M48 9C38 20 38 52 48 63")
}

private val cube = Diagram {
    line("M48 8L74 22V50L48 64L22 50V22Z")
    part("M22 22L48 36L74 22L48 8Z")
    line("M48 36V64")
}

/**
 * What ditto3D shows with no document open. [picture] draws what a recent file looks like, where the program can, and
 * [notices] is what the program itself has to say, under the choices.
 */
@Composable
fun Ditto3dStartPage(
    documents: HostDocuments,
    program: EditorProgram,
    picture: (suspend (FilePath) -> ImageBitmap?)? = null,
    notices: @Composable () -> Unit = {},
) {
    val scenes = documents.extensions.files.filterIsInstance<Ditto3dDocumentType>().single()
    val recent = documents.recent.take(MOST_RECENT)
    val pictures = remember { mutableStateMapOf<FilePath, ImageBitmap>() }
    if (picture != null) {
        LaunchedEffect(recent) {
            for (path in recent) picture(path)?.let { pictures[path] = it }
        }
    }
    HostStart(
        documents,
        program,
        actions = ditto3dStartActions(documents, scenes),
        recent = recent.map { recentDocument(documents, it, pictures[it]) },
        presets = listOf(samples(documents, scenes)),
        recentName = Ditto3dStrings.startRecent(),
        side = { notices() },
    )
}

private fun ditto3dStartActions(documents: HostDocuments, scenes: Ditto3dDocumentType): List<StartAction> {
    val keymap = documents.settings.keymap
    return listOf(
        StartAction(
            Ditto3dStrings.startNewScene(),
            Ditto3dStrings.startNewSceneDetail(),
            DittoIcons.Add,
            keyCaps(keymap.label(Command.NEW)),
        ) {
            documents.new(scenes)
        },
        StartAction(Ditto3dStrings.startNewMaterial(), Ditto3dStrings.startNewMaterialDetail(), Icons.Layers) {
            openNewMaterial(documents)
        },
        StartAction(
            Ditto3dStrings.startOpenFile(),
            Ditto3dStrings.startOpenFileDetail(),
            DittoIcons.FolderOpen,
            keyCaps(keymap.label(Command.OPEN)),
        ) { documents.chooseFile() },
    )
}

private fun recentDocument(documents: HostDocuments, path: FilePath, picture: ImageBitmap?): RecentDocument {
    val isMaterial = path.extension.equals("dittomat", ignoreCase = true)
    return RecentDocument(
        path.name,
        recentFileLocation(path),
        onOpen = { documents.open(path) },
        icon = if (isMaterial) Icons.Layers else Ditto3dActionIcons.organicMesh,
        picture = picture?.let { image -> { Image(image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) } },
    )
}

private fun samples(documents: HostDocuments, scenes: Ditto3dDocumentType) = PresetGroup(
    Ditto3dStrings.startSamples(),
    listOf(
        Preset(Ditto3dStrings.startSampleSculpt(), sphere, Ditto3dStrings.startSampleSculptDetail()) {
            documents.show(scenes.sculptSample(documents.documentContext), scenes)
        },
        Preset(Ditto3dStrings.startSampleHardsurface(), cube, Ditto3dStrings.startSampleHardsurfaceDetail()) {
            documents.show(scenes.hardSurfaceSample(documents.documentContext), scenes)
        },
    ),
)

private fun openNewMaterial(documents: HostDocuments) {
    val doc = DittoMatDocument(
        context = documents.documentContext,
        initialFile = FilePath.of("Brushed_Copper.dittomat"),
        isUntitled = true,
        initialData = DittoMatData.defaultPresets().first { it.name == "Brushed Copper" }.independentCopy(),
    )
    documents.show(doc)
}
