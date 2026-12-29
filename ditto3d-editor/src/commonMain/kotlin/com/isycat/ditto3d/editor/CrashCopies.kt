package com.isycat.ditto3d.editor

import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.editormodule.extension.DocumentSnapshot
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import toolkit.files.FilePath
import toolkit.files.FileProblem
import toolkit.files.FileStore
import kotlin.concurrent.Volatile
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/** The copies of a scene with unsaved work that are kept against a crash. Each one replaces the one before it. */
internal class CrashCopies(private val doc: SceneEditorDocument) : DocumentSnapshot {
    private class Kept(val file: FilePath, val scene: SaveMark) {
        fun holds(scene: SaveMark, file: FilePath) = this.scene == scene && this.file == file
    }

    internal var time: TimeSource = TimeSource.Monotonic
    private val turn = Mutex()

    @Volatile private var kept: Kept? = null

    /** Since when the scene has had work that no copy holds, as far as [isDue] was asked. */
    private var lacking: TimeMark = time.markNow()
    private var lacks = false

    /** When the last copy was begun, whether or not it was finished. */
    @Volatile private var begun: TimeMark? = null

    /** How long an edit may hold up a copy before that counts as a failure, which the person is told about. */
    internal var patience: Duration = PATIENCE

    /** Whether the scene has had work that no copy holds for as long as it may, and no copy was tried in that time. */
    val isDue: Boolean get() = lacksFor(INTERVAL)

    /** A stroke puts the next copy off, but not for ever: it may have lost its end. */
    val isOverdue: Boolean get() = lacksFor(LONGEST)

    private fun lacksFor(limit: Duration): Boolean {
        val lacksNow = doc.dirty && kept?.scene != SaveMark(doc)
        if (lacksNow && !lacks) lacking = time.markNow()
        lacks = lacksNow
        val waited = minOf(lacking.elapsedNow(), begun?.elapsedNow() ?: Duration.INFINITE)
        return lacksNow && waited >= limit
    }

    override suspend fun write(files: FileStore, file: FilePath) {
        begun = time.markNow()
        turn.withLock { writeChanges(files, file) }
    }

    private suspend fun writeChanges(files: FileStore, file: FilePath) {
        if (kept?.holds(SaveMark(doc), file) == true && files.kind(file) != null) return
        var scene = SaveMark(doc)
        val taken = withTimeoutOrNull(patience) { doc.takeSettledProject { scene = SaveMark(doc) } }
            ?: throw FileProblem(Ditto3dStrings.crashCopyBusy())
        val project = taken.toFile()
        try {
            project.write(files, file)
        } finally {
            project.free()
        }
        kept = Kept(file, scene)
    }

    /** A copy is no save: the scene stays as unsaved as it was. */
    override fun savedAs(file: FilePath) = Unit

    companion object {
        val INTERVAL = 1.minutes
        private val LONGEST = 2.minutes
        private val PATIENCE = 2.minutes
    }
}
