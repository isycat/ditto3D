package com.isycat.ditto3d.core.exchange.hdf5

import com.isycat.ditto3d.core.ByteArraySource
import com.isycat.ditto3d.core.exchange.binary.UnreadableFileException
import kotlinx.coroutines.runBlocking
import java.util.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Reads containers that an ordinary HDF5 library wrote. `make.py` beside them makes them again. */
class Hdf5FileTest {
    private val containers = listOf("old", "new", "offset")

    private fun bytes(name: String): ByteArray =
        assertNotNull(javaClass.getResourceAsStream("/hdf5/$name.h5"), "$name.h5 is missing").use { it.readBytes() }

    private fun content(size: Int) = ByteArray(size) { ((it * 7 + size) % 251).toByte() }

    private fun eachContainer(check: suspend (Hdf5File) -> Unit) =
        containers.forEach { runBlocking { check(Hdf5File.open(ByteArraySource(bytes(it)))) } }

    @Test
    fun filesInGroupsAreRead() = eachContainer { file ->
        assertEquals(setOf("small.bin", "empty.bin", "a", "many"), file.list("").toSet())
        assertContentEquals(content(100), file.read("small.bin"))
        assertContentEquals(content(0), file.read("empty.bin"))
        assertEquals(60, file.list("many").size)
        for (i in 0 until 60) assertContentEquals(content(i), file.read("many/file-${i.toString().padStart(3, '0')}"))
    }

    @Test
    fun chunksAreJoined() = eachContainer { file ->
        assertContentEquals(content(5000), file.read("a/b/chunked.bin"))
        assertContentEquals(content(1000).copyOf(300), file.read("a/b/shrunk.bin"))
        assertContentEquals(ByteArray(200), file.read("a/b/unwritten.bin"))
    }

    @Test
    fun whatIsNotThereIsNull() = eachContainer { file ->
        assertNull(file.read("a/none.bin"))
        assertNull(file.read("a"))
        assertNull(file.read("small.bin/none"))
        assertTrue(file.list("none").isEmpty())
    }

    @Test
    fun otherDatasetsAreRefused() = eachContainer { file ->
        assertFailsWith<UnreadableFileException> { file.read("a/wide.bin") }
        assertFailsWith<UnreadableFileException> { file.read("a/packed.bin") }
    }

    @Test
    fun otherFilesAreRefused() {
        assertFailsWith<UnreadableFileException> { runBlocking { Hdf5File.open(ByteArraySource(ByteArray(5000))) } }
        assertFailsWith<UnreadableFileException> { runBlocking { Hdf5File.open(ByteArraySource(ByteArray(0))) } }
    }

    @Test
    fun damagedFilesNeverFailInAnotherWay() {
        val random = Random(1)
        for (name in containers) {
            val sound = bytes(name)
            repeat(1500) { round ->
                val damaged = if (round % 5 == 0) sound.copyOf(random.nextInt(sound.size)) else sound.copyOf()
                repeat(1 + random.nextInt(4)) {
                    if (damaged.isNotEmpty()) damaged[random.nextInt(damaged.size)] = random.nextInt().toByte()
                }
                runBlocking { readEverything(damaged) }
            }
        }
    }

    private suspend fun readEverything(bytes: ByteArray) {
        val file = try {
            Hdf5File.open(ByteArraySource(bytes))
        } catch (_: UnreadableFileException) {
            return
        }
        for (path in listOf("", "a", "a/b", "many")) {
            val names = try {
                file.list(path)
            } catch (_: UnreadableFileException) {
                continue
            }
            for (name in names) {
                try {
                    file.read("$path/$name")
                } catch (_: UnreadableFileException) {
                    continue
                }
            }
        }
    }
}
