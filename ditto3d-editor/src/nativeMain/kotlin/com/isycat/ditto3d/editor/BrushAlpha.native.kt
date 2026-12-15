package com.isycat.ditto3d.editor

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import toolkit.files.FilePath

internal actual suspend fun readBrushAlpha(doc: Ditto3dDocument, file: FilePath): DecodedBrushAlpha? = withContext(Dispatchers.IO) {
    val bytes = runCatching { doc.context.files.read(file) }.getOrNull() ?: return@withContext null
    NativeImageCodec.decodeBrushAlpha(bytes, file.name)
}
