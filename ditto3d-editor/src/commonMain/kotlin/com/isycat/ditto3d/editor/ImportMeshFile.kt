package com.isycat.ditto3d.editor

import com.isycat.ditto3d.i18n.Ditto3dStrings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

internal fun SceneEditorDocument.importMeshFile() {
    context.scope.launch {
        val file = Ditto3dHostHooks.onPickImportFile?.invoke() ?: return@launch
        val saidBefore = announcement
        runCatching {
            val source = openSceneFile(context, file)
            var complete = true
            history.run(Ditto3dStrings.statusImportedFile(file.name), EditScope()) {
                complete = loadSceneFile(file.extension, file.nameWithoutExtension, source, sourcePath = file)
            }
            complete
        }.onSuccess { complete ->
            val hasNotice = announcement !== saidBefore && announcement?.kind == Announcement.Kind.Notice
            when {
                !complete -> notice(Ditto3dStrings.statusImportedWithoutNodes(file.name))
                !hasNotice -> announce(Ditto3dStrings.statusImportedFile(file.name))
            }
        }.onFailure { failure ->
            if (failure !is Exception || failure is CancellationException) throw failure
            noticeFailure(Ditto3dStrings.statusImportFailed(failure.message ?: file.name))
        }
    }
}
