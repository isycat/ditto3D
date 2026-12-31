package com.isycat.ditto3d.program

import com.isycat.editormodule.Log
import kotlinx.coroutines.runBlocking
import platform.posix.getpid
import toolkit.crash.Crashes
import toolkit.files.FileKind
import toolkit.files.FilePath
import toolkit.files.Product
import toolkit.files.programDirectory
import toolkit.files.systemFiles

private const val REPORT = "report.txt"
private const val THREADS = "threads.txt"
private const val SEEN = ".seen"

/** What a report holds once it was completed. */
private const val COMPLETED = "\nWhat its log said last:\n"
private const val LAST_LINES = 60
private const val REPORTS_KEPT = 30

/** The name of the note that a run renews every second. A killed run says nothing else about when it ended. */
internal const val LAST_SIGN = "last sign of life"
private val LAST_SIGN_IN_REPORT = Regex("""$LAST_SIGN:\s+(\S+ \S+)""")
private val TIME_IN_REPORT = Regex("""\ntime: (\S+ \S+)""")

/** When the run ended that [report] is about, in seconds since 1970. */
internal fun endIn(report: String): Long? =
    listOf(LAST_SIGN_IN_REPORT, TIME_IN_REPORT).firstNotNullOfOrNull { it.find(report)?.groupValues?.get(1)?.let(::secondsOf) }

/** A report's directory is `<date>-<time>-<process>-<kind>`. */
private val REPORT_NAME = Regex("""\d{8}-\d{6}-(\d+)-.+""")

/** The reports that earlier runs left. */
internal object EarlierRuns {
    /** Adds to each new report what the run's log and Windows say about it, and lets the oldest reports go that were seen. */
    suspend fun complete(log: Log) {
        for (report in Crashes.unseen()) {
            runCatching { complete(report) }.onFailure { log.warning("$report could not be completed", it.message) }
        }
        runCatching { removeOldest() }
    }

    private suspend fun complete(report: FilePath) {
        val file = report.resolve(REPORT)
        val text = Crashes.text(report)
        if (COMPLETED in text) return
        val pid = processOf(report) ?: return
        val notes = endIn(text)?.let { systemNotesOn(pid, it) }.orEmpty()
        val others = reportsOf(pid).filter { it != report }
        val said = lastLines(logOf(pid))
        val more = buildString {
            if (notes.isNotEmpty()) append("\nWhat Windows wrote down:\n")
            notes.forEach { append("  ").append(it).append('\n') }
            if (others.isNotEmpty()) append("\nOther reports of the same process:\n")
            others.forEach { append("  ").append(it.name).append(": ").append(headline(it)).append('\n') }
            append(COMPLETED)
            said.forEach { append("  ").append(it).append('\n') }
        }
        systemFiles.write(file, (text + more).encodeToByteArray())
        // Another build has its functions in other places.
        if (BuildFacts.DESCRIPTION in text) (others + report).forEach { nameFunctions(it) }
    }

    private fun processOf(report: FilePath): Long? = REPORT_NAME.matchEntire(report.name)?.groupValues?.get(1)?.toLongOrNull()

    /** All reports of a process [pid], the oldest first. */
    private suspend fun reportsOf(pid: Long): List<FilePath> =
        Crashes.directory?.let { systemFiles.entries(it) }.orEmpty().map { it.path }.filter { processOf(it) == pid }.sortedBy { it.name }

    private fun headline(report: FilePath): String = Crashes.text(report).lineSequence().first().substringAfter(": ")

    /** Puts the names of the functions into the stacks of a [report] that this very build wrote. */
    suspend fun nameFunctions(report: FilePath) {
        val directory = programDirectory() ?: return
        // The one file that is released for Windows runs the program as a library.
        val program = listOf("dll", "exe").map { directory.resolve("${Ditto3dNativeBrand.PROGRAM}.$it") }
            .firstOrNull { systemFiles.kind(it) == FileKind.FILE } ?: return
        val files = listOf(REPORT, THREADS).map(report::resolve).filter { systemFiles.kind(it) == FileKind.FILE }
        val texts = files.associateWith { systemFiles.read(it).decodeToString() }
            .filterValues { ProgramSymbols.missingIn(it, program.name) }
        if (texts.isEmpty()) return
        val size = systemFiles.size(program) ?: return
        val symbols = ProgramSymbols.of(program.name, size) { from, length -> systemFiles.read(program, from, length) } ?: return
        for ((file, text) in texts) systemFiles.write(file, symbols.name(text).encodeToByteArray())
    }

    /** The newest log of an earlier process [pid]. Its name ends in that number and one drawn by lot, or in older versions in that number alone. */
    private suspend fun logOf(pid: Long): FilePath? {
        val ofRun = Regex(".*-$pid(-[0-9a-f]+)?\\.log")
        val logs = Product.home().resolve(Ditto3dNativeBrand.ID).resolve("logs")
        if (systemFiles.kind(logs) != FileKind.DIRECTORY) return null
        return systemFiles.entries(logs).map { it.path }.filter { it.name.matches(ofRun) }
            .sortedByDescending { it.name }.drop(if (pid == getpid().toLong()) 1 else 0).firstOrNull()
    }

    private suspend fun lastLines(log: FilePath?): List<String> {
        val text = log?.let { systemFiles.read(it).decodeToString() }?.trimEnd().orEmpty()
        return if (text.isEmpty()) listOf("(nothing)") else text.lines().takeLast(LAST_LINES)
    }

    private suspend fun removeOldest() {
        val root = Crashes.directory ?: return
        val seen = systemFiles.entries(root).map { it.path }
            .filter { REPORT_NAME.matches(it.name) && systemFiles.kind(it.resolve(SEEN)) != null }
        for (old in seen.sortedByDescending { it.name }.drop(REPORTS_KEPT)) {
            for (entry in systemFiles.entries(old)) systemFiles.delete(entry.path)
            systemFiles.delete(old)
        }
    }

    /** Adds [text] to a report that this run wrote. */
    fun append(report: FilePath, text: String) {
        runCatching {
            val file = systemFiles.appending(report.resolve(REPORT))
            file.append(text)
            file.close()
        }
    }
}
