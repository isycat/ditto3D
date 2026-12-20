package com.isycat.ditto3d.kernel

import java.nio.file.AccessDeniedException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

/**
 * Resolves the native `dittomesh` dynamic library across Windows, Linux, and macOS.
 */
object DittoMeshLibrary {
    private const val LIB_BASE_NAME = "dittomesh"
    private const val SYS_PROP = "dittomesh.library.path"
    private const val ENV_VAR = "DITTOMESH_LIB_PATH"
    private const val HASH_PREFIX_BYTES = 8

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

    private fun platformSubdir(): String? {
        val os = System.getProperty("os.name").orEmpty().lowercase()
        val arch = System.getProperty("os.arch").orEmpty().lowercase()
        return when {
            os.contains("win") && (arch.contains("64") || arch == "amd64" || arch == "x86_64") -> "windows-x86_64"
            os.contains("linux") && (arch == "amd64" || arch == "x86_64") -> "linux-x86_64"
            (os.contains("mac") || os.contains("darwin")) && (arch == "aarch64" || arch == "arm64") -> "macos-aarch64"
            else -> null
        }
    }

    private fun extractBundled(): Path? {
        val fileName = mappedFileName()
        val candidates = buildList {
            // Prefer local override bundled via -PdittomeshLocal=true, then published com.isycat:dittomesh-kernel JAR natives.
            add("/native/$fileName")
            platformSubdir()?.let { add("/natives/$it/$fileName") }
        }
        val bytes = candidates.firstNotNullOfOrNull { DittoMeshLibrary::class.java.getResourceAsStream(it) }
            ?.use { it.readBytes() }
            ?: return null
        val hash = sha256Prefix(bytes)
        val cacheDir = nativeCacheRoot().resolve(hash)
        Files.createDirectories(cacheDir)
        val target = cacheDir.resolve(fileName)
        if (!Files.isRegularFile(target) || Files.size(target) != bytes.size.toLong()) {
            val staging = Files.createTempFile(cacheDir, "$fileName.", ".tmp")
            try {
                Files.write(staging, bytes)
                staging.toFile().setExecutable(true)
                try {
                    Files.move(staging, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
                } catch (_: AtomicMoveNotSupportedException) {
                    Files.move(staging, target, StandardCopyOption.REPLACE_EXISTING)
                }
            } catch (e: AccessDeniedException) {
                if (!Files.isRegularFile(target) || Files.size(target) != bytes.size.toLong()) throw e
            } finally {
                Files.deleteIfExists(staging)
            }
        }
        target.toFile().setExecutable(true)
        return target
    }

    private fun nativeCacheRoot(): Path {
        val home = System.getProperty("user.home")?.takeIf { it.isNotBlank() }
        return if (home != null) {
            Paths.get(home, ".ditto3d", "native")
        } else {
            Files.createTempDirectory("ditto3d-native-")
        }
    }

    private fun sha256Prefix(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256")
        .digest(bytes)
        .take(HASH_PREFIX_BYTES)
        .joinToString("") { "%02x".format(it) }

    private fun findInSiblingWorkspace(): Path? {
        val fileName = mappedFileName()
        val start = Paths.get("").toAbsolutePath().normalize()
        return generateSequence(start) { it.parent }
            .flatMap { dir ->
                sequenceOf(
                    dir.resolve("dittoMESH-kernel/target/release/$fileName"),
                    dir.resolve("dittoMESH-kernel/target/debug/$fileName"),
                    dir.resolve("dittomesh/target/release/$fileName"),
                    dir.resolve("dittomesh/target/debug/$fileName"),
                )
            }
            .firstOrNull { Files.isRegularFile(it) }
    }
}
