package com.isycat.ditto3d.app

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.isycat.ditto3d.editor.Ditto3dActionIcons
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.viewport.Ditto3dTheme
import com.isycat.ditto3d.viewport.HintedScrollColumn
import com.isycat.editormodule.host.EditorProgram
import com.isycat.editormodule.host.HostDocuments
import toolkit.appshell.InterfaceRows
import toolkit.appshell.PreferencesPage
import toolkit.ui.Icons
import toolkit.ui.Label
import toolkit.ui.LocalColors
import toolkit.ui.LocalType
import toolkit.ui.PreferencesPageHeader

fun buildDitto3dProgram(actions: StartPageActions): EditorProgram = EditorProgram(
    id = "ditto3d",
    name = Ditto3dStrings.appName(),
    icon = Ditto3dActionIcons.brandMark,
    accent = Ditto3dTheme.colors.accent,
    pages = { state ->
        listOf(
            PreferencesPage(
                title = Ditto3dStrings.prefGeneralTitle(),
                icon = Icons.Settings,
                description = Ditto3dStrings.prefGeneralDesc(),
                id = "ditto3d.general",
            ) { modifier -> GeneralPreferencesPage(state, modifier) },
        )
    },
    start = { documents -> Ditto3dStartPage(documents, actions) },
)

@Composable
private fun GeneralPreferencesPage(state: HostDocuments, modifier: Modifier) {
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
        HintedScrollColumn(Modifier.weight(1f).fillMaxWidth(), Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp)) {
            Spacer(Modifier.height(6.dp))
            InterfaceRows(interfaceSettings)
        }
    }
}
