package com.isycat.ditto3d.program

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.isycat.ditto3d.viewport.Ditto3dTheme
import com.isycat.ditto3d.viewport.HintedScrollColumn
import com.isycat.editormodule.Command
import com.isycat.editormodule.host.EditorProgram
import com.isycat.editormodule.host.HostDocuments
import com.isycat.editormodule.host.HostSettings
import toolkit.appshell.InterfaceRows
import toolkit.appshell.PreferencesPage
import toolkit.files.Preferences
import toolkit.text.loc
import toolkit.ui.Icons
import toolkit.ui.Label
import toolkit.ui.LocalColors
import toolkit.ui.LocalType
import toolkit.ui.PreferencesPageHeader
import toolkit.ui.Theme

fun nativeDitto3dProgram(kernelAbiVersion: Int): EditorProgram = EditorProgram(
    id = Ditto3dNativeBrand.ID,
    name = Ditto3dNativeBrand.NAME,
    newMakesDocument = true,
    accent = Ditto3dTheme.colors.accent,
    colors = Ditto3dTheme.colors,
    pages = { state ->
        listOf(
            PreferencesPage(
                title = "General".loc,
                icon = Icons.Settings,
                description = "Interface appearance and layout".loc,
                id = "ditto3d.general",
            ) { modifier -> NativeGeneralPreferencesPage(state, modifier) },
        )
    },
    start = { NativeStartPage(kernelAbiVersion) },
)

fun nativeDitto3dSettings(program: EditorProgram, shared: Preferences?): HostSettings<Command> = HostSettings(
    shared,
    Command.STANDARD + Command.LEFT_PANELS,
    program.keyScopes,
    program.mainView,
)

@Composable
private fun NativeStartPage(kernelAbiVersion: Int) {
    Box(Modifier.fillMaxSize().background(Theme.colors.panel), contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = 520.dp).padding(24.dp)) {
            Label(Ditto3dNativeBrand.NAME, style = Theme.type.title)
            Spacer(Modifier.height(6.dp))
            Label(
                "Native desktop runtime ready (dittomesh ABI v$kernelAbiVersion)".loc,
                style = Theme.type.small,
                color = Theme.colors.textMuted,
            )
        }
    }
}

@Composable
private fun NativeGeneralPreferencesPage(state: HostDocuments, modifier: Modifier) {
    val interfaceSettings = state.settings.interfaceSettings
    Column(modifier.fillMaxWidth()) {
        PreferencesPageHeader(
            resetTip = "General".loc,
            enabled = interfaceSettings.changed,
            onReset = interfaceSettings::reset,
        ) {
            Label(
                "Interface appearance and layout".loc,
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
