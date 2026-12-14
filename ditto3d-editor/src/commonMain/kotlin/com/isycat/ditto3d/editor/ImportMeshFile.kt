package com.isycat.ditto3d.editor

import com.isycat.ditto3d.i18n.Ditto3dStrings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

internal fun SceneEditorDocument.importMeshFile() {
    context.scope.launch {
        val file = Ditto3dHostHooks.onPickImportFile?.invoke() ?: return@launch
        runCatching {
            loadBytesSync(file.extension, file.nameWithoutExtension, readSceneFileBytes(context, file), sourcePath = file)
        }.onSuccess {
            announce(Ditto3dStrings.statusImportedFile(file.name))
        }.onFailure { failure ->
            if (failure !is Exception || failure is CancellationException) throw failure
            announce(Ditto3dStrings.statusImportFailed(failure.message ?: file.name))
        }
    }
}
