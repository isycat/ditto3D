@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.ditto3d.program

import kotlinx.cinterop.toKString
import kotlinx.coroutines.runBlocking
import platform.posix.getenv
import toolkit.files.FilePath
import toolkit.files.programDirectory
import toolkit.files.systemFiles
import toolkit.shell.ChildProcess

private const val LSREGISTER =
    "/System/Library/Frameworks/CoreServices.framework/Frameworks/LaunchServices.framework/Support/lsregister"
private const val PLUGINKIT = "/usr/bin/pluginkit"

internal actual fun ensureNativeFileAssociations() {
    runCatching { registerMacAssociations() }
}

private fun registerMacAssociations() {
    val progDir = programDirectory() ?: return
    val bundle = generateSequence(progDir) { it.parent }.firstOrNull { it.name.endsWith(".app") } ?: return
    val home = getenv("HOME")?.toKString()?.takeIf { it.isNotBlank() } ?: return
    val stampPath = FilePath.of("$home/Library/Caches/ditto/ditto3d-mac-assoc.txt")
    val existing = runCatching { runBlocking { systemFiles.read(stampPath).decodeToString() } }.getOrNull()
    if (existing == bundle.text) return

    runQuiet(listOf(LSREGISTER, "-f", bundle.text))
    val appex = bundle.resolve("Contents/PlugIns/ditto3DThumbnailer.appex")
    runQuiet(listOf(PLUGINKIT, "-a", appex.text))
    runBlocking { systemFiles.write(stampPath, bundle.text.encodeToByteArray()) }
}

private fun runQuiet(cmd: List<String>) {
    runCatching {
        ChildProcess.start(cmd)?.let { proc ->
            try {
                proc.waitFor()
            } finally {
                proc.close()
            }
        }
    }
}
