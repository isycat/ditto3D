package com.isycat.ditto3d.editor

/** A MaterialX document or one of its textures. [path] starts at the folder of the document. */
internal class MaterialXFile(val path: String, val bytes: ByteArray)

/** Takes apart what the kernel gives for a file: the length of its path, the path, and the file itself. */
internal fun materialXFile(data: ByteArray): MaterialXFile? {
    if (data.isEmpty()) return null
    val length = (0 until Int.SIZE_BYTES).sumOf { (data[it].toInt() and BYTE_MASK) shl (it * Byte.SIZE_BITS) }
    val start = Int.SIZE_BYTES + length
    return MaterialXFile(data.decodeToString(Int.SIZE_BYTES, start), data.copyOfRange(start, data.size))
}

/**
 * File [index] of the MaterialX document `<name>.mtlx`, which has a material for every material slot of the mesh, or null
 * after the last one. The document comes first, then its textures, whose paths are in [folder] unless that is empty. A mesh
 * without paint has none.
 */
internal expect suspend fun Ditto3dPaintController.exportMaterialXFile(
    meshId: Long,
    name: String,
    folder: String,
    index: Int,
): MaterialXFile?

/** Whether an exported file can have a folder beside it. A browser downloads every file to the same place. */
internal expect val exportsHaveFolders: Boolean

/** Gives the files to [save] one at a time, because the textures can be large, and returns how many there are. */
internal suspend fun Ditto3dPaintController.saveMaterialXFiles(
    meshId: Long,
    name: String,
    folder: String,
    save: suspend (MaterialXFile) -> Unit,
): Int {
    var count = 0
    while (true) {
        save(exportMaterialXFile(meshId, name, folder, count) ?: return count)
        count++
    }
}

/** What a MaterialX document gives for a fill layer, which has one value per channel. */
internal class MaterialXFill(val xml: String, val unreadTextures: List<String>)

/**
 * Finds the inputs of the first surface that read a texture. Documents from ditto3D also hold the average of each of them,
 * in an attribute that is not part of MaterialX, whose readers skip it.
 */
internal fun readMaterialXFill(document: String): MaterialXFill {
    val start = document.indexOf("<open_pbr_surface")
    val end = document.indexOf("</open_pbr_surface>", start.coerceAtLeast(0))
    if (start < 0 || end < 0) return MaterialXFill(document, emptyList())
    val surface = document.substring(start, end)
    val unread = CONNECTED_INPUT.findAll(surface).map { it.groupValues[1] }.toList()
    return MaterialXFill(document.replaceRange(start, end, STORED_AVERAGE.replace(surface, "value=\"$1\"")), unread)
}

private val STORED_AVERAGE = Regex("""(?:nodename|nodegraph)="\w+"(?: output="\w+")? ditto3d_average="([^"]*)"""")
private val CONNECTED_INPUT = Regex("""<input\b(?=[^>]*\s(?:nodename|nodegraph)=)[^>]*?\sname="(\w+)"""")
private const val BYTE_MASK = 0xFF
