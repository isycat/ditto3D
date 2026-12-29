package com.isycat.ditto3d.editor

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.isycat.ditto3d.core.SmartLibrary
import com.isycat.ditto3d.core.SmartMask
import com.isycat.ditto3d.core.SmartMaterial
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private const val LIBRARY = "library"

/** The smart masks and smart materials saved on this computer, offered in every scene. */
internal object SmartLibraryStore {
    var library by mutableStateOf(SmartLibrary())
        private set

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val changes = Mutex()

    /** False when the saved file could not be read. It is then left as it is instead of being replaced. */
    private var readable = false
    private val loaded = scope.launch {
        val saved = runCatching { readSavedSettings(SettingsFile.Smart)[LIBRARY]?.let(SmartLibrary::fromJson) }
        readable = saved.isSuccess
        saved.getOrNull()?.let { library = it }
    }

    fun save(mask: SmartMask) = change { it.copy(masks = it.masks.filterNot { old -> old.name == mask.name } + mask) }

    fun save(material: SmartMaterial) =
        change { it.copy(materials = it.materials.filterNot { old -> old.name == material.name } + material) }

    fun deleteMask(name: String) = change { it.copy(masks = it.masks.filterNot { mask -> mask.name == name }) }

    fun deleteMaterial(name: String) = change { it.copy(materials = it.materials.filterNot { material -> material.name == name }) }

    private fun change(update: (SmartLibrary) -> SmartLibrary) {
        scope.launch {
            loaded.join()
            changes.withLock {
                library = update(library)
                if (readable) runCatching { writeSavedSettings(SettingsFile.Smart, mapOf(LIBRARY to library.toJson())) }
            }
        }
    }
}
