package com.isycat.ditto3d.app

import com.isycat.ditto3d.editor.Ditto3dDocument
import com.isycat.editormodule.host.DocumentRecovery
import com.isycat.editormodule.host.EditorSession
import com.isycat.editormodule.host.HostDocuments
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import toolkit.files.FilePath
import kotlin.time.Duration.Companion.seconds

/** How often the scenes are looked at for work that needs a copy. */
private val LOOK_EVERY = 5.seconds

/** Keeps a copy of every file. The host leaves out those over 256 MB, and tells nobody. */
internal class RecoveryOfAnySize(private val recovery: DocumentRecovery) : DocumentRecovery by recovery {
    override suspend fun tooLarge(file: FilePath): Boolean = false
}

/**
 * The documents of a program on the host. The host copies unsaved work once a minute, and skips a scene that is being painted on
 * at that moment. Here such a scene gets its copy as soon as the stroke ends. [onQuitting] runs when the program quits in the
 * normal way, after everything unsaved was saved or given up.
 */
fun EditorSession.documentsKeptAgainstCrashes(onQuitting: () -> Unit = {}): HostDocuments {
    val recovery = home.recovery?.let(::RecoveryOfAnySize)
    val documents = HostDocuments(
        program.name,
        extensions,
        log,
        dialogs,
        scope,
        home.preferences,
        settings,
        {
            onQuitting()
            onQuit()
        },
        platform,
        recovery,
        newMakesDocument = program.newMakesDocument,
    )
    if (recovery != null) {
        scope.launch {
            while (true) {
                delay(LOOK_EVERY)
                documents.keepWhatIsDue()
            }
        }
    }
    return documents
}

/** Copies the unsaved work if a scene has had some for a minute and nobody is painting on it. */
internal fun HostDocuments.keepWhatIsDue() {
    val scenes = documents.filterIsInstance<Ditto3dDocument>()
    // All are asked, as each measures its own time from when it is asked.
    if (scenes.filter { it.crashCopies.isDue }.any { it.canAutoSave }) keepUnsaved()
}
