package com.isycat.ditto3d.editor

import com.isycat.ditto3d.viewport.PictureFile
import com.isycat.ditto3d.viewport.PicturesBeside
import com.isycat.ditto3d.viewport.Texture2D
import com.isycat.editormodule.extension.DocumentContext
import toolkit.files.FilePath

internal actual suspend fun readSceneFileBytes(context: DocumentContext, file: FilePath): ByteArray = context.files.read(file)

internal actual suspend fun openSceneFile(context: DocumentContext, file: FilePath) = context.files.read(file).asSource()

// The file input grants access to the selected document alone, with no sibling directory handle.
internal actual suspend fun discoverSceneTextures(file: FilePath, materialNames: List<String>): List<PicturesBeside> = emptyList()

internal actual suspend fun decodePicture(file: PictureFile): Texture2D? =
    WebPlatformImageCodec.decode(file.bytes, file.name)?.let { Texture2D(it.width, it.height, it.argb, file = file) }

internal actual suspend fun encodePng(texture: Texture2D): ByteArray? =
    WebPlatformImageCodec.encodePng(texture.width, texture.height, texture.pixels)
