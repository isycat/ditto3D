@file:OptIn(ExperimentalWasmJsInterop::class)

package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.PlatformFileBridge
import com.isycat.ditto3d.core.await
import com.isycat.ditto3d.core.toBytes
import com.isycat.ditto3d.core.toJsBytes

object WebPlatformFileBridge : PlatformFileBridge {
    override suspend fun pickImportFile(extensions: List<String>): Pair<String, ByteArray>? {
        val accept = extensions.joinToString(",") { "." + it.trimStart('.') }
        val file = browserFiles.pick(accept).await<PickedFile?>() ?: return null
        return file.name to browserFiles.read(file).await<JsAny>().toBytes()
    }

    override suspend fun saveExportFile(suggestedName: String, bytes: ByteArray): Boolean {
        browserFiles.download(suggestedName, bytes.toJsBytes())
        return true
    }
}
