@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.ProjectSource
import com.isycat.ditto3d.viewport.PbrTextureSet
import com.isycat.ditto3d.viewport.PictureFile
import com.isycat.ditto3d.viewport.PicturesBeside
import com.isycat.ditto3d.viewport.Texture2D
import com.isycat.editormodule.extension.DocumentContext
import com.isycat.editormodule.host.systemHost
import kotlinx.cinterop.pointed
import kotlinx.cinterop.toKString
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import platform.posix.closedir
import platform.posix.opendir
import platform.posix.readdir
import toolkit.files.FileKind
import toolkit.files.FilePath

internal actual suspend fun readSceneFileBytes(context: DocumentContext, file: FilePath): ByteArray = withContext(Dispatchers.IO) {
    context.files.read(file)
}

internal actual suspend fun openSceneFile(context: DocumentContext, file: FilePath): ProjectSource = withContext(Dispatchers.IO) {
    val size = if (file.extension.equals("ditto3d", ignoreCase = true)) context.files.size(file) else null
    if (size != null) FileSource(context.files, file, size) else context.files.read(file).asSource()
}

internal actual suspend fun discoverSceneTextures(file: FilePath, materialNames: List<String>): List<PicturesBeside> =
    withContext(Dispatchers.IO) {
        val dir = file.parent
        val imageNames = if (dir != null && systemHost.files.kind(dir) == FileKind.DIRECTORY) listDirectoryImages(dir.text) else emptyList()
        if (dir == null || imageNames.isEmpty()) return@withContext emptyList()
        val dirPrefix = dir.text.trimEnd('/', '\\')
        val rawByName = LinkedHashMap<String, ByteArray>()
        for (imgName in imageNames) {
            runCatching { systemHost.files.read(FilePath.of("$dirPrefix/$imgName")) }.getOrNull()?.let { rawByName[imgName] = it }
        }
        PbrTextureSet.discoverMaterialSlots(file.name, rawByName.keys.toList(), materialNames) { imgName ->
            rawByName[imgName]?.let { NativeImageCodec.decodeTexture2D(PictureFile(imgName, it)) }
        }
    }

internal actual suspend fun decodePicture(file: PictureFile): Texture2D? = withContext(Dispatchers.IO) {
    NativeImageCodec.decodeTexture2D(file)
}

internal actual suspend fun encodePng(texture: Texture2D): ByteArray? = withContext(Dispatchers.Default) {
    NativeImageCodec.encodeTextureToPng(texture)
}

private fun listDirectoryImages(dirPath: String): List<String> {
    val handle = opendir(dirPath) ?: return emptyList()
    val result = ArrayList<String>()
    try {
        while (true) {
            val entry = readdir(handle) ?: break
            val name = entry.pointed.d_name.toKString()
            val ext = name.substringAfterLast('.', "").lowercase()
            if (name != "." && name != ".." && ext in IMAGE_EXTENSIONS) {
                result.add(name)
            }
        }
    } finally {
        closedir(handle)
    }
    return result
}

private val IMAGE_EXTENSIONS = setOf("png", "webp", "tga", "jpg", "jpeg", "bmp")
