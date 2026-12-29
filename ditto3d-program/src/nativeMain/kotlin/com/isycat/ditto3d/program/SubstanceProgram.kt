package com.isycat.ditto3d.program

import com.isycat.ditto3d.core.substance.SubstanceException
import com.isycat.ditto3d.core.substance.SubstanceReader
import com.isycat.ditto3d.core.substance.lengthAtStart
import com.isycat.ditto3d.core.substance.toLittleEndian
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import toolkit.files.FilePath
import toolkit.files.programDirectory
import toolkit.shell.ChildProcess
import kotlin.experimental.ExperimentalNativeApi

/**
 * Runs the reader of `.sbsar` files that lies beside this program (`substance/importer`), once for each question. It gets the
 * question's length, the question and the file, and answers with its steps and then the answer.
 */
internal class SubstanceProgram(private val program: FilePath) : SubstanceReader {
    override suspend fun ask(question: ByteArray, file: ByteArray, onStep: (done: Int, all: Int) -> Unit): ByteArray? = coroutineScope {
        val run = ChildProcess.start(listOf(program.text))
            ?: throw SubstanceException(SubstanceException.Reason.NoReader, "$program doesn't start")
        val answer = async(Dispatchers.IO) {
            try {
                val isAsked = listOf(question.size.toLittleEndian(), question, file).all { run.write(it, it.size) }
                run.closeInput()
                if (isAsked) readAnswer(run, onStep) else null
            } finally {
                run.end()
                run.waitFor()
                run.close()
            }
        }
        try {
            answer.await()
        } catch (cancelled: CancellationException) {
            run.end() // Reading then comes to its end.
            throw cancelled
        }
    }

    /** Null when the program ended early, as it does when a file asks for too much memory or time. */
    private fun readAnswer(run: ChildProcess, onStep: (Int, Int) -> Unit): ByteArray? {
        val output = Output(run)
        while (true) {
            when (output.take(1)?.single()?.toInt()) {
                STEP -> output.take(2 * Int.SIZE_BYTES)?.let { onStep(it.lengthAtStart(), it.lengthAtStart(Int.SIZE_BYTES)) }
                ANSWER -> return output.rest().takeIf { run.waitFor() == 0 }
                else -> return null
            }
        }
    }

    private class Output(private val run: ChildProcess) {
        private val chunk = ByteArray(CHUNK)
        private var used = 0
        private var filled = 0

        private fun fill(): Boolean {
            used = 0
            filled = run.read(chunk).coerceAtLeast(0)
            return filled > 0
        }

        fun take(count: Int): ByteArray? {
            val taken = ByteArray(count)
            for (at in 0 until count) {
                if (used == filled && !fill()) return null
                taken[at] = chunk[used++]
            }
            return taken
        }

        fun rest(): ByteArray {
            val parts = ArrayList<ByteArray>()
            do parts += chunk.copyOfRange(used, filled) while (fill())
            val whole = ByteArray(parts.sumOf { it.size })
            parts.fold(0) { at, part ->
                part.copyInto(whole, at)
                at + part.size
            }
            return whole
        }
    }

    companion object {
        private const val STEP = 1
        private const val ANSWER = 2
        private const val CHUNK = 1 shl 16

        /** The reader of this program. Null when the program doesn't know where it lies. */
        fun beside(): SubstanceProgram? {
            val name = if (isWindows) "ditto3d-substance.exe" else "ditto3d-substance"
            return programDirectory()?.resolve(name)?.let(::SubstanceProgram)
        }

        @OptIn(ExperimentalNativeApi::class)
        private val isWindows = Platform.osFamily == OsFamily.WINDOWS
    }
}
