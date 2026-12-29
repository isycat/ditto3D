package com.isycat.ditto3d.program

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.jetbrains.skia.Image
import toolkit.files.FilePath
import toolkit.files.Product
import toolkit.files.programDirectory
import toolkit.files.systemFiles
import toolkit.shell.ChildProcess

/** Twice the size of a start page tile, for sharp pictures on dense screens. */
private const val PICTURE_SIZE = "464x260"
private const val HASH_RADIX = 16
private const val MOST_KEPT = 24

/**
 * Pictures of recent files for the start page. Another run of this program draws each one, as it does for the file
 * manager, so that a large or broken file can't slow or stop the window. They are kept until the file changes.
 */
internal object RecentPictures {
    private val oneAtATime = Mutex()
    private val directory: FilePath get() = Product.home().resolve("recent-pictures")

    suspend fun of(file: FilePath): ImageBitmap? = withContext(Dispatchers.IO) {
        try {
            oneAtATime.withLock { pictureOf(file) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null // A file that can't be drawn shows its icon instead.
        }
    }

    private suspend fun pictureOf(file: FilePath): ImageBitmap? {
        val modified = systemFiles.modified(file) ?: return null
        val kept = directory.resolve("${file.text.hashCode().toUInt().toString(HASH_RADIX)}-${modified.toString(HASH_RADIX)}.png")
        if (systemFiles.kind(kept) == null) {
            systemFiles.makeDirectories(directory)
            if (!draw(file, kept)) return null
            dropOld()
        }
        val image = Image.makeFromEncoded(systemFiles.read(kept))
        return try {
            image.toComposeImageBitmap()
        } finally {
            image.close()
        }
    }

    private fun draw(file: FilePath, to: FilePath): Boolean {
        val program = ownProgram() ?: return false
        val run = ChildProcess.start(listOf(program, "--thumbnail", file.text, to.text, PICTURE_SIZE)) ?: return false
        return try {
            run.waitFor() == 0
        } finally {
            run.close()
        }
    }

    private suspend fun dropOld() {
        systemFiles.entries(directory).sortedByDescending { it.modified }.drop(MOST_KEPT).forEach { systemFiles.delete(it.path) }
    }
}

/** The file this program runs from. */
internal expect fun ownProgram(): String?
