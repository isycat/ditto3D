@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.ditto3d.editor

import com.isycat.editormodule.host.systemHost
import kotlinx.cinterop.toKString
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import platform.posix.getenv
import toolkit.files.FileKind
import toolkit.files.FilePath

private fun nativeHomeDir(): String = getenv("HOME")?.toKString()?.takeIf { it.isNotBlank() }
    ?: getenv("USERPROFILE")?.toKString()?.takeIf { it.isNotBlank() }
    ?: "."

internal fun ditto3dHomeFile(vararg parts: String): FilePath =
    FilePath.of((listOf(nativeHomeDir().trimEnd('/', '\\'), ".ditto3d") + parts).joinToString("/"))

private val SettingsFile.path: FilePath get() = ditto3dHomeFile("$fileName.json")

internal actual suspend fun readSavedSettings(file: SettingsFile): Map<String, String> = withContext(Dispatchers.IO) {
    if (systemHost.files.kind(file.path) != FileKind.FILE) return@withContext emptyMap()
    runCatching { Json.decodeFromString<Map<String, String>>(systemHost.files.read(file.path).decodeToString()) }
        .getOrDefault(emptyMap())
}

internal actual suspend fun writeSavedSettings(file: SettingsFile, properties: Map<String, String>) = withContext(Dispatchers.IO) {
    systemHost.files.write(file.path, Json.encodeToString(properties).encodeToByteArray())
}
