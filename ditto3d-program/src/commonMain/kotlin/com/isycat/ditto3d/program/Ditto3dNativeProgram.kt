package com.isycat.ditto3d.program

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.isycat.ditto3d.app.Ditto3dStartPage
import com.isycat.ditto3d.app.ditto3dTitleWordmark
import com.isycat.ditto3d.editor.Ditto3dDocumentType
import com.isycat.ditto3d.editor.Ditto3dHostHooks
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.viewport.Ditto3dTheme
import com.isycat.ditto3d.viewport.HintedScrollColumn
import com.isycat.dittomat.DittoMatHostHooks
import com.isycat.editormodule.Command
import com.isycat.editormodule.host.EditorProgram
import com.isycat.editormodule.host.HostDocuments
import com.isycat.editormodule.host.HostSettings
import toolkit.appshell.InterfaceRows
import toolkit.appshell.PreferencesPage
import toolkit.files.Preferences
import toolkit.ui.Icons
import toolkit.ui.Label
import toolkit.ui.LocalColors
import toolkit.ui.LocalType
import toolkit.ui.PreferencesPageHeader

fun nativeDitto3dProgram(kernelAbiVersion: Int): EditorProgram {
    check(kernelAbiVersion > 0) { "Invalid dittomesh ABI version: $kernelAbiVersion" }
    return EditorProgram(
        id = Ditto3dNativeBrand.ID,
        name = Ditto3dStrings.appName(),
        newMakesDocument = true,
        startTab = true,
        accent = Ditto3dTheme.colors.accent,
        colors = Ditto3dTheme.colors,
        titleBar = { ditto3dTitleWordmark() },
        pages = { state ->
            listOf(
                PreferencesPage(
                    title = Ditto3dStrings.prefGeneralTitle(),
                    icon = Icons.Settings,
                    description = Ditto3dStrings.prefGeneralDesc(),
                    id = "ditto3d.general",
                ) { modifier -> NativeGeneralPreferencesPage(state, modifier) },
            )
        },
        start = { documents ->
            SideEffect { wireNativeHostHooks(documents) }
            Ditto3dStartPage(documents)
        },
    )
}

private fun wireNativeHostHooks(documents: HostDocuments) {
    DittoMatHostHooks.onOpenDocument = documents::show
    val scenes = documents.extensions.files.filterIsInstance<Ditto3dDocumentType>().firstOrNull() ?: return
    Ditto3dHostHooks.onNewScene = { documents.new(scenes) }
}

fun nativeDitto3dSettings(program: EditorProgram, shared: Preferences?): HostSettings<Command> = HostSettings(
    shared,
    Command.STANDARD + Command.LEFT_PANELS,
    program.keyScopes,
    program.mainView,
)

@Composable
private fun NativeGeneralPreferencesPage(state: HostDocuments, modifier: Modifier) {
    val interfaceSettings = state.settings.interfaceSettings
    Column(modifier.fillMaxWidth()) {
        PreferencesPageHeader(
            resetTip = Ditto3dStrings.prefGeneralTitle(),
            enabled = interfaceSettings.changed,
            onReset = interfaceSettings::reset,
        ) {
            Label(
                Ditto3dStrings.prefGeneralDesc(),
                Modifier.weight(1f),
                style = LocalType.current.small,
                color = LocalColors.current.textMuted,
                maxLines = 2,
            )
        }
        HintedScrollColumn(
            Modifier.weight(1f).fillMaxWidth(),
            Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
        ) {
            Spacer(Modifier.height(6.dp))
            InterfaceRows(interfaceSettings)
        }
    }
}
