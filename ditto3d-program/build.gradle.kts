import ditto.gradle.KonanClangLibrary
import ditto.gradle.WindowedProgram
import org.jetbrains.kotlin.gradle.plugin.mpp.Executable
import org.jetbrains.kotlin.gradle.plugin.mpp.KotlinNativeTarget
import org.jetbrains.kotlin.gradle.plugin.mpp.NativeBuildType
import org.jetbrains.kotlin.gradle.targets.native.tasks.KotlinNativeTest
import org.jetbrains.kotlin.gradle.utils.NativeCompilerDownloader
import org.jetbrains.kotlin.konan.target.HostManager
import org.jetbrains.kotlin.konan.target.KonanTarget
import java.io.File

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.isycat.native)
}

val icons = layout.projectDirectory.dir("icons")
val hidapi = layout.projectDirectory.dir("third-party/hidapi")
val konanDistribution = providers.provider { NativeCompilerDownloader(project).compilerDirectory.absolutePath }
val windowsIconObject = layout.buildDirectory.file("icons/ditto3d-icon.o")

/** Set by `-PwindowsFromLinux=true`: a Linux machine then builds the Windows program whole (README, "Windows from Linux"). */
val windowsFromLinux = HostManager.hostIsLinux && providers.gradleProperty("windowsFromLinux").map { it.toBoolean() }.getOrElse(false)
val buildsWindows = HostManager.hostIsMingw || windowsFromLinux

val compileWindowsIcon by tasks.registering {
    val buildable = buildsWindows
    val crossTools = windowsFromLinux
    onlyIf { buildable }
    val icoFile = icons.file("ditto3d.ico")
    val rcFile = layout.buildDirectory.file("icons/ditto3d.rc")
    val outObj = windowsIconObject
    inputs.file(icoFile)
    outputs.file(outObj)
    doLast {
        val ico = icoFile.asFile
        val rc = rcFile.get().asFile.apply { parentFile.mkdirs() }
        val escapedIco = ico.absolutePath.replace('\\', '/')
        rc.writeText("1 ICON \"$escapedIco\"\n")
        val konanDeps = File(System.getProperty("user.home"), ".konan/dependencies")
        val mingwBin = if (crossTools) {
            null
        } else {
            konanDeps.listFiles()
                ?.asSequence()
                ?.filter { it.isDirectory && it.name.startsWith("msys2-mingw-w64-x86_64") }
                ?.map { File(it, "bin") }
                ?.firstOrNull { File(it, "windres.exe").isFile }
                ?: error("Kotlin/Native mingw windres.exe not found under ${konanDeps.absolutePath}")
        }
        val out = outObj.get().asFile.apply { parentFile.mkdirs() }
        val windres = mingwBin?.let { File(it, "windres.exe").absolutePath } ?: "x86_64-w64-mingw32-windres"
        val gcc = mingwBin?.let { File(it, "gcc.exe").absolutePath } ?: "x86_64-w64-mingw32-gcc"
        val pb = ProcessBuilder(
            windres,
            "--use-temp-file",
            "--preprocessor=$gcc",
            "--preprocessor-arg=-E",
            "--preprocessor-arg=-xc-header",
            "--preprocessor-arg=-DRC_INVOKED",
            "-O",
            "coff",
            "-i",
            rc.absolutePath,
            "-o",
            out.absolutePath,
        ).redirectErrorStream(true)
        mingwBin?.let { pb.environment()["PATH"] = "${it.absolutePath}${File.pathSeparator}${pb.environment()["PATH"].orEmpty()}" }
        val proc = pb.start()
        val log = proc.inputStream.bufferedReader().readText()
        check(proc.waitFor() == 0) { "windres failed:\n$log" }
    }
}

fun commitOf(directory: File): Provider<String> {
    fun git(vararg words: String) = providers.exec {
        commandLine("git", "-C", directory.path, *words)
        isIgnoreExitValue = true
    }.standardOutput.asText.map { it.trim() }
    return git("rev-parse", "--short=8", "HEAD").zip(git("status", "--porcelain", "--untracked-files=no")) { commit, changes ->
        commit.ifEmpty { "unknown" } + if (changes.isEmpty()) "" else " with changes"
    }
}

/** Says in the program which sources it was made of, so that the report of a crash can say it. */
val writeBuildFacts by tasks.registering {
    val kernel = providers.gradleProperty("dittomeshDir").map(::File).getOrElse(rootProject.projectDir.resolve("../dittoMESH-kernel"))
    val renderer = configurations.named("linuxX64CompileKlibraries").flatMap { it.incoming.resolutionResult.rootComponent }.map { root ->
        val seen = HashSet<Any>()
        val waiting = ArrayDeque(listOf(root))
        while (waiting.isNotEmpty()) {
            val next = waiting.removeFirst()
            if (!seen.add(next.id)) continue
            if (next.moduleVersion?.name == "ditto3d-renderer") return@map next.id.displayName.substringAfter("ditto3d-renderer:")
            next.dependencies.filterIsInstance<ResolvedDependencyResult>().mapTo(waiting) { it.selected }
        }
        "unknown"
    }
    val host = libs.versions.isycat.host
    val facts = commitOf(rootProject.projectDir).zip(commitOf(kernel)) { program, mesh -> "ditto3D $program, kernel $mesh" }
        .zip(renderer) { said, drawing -> "$said, renderer $drawing" }
        .zip(host) { said, version -> "$said, host $version" }
    val output = layout.buildDirectory.dir("generated/facts")
    inputs.property("facts", facts)
    outputs.dir(output)
    doLast {
        output.get().file("BuildFacts.kt").asFile.writeText(
            """
            |package com.isycat.ditto3d.program
            |
            |internal object BuildFacts {
            |    const val DESCRIPTION: String = "${facts.get()}"
            |}
            |
            """.trimMargin(),
        )
    }
}

kotlin {
    for (target in listOf(linuxX64(), mingwX64(), macosArm64())) {
        target.binaries.executable(listOf(NativeBuildType.RELEASE)) {
            entryPoint = "com.isycat.ditto3d.program.main"
            baseName = "ditto3D"
            // Optimise once at link time (matches dittoCODE: saves minutes on Windows release link).
            freeCompilerArgs += "-Xllvm-module-passes=globaldce"
            WindowedProgram.apply(this)
            if (target.konanTarget == KonanTarget.MINGW_X64) {
                if (buildsWindows) {
                    linkerOpts(windowsIconObject.get().asFile.absolutePath)
                }
                linkTaskProvider.configure {
                    enabled = buildsWindows
                    dependsOn(compileWindowsIcon)
                    inputs.file(windowsIconObject)
                }
            }
        }
    }

    // hidapi, which reads the SpaceMouse on Windows and macOS; Linux's kernel hands out the same reports itself.
    for (target in listOf(mingwX64(), macosArm64())) {
        val archive = layout.buildDirectory.dir("hidapi/${target.name}")
        val source = hidapi.dir(if (target.konanTarget == KonanTarget.MINGW_X64) "windows" else "mac")
        val compileHidapi = tasks.register<KonanClangLibrary>("compileHidapi${target.name.replaceFirstChar(Char::uppercase)}") {
            description = "Compiles hidapi for ${target.name} with Kotlin/Native's clang."
            val buildable = HostManager().isEnabled(target.konanTarget)
            onlyIf { buildable }
            dependsOn("downloadKotlinNativeDistribution")
            konanTarget.set(target.konanTarget.name)
            konanHome.set(konanDistribution)
            library.set("hidapi")
            sources.from(source.file("hid.c"))
            includes.from(hidapi.dir("hidapi"), source)
            outputDir.set(archive)
        }
        target.compilations.getByName("main").cinterops.create("hidapi") {
            definitionFile.set(file("src/nativeInterop/cinterop/hidapi.def"))
            includeDirs(hidapi.dir("hidapi"))
            extraOpts("-libraryPath", archive.get().asFile.path)
            tasks.named(interopProcessingTaskName) { dependsOn(compileHidapi) }
        }
    }

    sourceSets {
        for (name in listOf("mingwX64Main", "macosArm64Main")) named(name) { kotlin.srcDir("src/hidapiMain/kotlin") }
        commonMain.dependencies {
            api(project(":ditto3d-kernel"))
            api(project(":ditto3d-core"))
            api(project(":ditto3d-viewport"))
            api(project(":dittomat-editor"))
            api(project(":ditto3d-editor"))
            api(libs.editor.module.api)
            api(libs.editor.module.host)
            api(libs.toolkit.app.shell)
            implementation(libs.compose.runtime)
            implementation(libs.compose.foundation)
            implementation(libs.toolkit.widgets)
            implementation(libs.toolkit.files)
            implementation(libs.toolkit.shell)
        }
        nativeMain.get().kotlin.srcDir(writeBuildFacts)
        nativeMain.dependencies {
            implementation(libs.editor.module.frame)
            implementation(libs.kotlinx.atomicfu)
            implementation(libs.kotlinx.coroutines.core)
            implementation(libs.toolkit.bugs)
            implementation(libs.toolkit.crash)
        }
        nativeTest.dependencies {
            implementation(kotlin("test"))
        }
    }
}

val symbolsFont: Configuration by configurations.creating {
    isCanBeConsumed = false
    isTransitive = false
}

/** The ditto design's fonts, from the jar that holds what a program lays beside itself for the toolkit. */
val dittoFonts: Configuration by configurations.creating {
    isCanBeConsumed = false
    isTransitive = false
}

val thumbnailerNatives: Configuration by configurations.creating {
    isCanBeConsumed = false
    isTransitive = false
}

dependencies {
    symbolsFont("com.isycat:toolkit-widgets-jvm:${libs.versions.isycat.host.get()}")
    dittoFonts("com.isycat:toolkit-widgets-wasm-js:${libs.versions.isycat.host.get()}:page")
    thumbnailerNatives("com.isycat:toolkit-single-native:${libs.versions.isycat.host.get()}")
}

interface BesideOperations {
    @get:javax.inject.Inject
    val files: FileSystemOperations

    @get:javax.inject.Inject
    val archives: ArchiveOperations
}

/** The reader of `.sbsar` files, a program of its own beside ditto3D. Each system builds its own, as it does the kernel. */
fun registerSubstanceReader(target: KonanTarget): TaskProvider<Exec>? {
    val rustTarget = when {
        target == KonanTarget.MINGW_X64 && buildsWindows -> "x86_64-pc-windows-gnu"
        target == KonanTarget.LINUX_X64 && HostManager.hostIsLinux -> "x86_64-unknown-linux-gnu"
        target == KonanTarget.MACOS_ARM64 && HostManager.hostIsMac -> "aarch64-apple-darwin"
        else -> return null
    }
    val cargoOutput = layout.buildDirectory.dir("substance")
    val taskName = if (windowsFromLinux && target == KonanTarget.MINGW_X64) "buildSubstanceReaderWindows" else "buildSubstanceReader"
    return tasks.register<Exec>(taskName) {
        group = "build"
        description = "Builds the reader of .sbsar files for $rustTarget via Cargo."
        val source = rootProject.layout.projectDirectory.dir("substance")
        workingDir(source)
        environment("CARGO_TARGET_DIR", cargoOutput.get().asFile)
        if (target == KonanTarget.MINGW_X64 && HostManager.hostIsMingw) {
            val mingwBin = File(System.getProperty("user.home"), ".konan/dependencies").listFiles()
                ?.firstOrNull { it.isDirectory && it.name.startsWith("msys2-mingw-w64-x86_64") }
                ?.resolve("bin")
            val path = System.getenv("PATH").orEmpty()
            if (mingwBin != null) environment("PATH", "${mingwBin.absolutePath}${File.pathSeparator}$path")
        }
        commandLine(
            "cargo", "build", "--locked", "--release", "--target", rustTarget, "-p", "ditto3d-substance", "--bin", "ditto3d-substance",
        )
        inputs.files(fileTree(source) { exclude("target") }).withPathSensitivity(PathSensitivity.RELATIVE)
        outputs.cacheIf("the reader depends on its sources and lock file") { true }
        val suffix = if (target == KonanTarget.MINGW_X64) ".exe" else ""
        outputs.file(cargoOutput.map { it.file("$rustTarget/release/ditto3d-substance$suffix") })
    }
}

kotlin.targets.withType<KotlinNativeTarget>().configureEach {
    val konan = konanTarget
    val substanceReader = registerSubstanceReader(konan)
    if (substanceReader != null) {
        tasks.withType<KotlinNativeTest>().matching { it.name == "${name}Test" }.configureEach {
            inputs.files(substanceReader)
            environment("SUBSTANCE_READER", substanceReader.get().outputs.files.singleFile.path)
            environment("SUBSTANCE_FILE", rootProject.file("substance/importer/tests/files/patch.sbsar").path)
        }
    }
    binaries.withType<Executable>().configureEach {
        val executable = this
        linkTaskProvider.configure {
            val directory = executable.outputDirectory
            val font = symbolsFont.elements.map { jars -> jars.map { it.asFile } }
            val designFonts = dittoFonts.elements.map { jars -> jars.map { it.asFile } }
            val thumbJars = thumbnailerNatives.elements.map { jars -> jars.map { it.asFile } }
            val iconPng = icons.file("ditto3d.png")
            val markPng = icons.file("ditto3d-mark.png")
            val docIconIco = icons.file("ditto3d-doc.ico")
            val docIconPng = icons.file("ditto3d-doc.png")
            val operations = objects.newInstance<BesideOperations>()
            val reader = substanceReader?.map { it.outputs.files }
            reader?.let { inputs.files(it) }
            inputs.files(symbolsFont)
            inputs.files(dittoFonts)
            inputs.files(thumbnailerNatives)
            inputs.file(iconPng)
            inputs.file(markPng)
            inputs.file(docIconIco)
            inputs.file(docIconPng)
            doLast {
                operations.files.copy {
                    font.get().forEach {
                        from(operations.archives.zipTree(it)) {
                            include("fonts/toolkit-symbols.ttf", "toolkit/ui/spell/**")
                        }
                    }
                    designFonts.get().forEach {
                        from(operations.archives.zipTree(it)) { include("ditto-fonts/**") }
                    }
                    reader?.let { from(it) }
                    from(iconPng)
                    from(markPng)
                    from(docIconPng)
                    if (konan == KonanTarget.MINGW_X64) {
                        from(docIconIco)
                    }
                    into(directory)
                }
                val thumbRes = when (konan) {
                    KonanTarget.MINGW_X64 -> "toolkit/single/native/windows-x86_64/toolkit-thumbnailer.dll"
                    KonanTarget.LINUX_X64 -> "toolkit/single/native/linux-x86_64/toolkit-thumbnailer"
                    else -> null
                }
                if (thumbRes != null) {
                    operations.files.copy {
                        thumbJars.get().forEach {
                            from(operations.archives.zipTree(it)) {
                                include(thumbRes)
                                eachFile { path = name }
                                includeEmptyDirs = false
                            }
                        }
                        into(directory)
                    }
                }
            }
        }
    }
}

val hostTarget = when {
    HostManager.hostIsMingw -> "mingwX64"
    HostManager.hostIsMac -> "macosArm64"
    else -> "linuxX64"
}
val hostExecutable = kotlin.targets.withType<KotlinNativeTarget>().getByName(hostTarget).binaries.getExecutable(NativeBuildType.RELEASE)

hostExecutable.runTaskProvider?.let { hostRun ->
    hostRun.configure {
        args(providers.gradleProperty("runArgs").orNull.orEmpty().split(' ').filter { it.isNotBlank() })
    }
    tasks.register("run") {
        group = "application"
        description = "Runs ditto3D built for this computer, with -PrunArgs=\"...\" as its arguments."
        dependsOn(hostRun)
    }
}

tasks.register<DeployProgram>("deployExe") {
    group = "distribution"
    description = "Copies ditto3D built for this computer, with the files it needs beside it, to -PdeployDir (default ../ditto3D-dist)."
    dependsOn(hostExecutable.linkTaskProvider)
    built.set(hostExecutable.outputDirectory)
    deployed.set(providers.gradleProperty("deployDir").orElse("../ditto3D-dist").map { rootProject.file(it) })
}

/** Copies a built program over a deployed one, which may be running: Windows lets a running file be renamed, not replaced. */
abstract class DeployProgram : DefaultTask() {
    @get:Internal
    abstract val built: DirectoryProperty

    @get:Internal
    abstract val deployed: Property<File>

    @TaskAction
    fun deploy() {
        val from = built.get().asFile
        from.walkTopDown().filter { it.isFile }.forEach { source ->
            // Linux and macOS programs are built as .kexe; what opens them expects the plain name.
            val target = deployed.get().resolve(source.relativeTo(from).path.removeSuffix(".kexe"))
            target.parentFile.mkdirs()
            val replaced = target.resolveSibling("${target.name}.old")
            replaced.delete()
            runCatching { source.copyTo(target, overwrite = true) }.onFailure {
                check(target.renameTo(replaced)) { "Could not replace $target: ${it.message}" }
                source.copyTo(target)
            }
            target.setExecutable(source.canExecute(), false)
        }
    }
}
