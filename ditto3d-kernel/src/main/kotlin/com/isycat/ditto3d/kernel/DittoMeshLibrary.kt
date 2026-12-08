package com.isycat.ditto3d.kernel

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths

/**
 * Resolves the native `dittomesh` dynamic library across Windows, Linux, and macOS.
 */
object DittoMeshLibrary {
    private const val LIB_BASE_NAME = "dittomesh"
    private const val SYS_PROP = "dittomesh.library.path"
    private const val ENV_VAR = "DITTOMESH_LIB_PATH"

    fun mappedFileName(): String = System.mapLibraryName(LIB_BASE_NAME)

    fun locate(): Path = explicitPath()
        ?: extractBundled()
        ?: findInSiblingWorkspace()
        ?: throw IllegalStateException(
            "Unable to locate native library ${mappedFileName()}. " +
                "Set -D$SYS_PROP=<path>, $ENV_VAR=<path>, or build ../dittomesh with `cargo build --release`.",
        )

    private fun explicitPath(): Path? {
        val raw = System.getProperty(SYS_PROP)?.takeIf { it.isNotBlank() }
            ?: System.getenv(ENV_VAR)?.takeIf { it.isNotBlank() }
            ?: return null
        val path = Paths.get(raw).toAbsolutePath().normalize()
        require(Files.isRegularFile(path)) { "Configured dittomesh library does not exist: $path" }
        return path
    }

    private fun extractBundled(): Path? {
        val fileName = mappedFileName()
        val stream = DittoMeshLibrary::class.java.getResourceAsStream("/native/$fileName") ?: return null
        val dir = Files.createTempDirectory("ditto3d-native-")
        val target = dir.resolve(fileName)
        stream.use { Files.copy(it, target) }
        target.toFile().deleteOnExit()
        dir.toFile().deleteOnExit()
        return target
    }

    private fun findInSiblingWorkspace(): Path? {
        val fileName = mappedFileName()
        val start = Paths.get("").toAbsolutePath().normalize()
        return generateSequence(start) { it.parent }
            .flatMap { dir ->
                sequenceOf(
                    dir.resolve("dittomesh/target/release/$fileName"),
                    dir.resolve("dittomesh/target/debug/$fileName"),
                )
            }
            .firstOrNull { Files.isRegularFile(it) }
    }
}
