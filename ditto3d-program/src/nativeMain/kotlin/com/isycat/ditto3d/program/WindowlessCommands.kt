@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.ditto3d.program

import androidx.compose.ui.unit.IntSize
import com.isycat.ditto3d.core.ViewPreset
import com.isycat.ditto3d.editor.WindowlessScene
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.kernel.GlbTextureFormat
import kotlinx.coroutines.runBlocking
import platform.posix.fflush
import platform.posix.fprintf
import platform.posix.stderr
import toolkit.files.Disk
import toolkit.files.FilePath
import toolkit.files.systemFiles

private const val CONVERT = "--convert"
private const val RENDER = "--render"
private const val OBJECT = "--object"
private const val TEXTURES = "--textures"
private const val VIEW = "--view"
private const val DEFAULT_EDGE = 1024
private const val DONE = 0
private const val FAILED = 1
private const val MISUSED = 2

/** The longest edge that every graphics device can draw with room for the rest of the frame. */
private val PICTURE_EDGES = 16..4096

private val TEXTURE_FORMATS = mapOf("webp" to GlbTextureFormat.Webp, "png" to GlbTextureFormat.Png, "jpg" to GlbTextureFormat.Jpeg)

/** Fluent puts these around names, so that a window can mix scripts. A console shows them as signs of their own. */
private const val ISOLATES = "\u2068\u2069"

/** Makes the parent's console, if there is one, show what a program with windows writes to its error stream. */
internal expect fun writeToConsole()

/**
 * What ditto3D does from a command line without a window: `--convert <input> <output>` writes any file that it opens in any
 * format that it writes, and `--render <input> <picture.png>` draws it.
 */
internal object WindowlessCommands {
    fun areRequested(args: Array<String>): Boolean = args.firstOrNull() in setOf(CONVERT, RENDER)

    /** Does what [args] ask for and returns the exit code, or null when they ask for the program itself. */
    fun handleIfRequested(args: Array<String>, say: (String) -> Unit = ::sayOnErrorStream): Int? {
        val (usage, command) = when (args.firstOrNull()) {
            CONVERT -> Ditto3dStrings.commandConvertUsage(TEXTURE_FORMATS.keys.joinToString("|")) to conversion(args.drop(1))
            RENDER -> Ditto3dStrings.commandRenderUsage(ViewPreset.entries.joinToString("|") { it.word }) to rendering(args.drop(1))
            else -> return null
        }
        if (command == null) {
            say(usage)
            return MISUSED
        }
        return runCatching { runBlocking { command() } }.fold(
            onSuccess = { DONE },
            onFailure = { failure ->
                if (failure !is Exception) throw failure
                say(failure.message?.takeIf { it.isNotBlank() } ?: Ditto3dStrings.commandFailed(failure.toString()))
                FAILED
            },
        )
    }

    private fun conversion(args: List<String>): (suspend () -> Unit)? {
        val (words, options) = args.split(OBJECT, TEXTURES) ?: return null
        if (words.size != 2) return null
        val (input, output) = words.map(::pathOf)
        val textures = TEXTURE_FORMATS[options[TEXTURES]?.lowercase() ?: "webp"] ?: return null
        val extension = output.extension.lowercase()
        val meaningless = when (extension) {
            "ditto3d" -> options.isNotEmpty()
            "glb" -> false
            else -> TEXTURES in options
        }
        if (meaningless) return null
        return {
            // Before a large file is read for nothing.
            check(extension in WindowlessScene.WRITES) {
                Ditto3dStrings.commandCannotWrite(output.name, WindowlessScene.WRITES.joinToString())
            }
            WindowlessScene.use(input) { it.save(output, options[OBJECT], textures) }
        }
    }

    private fun rendering(args: List<String>): (suspend () -> Unit)? {
        val (words, options) = args.split(VIEW) ?: return null
        if (words.size !in 2..3) return null
        val (input, output) = words.map(::pathOf)
        val size = if (words.size == 2) IntSize(DEFAULT_EDGE, DEFAULT_EDGE) else pictureSize(words.last())
        val viewName = options[VIEW]?.lowercase()
        val view = if (viewName == null) ViewPreset.Iso else ViewPreset.entries.firstOrNull { it.word == viewName }
        if (size == null || view == null || !output.extension.equals("png", ignoreCase = true)) return null
        return {
            val png = WindowlessScene.use(input) { it.picture(size, view) }
            systemFiles.write(output, png)
        }
    }

    /** "1024" for a square, or "1920x1080". */
    private fun pictureSize(text: String): IntSize? {
        val edges = text.lowercase().split('x').map { edge -> edge.toIntOrNull()?.takeIf { it in PICTURE_EDGES } ?: return null }
        return if (edges.size <= 2) IntSize(edges.first(), edges.last()) else null
    }

    private val ViewPreset.word get() = name.lowercase()

    private fun pathOf(text: String): FilePath = Disk.absolute(FilePath.of(text))

    /** The other words, and what follows each of [options] that is there. Null when nothing does or there is another option. */
    private fun List<String>.split(vararg options: String): Pair<List<String>, Map<String, String>>? {
        val places = options.map(::indexOf).filter { it >= 0 }
        val values = places.associate { this[it] to (getOrNull(it + 1) ?: return null) }
        val words = filterIndexed { at, _ -> at !in places && at - 1 !in places }
        return if (words.any { it.startsWith("--") }) null else words to values
    }
}

private fun sayOnErrorStream(text: String) {
    writeToConsole()
    fprintf(stderr, "%s\n", text.filterNot { it in ISOLATES })
    fflush(stderr)
}
