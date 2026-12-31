package com.isycat.ditto3d.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.Text
import com.isycat.ditto3d.editor.Ditto3dActionIcons
import com.isycat.ditto3d.editor.Ditto3dDocument
import com.isycat.ditto3d.editor.HEADS_UP_BELOW_PILL
import com.isycat.ditto3d.editor.actionBarPiece
import com.isycat.ditto3d.editor.sceneLayout
import com.isycat.ditto3d.editor.showsCube
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.viewport.Ditto3dTheme
import com.isycat.ditto3d.viewport.messagesTop
import com.isycat.dittomat.DittoMatDocument
import com.isycat.dittomat.materialLayout
import com.isycat.dittomat.showsCube
import com.isycat.editormodule.app.appIconPainter
import com.isycat.editormodule.extension.EditorDocument
import com.isycat.editormodule.host.EditorProgram
import com.isycat.editormodule.host.HostDocuments
import com.isycat.editormodule.host.ProgramAbout
import toolkit.appshell.PreferencesPage
import toolkit.appshell.filesSection
import toolkit.appshell.interfaceSection
import toolkit.ui.LocalAppIcon
import toolkit.ui.LocalColors
import toolkit.ui.NOTICE_TOP
import toolkit.updates.UpdaterConfig

/**
 * ditto3D on the editor host, wherever it runs: its name and look, its General page and its action bar. [start] is what
 * shows with no document open. [version] is a release's number, and empty in any other build. [updates] is where a program
 * that can replace itself finds newer releases.
 */
fun buildDitto3dProgram(
    version: String = "",
    updates: UpdaterConfig? = null,
    start: @Composable (EditorProgram, HostDocuments) -> Unit = { program, documents -> Ditto3dStartPage(documents, program) },
): EditorProgram {
    lateinit var program: EditorProgram
    program = EditorProgram(
        id = "ditto3d",
        newMakesDocument = true,
        startTab = true,
        name = Ditto3dStrings.appName(),
        accent = Ditto3dTheme.colors.accent,
        titleBar = { titleWordmark() },
        pages = { state -> listOf(generalPage(state)) },
        about = ProgramAbout(
            Ditto3dStrings.startSubtitle(),
            version = version,
            mark = { mark() },
            wordmark = { Wordmark() },
            licences = { ThirdPartyLicences.all() },
        ),
        updates = updates,
        actionBar = actionBarPiece(),
        noticeTop = { documents -> noticeTop(documents.front) },
        startCarryTarget = ::StartDrops,
        start = { documents -> start(program, documents) },
    )
    return program
}

/** Under the modes at the top of a scene or a material, as what the program says itself. */
internal fun noticeTop(front: EditorDocument?): Dp = when (front) {
    is Ditto3dDocument -> messagesTop(HEADS_UP_BELOW_PILL, sceneLayout.cube.takeIf { front.showsCube() })
    is DittoMatDocument -> messagesTop(HEADS_UP_BELOW_PILL, materialLayout.cube.takeIf { front.showsCube() })
    else -> NOTICE_TOP
}

@Composable
private fun titleWordmark(): AnnotatedString {
    val colors = LocalColors.current
    return buildAnnotatedString {
        withStyle(SpanStyle(color = colors.textSecondary, fontWeight = FontWeight.Bold)) {
            append("ditto")
        }
        withStyle(SpanStyle(color = colors.accent, fontWeight = FontWeight.Bold)) {
            append("3D")
        }
    }
}

@Composable
private fun mark(): Painter {
    val accent = Ditto3dTheme.colors.accent
    return LocalAppIcon.current ?: remember(accent) { appIconPainter(Ditto3dActionIcons.organicMesh, accent) }
}

@Composable
private fun Wordmark() {
    val name = buildAnnotatedString {
        withStyle(SpanStyle(fontWeight = FontWeight.Normal)) { append("ditto") }
        withStyle(SpanStyle(color = Ditto.colors.primary, fontWeight = FontWeight.Bold)) { append("3D") }
    }
    Text(name, Modifier.semantics { heading() }, Ditto.type.headline, Ditto.colors.onSurface)
}

private fun generalPage(state: HostDocuments): PreferencesPage = PreferencesPage.of(
    title = Ditto3dStrings.prefGeneralTitle(),
    icon = DittoIcons.Tune,
    description = Ditto3dStrings.prefGeneralDesc(),
    id = "ditto3d.general",
) {
    val settings = state.settings.interfaceSettings
    listOf(interfaceSection(settings), filesSection(settings))
}
