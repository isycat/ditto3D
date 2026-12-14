package com.isycat.ditto3d.editor

import com.isycat.ditto3d.viewport.PbrTextureSet
import com.isycat.editormodule.extension.DocumentContext
import toolkit.files.FilePath

internal actual suspend fun readSceneFileBytes(context: DocumentContext, file: FilePath): ByteArray = context.files.read(file)

// The file input grants access to the selected document alone, with no sibling directory handle.
internal actual suspend fun discoverSceneTextures(file: FilePath, materialNames: List<String>): List<PbrTextureSet> = emptyList()
