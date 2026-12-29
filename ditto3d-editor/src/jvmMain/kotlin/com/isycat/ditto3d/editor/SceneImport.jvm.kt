package com.isycat.ditto3d.editor

import com.isycat.ditto3d.viewport.PbrTextureSet
import com.isycat.ditto3d.viewport.PictureFile
import com.isycat.ditto3d.viewport.PicturesBeside
import com.isycat.ditto3d.viewport.Texture2D
import com.isycat.ditto3d.viewport.decodePng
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

internal actual suspend fun openSceneFile(context: DocumentContext, file: FilePath) = readSceneFileBytes(context, file).asSource()

internal actual suspend fun discoverSceneTextures(file: FilePath, materialNames: List<String>): List<PicturesBeside> =
    withContext(Dispatchers.IO) { PbrTextureSet.discoverMaterialSlots(file.path, materialNames) }

internal actual suspend fun decodePicture(file: PictureFile): Texture2D? = withContext(Dispatchers.IO) {
    Texture2D.decodePng(file) ?: Ditto3dImageCodec.decodeTexture2D(file)
}

internal actual suspend fun encodePng(texture: Texture2D): ByteArray? = withContext(Dispatchers.Default) {
    Ditto3dImageCodec.encodeTextureToPng(texture)
}
