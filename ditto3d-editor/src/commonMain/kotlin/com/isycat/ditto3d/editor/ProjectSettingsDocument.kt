package com.isycat.ditto3d.editor

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import com.isycat.compose.ditto.Preferences
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.viewport.Ditto3dTheme
import com.isycat.editormodule.extension.DocumentSnapshot
import com.isycat.editormodule.extension.EditorDocument
import toolkit.appshell.keys.KeyScope
import toolkit.files.FilePath
import toolkit.ui.Icons
import toolkit.ui.model.DocumentHistory

/**
 * The settings of one [scene], in a tab of their own. All of them apply at once and belong to the scene: Save and undo in this
 * tab are the scene's, and closing the tab asks nothing.
 */
internal class ProjectSettingsDocument(private val scene: Ditto3dDocument) : EditorDocument {
    private var page by mutableStateOf(GENERAL)
    private var search by mutableStateOf("")

    /** The channel to scroll to. */
    private var sought by mutableStateOf<String?>(null)
    private var addsChannel by mutableStateOf(false)
    private var deletes by mutableStateOf<String?>(null)

    override val title: String get() = Ditto3dStrings.projectSettings()
    override val tip: String get() = scene.title
    override val icon: ImageVector get() = Icons.Settings
    override val editor: String get() = "project-settings"
    override val keyScope: KeyScope get() = KeyScope.EVERYWHERE

    override val file: FilePath get() = scene.file
    override val untitled: Boolean get() = scene.untitled
    override val dirty: Boolean get() = false
    override val undo: DocumentHistory get() = scene.undo
    override fun snapshot(): DocumentSnapshot? = scene.snapshot()

    /** The scene has one of its own. */
    override fun crashCopy(): DocumentSnapshot? = null

    fun turnTo(page: String, channel: String? = null) {
        this.page = page
        search = ""
        sought = channel
    }

    @Composable
    override fun Content(modifier: Modifier) = Ditto3dTheme {
        val channels = ChannelsPage(
            scene,
            sought = sought,
            onFound = { sought = null },
            onAdd = { addsChannel = true },
            onDelete = { deletes = it },
        )
        Preferences(
            pages = listOf(generalSettings(scene), channels.page(searched = search.isNotEmpty())),
            open = page,
            onOpen = { page = it },
            modifier = modifier,
            foot = Ditto3dStrings.projectSettingsFoot(),
            query = search,
            onQuery = { search = it },
        )
        if (addsChannel) AddChannelDialog(scene) { addsChannel = false }
        deletes?.let { DeleteChannelDialog(scene, it) { deletes = null } }
    }

    companion object {
        const val GENERAL = "general"
        const val CHANNELS = "channels"
    }
}
