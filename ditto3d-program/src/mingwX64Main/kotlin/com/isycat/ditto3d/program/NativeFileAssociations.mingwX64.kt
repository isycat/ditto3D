@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.ditto3d.program

import kotlinx.cinterop.allocArray
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.toKString
import kotlinx.coroutines.runBlocking
import platform.posix.getenv
import platform.windows.GetModuleFileNameW
import platform.windows.MAX_PATH
import platform.windows.SHCNE_ASSOCCHANGED
import platform.windows.SHCNF_IDLIST
import platform.windows.SHChangeNotify
import platform.windows.WCHARVar
import toolkit.files.FilePath
import toolkit.files.programDirectory
import toolkit.files.systemFiles
import toolkit.shell.ChildProcess

private const val THUMB_CLSID = "{D1770A01-7468-4D62-9A50-697379636174}"
private const val THUMB_SHELLEX = "{e357fccd-a995-4576-b01f-234630154e96}"
private const val DOC_ICON_NAME = "ditto3d-doc.ico"
private const val THUMB_DLL_NAME = "toolkit-thumbnailer.dll"
private const val UTF16_BOM_LO = 0xFF
private const val UTF16_BOM_HI = 0xFE
private const val BYTE_MASK = 0xFF
private const val BYTE_SHIFT = 8

internal actual fun ensureNativeFileAssociations() {
    runCatching { registerWindowsAssociations() }
}

private fun registerWindowsAssociations() {
    val exePath = currentExePath() ?: return
    val progDir = programDirectory() ?: return
    val localAppData = getenv("LOCALAPPDATA")?.toKString()?.takeIf { it.isNotBlank() } ?: return
    val dittoDir = "$localAppData\\ditto"
    val installedIcon = copyStableAsset(progDir.resolve(DOC_ICON_NAME), FilePath.of("$dittoDir\\icons\\$DOC_ICON_NAME"))
    val installedDll = copyStableAsset(progDir.resolve(THUMB_DLL_NAME), FilePath.of("$dittoDir\\shell\\$THUMB_DLL_NAME"))
    val iconPath = installedIcon?.text ?: exePath
    val stampPath = FilePath.of("$dittoDir\\ditto3d-assoc-stamp.txt")
    val desiredStamp = "$exePath|$iconPath|${installedDll?.text.orEmpty()}"
    val existing = runCatching { runBlocking { systemFiles.read(stampPath).decodeToString() } }.getOrNull()
    if (existing == desiredStamp) return

    val regContent = buildWindowsRegFile(exePath, iconPath, installedDll?.text)
    val tmpReg = FilePath.of("$dittoDir\\ditto3d-assoc.reg")
    runBlocking { systemFiles.write(tmpReg, encodeUtf16LeBom(regContent)) }
    val sysRoot = getenv("SystemRoot")?.toKString()?.takeIf { it.isNotBlank() } ?: "C:\\Windows"
    val regExe = "$sysRoot\\System32\\reg.exe"
    val proc = ChildProcess.start(listOf(regExe, "import", tmpReg.text))
    val code = proc?.let {
        try {
            it.waitFor()
        } finally {
            it.close()
        }
    } ?: -1
    runCatching { runBlocking { systemFiles.delete(tmpReg) } }
    if (code == 0) {
        SHChangeNotify(SHCNE_ASSOCCHANGED.toInt(), SHCNF_IDLIST.toUInt(), null, null)
        runBlocking { systemFiles.write(stampPath, desiredStamp.encodeToByteArray()) }
    }
}

private fun currentExePath(): String? = memScoped {
    val buf = allocArray<WCHARVar>(MAX_PATH * 4)
    val n = GetModuleFileNameW(null, buf, (MAX_PATH * 4).toUInt()).toInt()
    if (n <= 0) null else buf.toKString()
}

private fun copyStableAsset(src: FilePath, dst: FilePath): FilePath? {
    val bytes = runCatching { runBlocking { systemFiles.read(src) } }.getOrNull() ?: return null
    val current = runCatching { runBlocking { systemFiles.read(dst) } }.getOrNull()
    if (current == null || !current.contentEquals(bytes)) {
        runCatching { runBlocking { systemFiles.write(dst, bytes) } }
    }
    return dst
}

private fun buildWindowsRegFile(exe: String, icon: String, dll: String?): String = buildString {
    fun q(v: String) = "\"" + v.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
    append("Windows Registry Editor Version 5.00\r\n")
    if (dll != null) {
        append("\r\n[HKEY_CURRENT_USER\\Software\\Classes\\CLSID\\$THUMB_CLSID]\r\n")
        append("@=\"ditto Thumbnail Provider\"\r\n")
        append("\"DisableProcessIsolation\"=dword:00000001\r\n")
        append("\r\n[HKEY_CURRENT_USER\\Software\\Classes\\CLSID\\$THUMB_CLSID\\InprocServer32]\r\n")
        append("@=").append(q(dll)).append("\r\n")
        append("\"ThreadingModel\"=\"Apartment\"\r\n")
    }
    for (type in Ditto3dFiles.fileTypes) {
        val ext = ".${type.extension}"
        val progId = "ditto3d.ditto3d.${type.extension}"
        append("\r\n[HKEY_CURRENT_USER\\Software\\Classes\\$ext]\r\n")
        append("@=").append(q(progId)).append("\r\n")
        append("\"Content Type\"=").append(q(type.mimeType)).append("\r\n")
        append("\r\n[HKEY_CURRENT_USER\\Software\\Classes\\$ext\\OpenWithProgids]\r\n")
        append(q(progId)).append("=\"\"\r\n")
        if (dll != null && type.thumbnail) {
            append("\r\n[HKEY_CURRENT_USER\\Software\\Classes\\$ext\\ShellEx\\$THUMB_SHELLEX]\r\n")
            append("@=").append(q(THUMB_CLSID)).append("\r\n")
        }
        append("\r\n[HKEY_CURRENT_USER\\Software\\Classes\\$progId]\r\n")
        append("@=").append(q(type.description)).append("\r\n")
        append("\r\n[HKEY_CURRENT_USER\\Software\\Classes\\$progId\\DefaultIcon]\r\n")
        append("@=").append(q("\"$icon\",0")).append("\r\n")
        append("\r\n[HKEY_CURRENT_USER\\Software\\Classes\\$progId\\shell\\open\\command]\r\n")
        append("@=").append(q("\"$exe\" \"%1\"")).append("\r\n")
        if (dll != null && type.thumbnail) {
            append("\r\n[HKEY_CURRENT_USER\\Software\\Classes\\$progId\\ThumbnailCommand]\r\n")
            append("@=").append(q("\"$exe\" --thumbnail \"%1\" \"%2\" %3")).append("\r\n")
        }
    }
}

private fun encodeUtf16LeBom(text: String): ByteArray {
    val out = ByteArray(2 + text.length * 2)
    out[0] = UTF16_BOM_LO.toByte()
    out[1] = UTF16_BOM_HI.toByte()
    for (i in text.indices) {
        val c = text[i].code
        out[2 + i * 2] = (c and BYTE_MASK).toByte()
        out[2 + i * 2 + 1] = ((c ushr BYTE_SHIFT) and BYTE_MASK).toByte()
    }
    return out
}
