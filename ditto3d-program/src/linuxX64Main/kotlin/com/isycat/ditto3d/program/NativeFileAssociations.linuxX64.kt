@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.ditto3d.program

import kotlinx.cinterop.toKString
import kotlinx.coroutines.runBlocking
import platform.posix.chmod
import platform.posix.getenv
import toolkit.appshell.nativeLauncherFile
import toolkit.files.FilePath
import toolkit.files.programDirectory
import toolkit.files.systemFiles
import toolkit.shell.ChildProcess

private const val DOC_ICON_NAME = "ditto3d-ditto3d-document"
private const val HELPER_NAME = "toolkit-thumbnailer"
private const val EXEC_MODE = 0x1EDu // 0755

internal actual fun ensureNativeFileAssociations() {
    runCatching { registerLinuxAssociations() }
}

private fun registerLinuxAssociations() {
    val progDir = programDirectory() ?: return
    // The file that was started, not the copy that it unpacks. None in a build directory.
    val launcher = nativeLauncherFile()?.text ?: return
    val home = getenv("HOME")?.toKString()?.takeIf { it.isNotBlank() } ?: return
    val data = getenv("XDG_DATA_HOME")?.toKString()?.takeIf { it.isNotBlank() } ?: "$home/.local/share"
    val stampPath = FilePath.of("$data/ditto/ditto3d-assoc-stamp.txt")
    val existing = runCatching { runBlocking { systemFiles.read(stampPath).decodeToString() } }.getOrNull()
    if (existing == launcher) return

    val docPng = runCatching { runBlocking { systemFiles.read(progDir.resolve("ditto3d-doc.png")) } }.getOrNull()
    if (docPng != null) {
        runBlocking { systemFiles.write(FilePath.of("$data/icons/hicolor/512x512/mimetypes/$DOC_ICON_NAME.png"), docPng) }
        runQuiet(listOf("gtk-update-icon-cache", "-f", "-t", "$data/icons/hicolor"))
    }
    val appPng = runCatching { runBlocking { systemFiles.read(progDir.resolve("ditto3d.png")) } }.getOrNull()
    if (appPng != null) {
        runBlocking { systemFiles.write(FilePath.of("$data/icons/hicolor/512x512/apps/ditto3d-ditto3d.png"), appPng) }
    }
    val helperDst = FilePath.of("$data/ditto/$HELPER_NAME")
    val helperBytes = runCatching { runBlocking { systemFiles.read(progDir.resolve(HELPER_NAME)) } }.getOrNull()
    val helperPath = if (helperBytes != null) {
        runBlocking { systemFiles.write(helperDst, helperBytes) }
        chmod(helperDst.text, EXEC_MODE)
        helperDst.text
    } else {
        null
    }

    val mimeXml = mimeTypes(hasIcon = docPng != null)
    runBlocking { systemFiles.write(FilePath.of("$data/mime/packages/ditto3d-ditto3d.xml"), mimeXml.encodeToByteArray()) }
    runQuiet(listOf("update-mime-database", "$data/mime"))

    val mimes = Ditto3dFiles.fileTypes.joinToString(";", postfix = ";") { it.mimeType }
    val thumb = thumbnailerEntry(launcher, helperPath, mimes)
    runBlocking { systemFiles.write(FilePath.of("$data/thumbnailers/ditto3d-ditto3d.thumbnailer"), thumb.encodeToByteArray()) }

    val desktop = listOf(
        "[Desktop Entry]",
        "Type=Application",
        "Name=ditto3D",
        "Exec=\"$launcher\" %f",
        "Icon=ditto3d-ditto3d",
        "MimeType=$mimes",
        "Terminal=false",
        "Categories=Graphics;3DGraphics;",
        "",
    ).joinToString("\n")
    runBlocking { systemFiles.write(FilePath.of("$data/applications/ditto3d-ditto3d.desktop"), desktop.encodeToByteArray()) }
    runQuiet(listOf("update-desktop-database", "$data/applications"))
    for (type in Ditto3dFiles.fileTypes) {
        runQuiet(listOf("xdg-mime", "default", "ditto3d-ditto3d.desktop", type.mimeType))
    }
    runBlocking { systemFiles.write(stampPath, launcher.encodeToByteArray()) }
}

/** The shared-mime-info package that names ditto3D's file types. */
private fun mimeTypes(hasIcon: Boolean): String = buildString {
    append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
    append("<mime-info xmlns=\"http://www.freedesktop.org/standards/shared-mime-info\">\n")
    for (type in Ditto3dFiles.fileTypes) {
        append("  <mime-type type=\"").append(type.mimeType).append("\">\n")
        append("    <comment>").append(type.description).append("</comment>\n")
        if (hasIcon) append("    <icon name=\"").append(DOC_ICON_NAME).append("\"/>\n")
        append("    <glob pattern=\"*.").append(type.extension).append("\"/>\n")
        append("  </mime-type>\n")
    }
    append("</mime-info>\n")
}

private fun thumbnailerEntry(launcher: String, helperPath: String?, mimes: String): String = buildString {
    append("[Thumbnailer Entry]\n")
    if (helperPath != null) {
        append("TryExec=").append(helperPath).append('\n')
        append("Exec=\"").append(helperPath).append("\" \"").append(launcher).append("\" %i %o %s\n")
    } else {
        append("TryExec=").append(launcher).append('\n')
        append("Exec=\"").append(launcher).append("\" --thumbnail %i %o %s\n")
    }
    append("MimeType=").append(mimes).append('\n')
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
