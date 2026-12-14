package com.isycat.ditto3d.editor

import com.isycat.ditto3d.viewport.PbrTextureSet
import com.isycat.ditto3d.viewport.discoverMaterialSlots
import com.isycat.editormodule.extension.DocumentContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import toolkit.files.FilePath
import toolkit.files.path
import java.nio.file.Files

internal actual suspend fun readSceneFileBytes(context: DocumentContext, file: FilePath): ByteArray = withContext(Dispatchers.IO) {
    if (file.extension.equals("3mf", ignoreCase = true) && Files.isRegularFile(file.path)) ByteArray(0) else context.files.read(file)
}

internal actual suspend fun discoverSceneTextures(file: FilePath, materialNames: List<String>): List<PbrTextureSet> =
    withContext(Dispatchers.IO) { PbrTextureSet.discoverMaterialSlots(file.path, materialNames) }
