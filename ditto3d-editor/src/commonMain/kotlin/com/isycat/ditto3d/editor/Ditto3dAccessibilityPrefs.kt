package com.isycat.ditto3d.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.IconButton
import com.isycat.compose.ditto.MenuItem
import com.isycat.compose.ditto.Setting
import com.isycat.compose.ditto.SettingsSection
import com.isycat.compose.ditto.Switch
import com.isycat.compose.ditto.Text
import com.isycat.compose.ditto.Tooltip
import com.isycat.ditto3d.core.AccessibilityPreferencesState
import com.isycat.ditto3d.core.BasicQuickAction
import com.isycat.ditto3d.core.Ditto3dKeys
import com.isycat.ditto3d.core.QuickActionSurfaceConfig
import com.isycat.ditto3d.i18n.Ditto3dStrings
import toolkit.appshell.PreferencesPage

private val ACTIONS_WIDTH = 640.dp

private val person = DittoIcons.symbol(
    "M428.5-755.5Q407-777 407-807t21.5-51.5Q450-880 480-880t51.5 21.5Q553-837 553-807t-21.5 51.5Q510-734 480-734t-51.5-21.5Z" +
        "M373-110v-503q-58-5-113.5-11.5T153-642q-14-3-21-14t-4-24q3-13 15-19t26-3q76 16 152 22.5t159 6.5q83 0 159-6.5T791-702" +
        "q14-3 26 3t15 19q3 13-4 24t-21 14q-51 11-106.5 17.5T587-613v503q0 13-8.5 21.5T557-80q-13 0-21.5-8.5T527-110v-230h-94v230" +
        "q0 13-8.5 21.5T403-80q-13 0-21.5-8.5T373-110Z",
)

internal fun createAccessibilityPreferencesPage(): PreferencesPage = PreferencesPage.of(
    title = Ditto3dStrings.prefAccess(),
    icon = person,
    description = Ditto3dStrings.prefAccessDesc(),
    id = "ditto3d.accessibility",
    onReset = { Ditto3dPreferencesPages.accessibilityPrefs = AccessibilityPreferencesState() },
) {
    val prefs = Ditto3dPreferencesPages.accessibilityPrefs
    listOf(
        actionsSection(Ditto3dStrings.prefAccessBar(), prefs.actionBar) {
            Ditto3dPreferencesPages.accessibilityPrefs = prefs.copy(actionBar = it)
        },
        actionsSection(Ditto3dStrings.prefAccessMenu(), prefs.contextMenu) {
            Ditto3dPreferencesPages.accessibilityPrefs = prefs.copy(contextMenu = it)
        },
    )
}

private fun actionsSection(name: String, config: QuickActionSurfaceConfig, onChange: (QuickActionSurfaceConfig) -> Unit): SettingsSection {
    // Tells the page that it can be put back.
    val changed = "".takeIf { config != QuickActionSurfaceConfig() }
    val actions = config.items.map { action ->
        Setting(action.label(), action.about(), default = changed, row = { ActionRow(action, config, onChange) })
    }
    // With every action removed, the page can still be put back.
    return SettingsSection(
        name,
        actions.ifEmpty {
            listOf(Setting(name, default = changed, row = {}))
        },
        action = { AddAction(config, onChange) },
    )
}

@Composable
private fun AddAction(config: QuickActionSurfaceConfig, onChange: (QuickActionSurfaceConfig) -> Unit) {
    val others = BasicQuickAction.entries - config.items.toSet()
    MenuButton(DittoIcons.Add, Ditto3dStrings.prefAccessAdd(), enabled = others.isNotEmpty()) {
        others.map { action -> MenuItem(action.label()) { onChange(config.withAdded(action)) } }
    }
}

@Composable
private fun ActionRow(action: BasicQuickAction, config: QuickActionSurfaceConfig, onChange: (QuickActionSurfaceConfig) -> Unit) {
    Row(
        Modifier.widthIn(max = ACTIONS_WIDTH).fillMaxWidth().heightIn(min = Ditto.sizes.control),
        Arrangement.spacedBy(6.dp),
        Alignment.CenterVertically,
    ) {
        Box(Modifier.weight(1f)) { Tooltip(action.about(), keys = action.keys()) { Text(action.label(), color = Ditto.colors.onSurface) } }
        Switch(config.isEnabled(action), { onChange(config.withToggled(action, it)) }, action.label())
        IconButton(DittoIcons.Close, Ditto3dStrings.prefAccessRemove(action.label()), { onChange(config.withRemoved(action)) })
    }
}

private fun BasicQuickAction.label(): String = when (this) {
    BasicQuickAction.ResetView -> Ditto3dStrings.viewReset()
    BasicQuickAction.Delete -> Ditto3dDocument.stripMnemonic(Ditto3dStrings.actionDelete())
    BasicQuickAction.Dissolve -> Ditto3dDocument.stripMnemonic(Ditto3dStrings.actionDissolve())
}

private fun BasicQuickAction.keys(): List<String> = when (this) {
    BasicQuickAction.ResetView -> keyMarks(Ditto3dKeys.frameSelection)
    BasicQuickAction.Delete -> listOf("Del")
    BasicQuickAction.Dissolve -> keyMarks(Ditto3dKeys.dissolve)
}

private fun BasicQuickAction.about(): String = when (this) {
    BasicQuickAction.ResetView -> Ditto3dStrings.prefAccessResetViewDesc()
    BasicQuickAction.Delete -> Ditto3dStrings.prefAccessDeleteDesc()
    BasicQuickAction.Dissolve -> Ditto3dStrings.prefAccessDissolveDesc()
}
