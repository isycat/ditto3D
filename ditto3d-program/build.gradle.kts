import ditto.gradle.WindowedProgram
import org.jetbrains.kotlin.gradle.plugin.mpp.Executable
import org.jetbrains.kotlin.gradle.plugin.mpp.KotlinNativeTarget
import org.jetbrains.kotlin.gradle.plugin.mpp.NativeBuildType
import org.jetbrains.kotlin.konan.target.KonanTarget
import java.io.File

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.isycat.native)
}

val windowsIconObject = layout.buildDirectory.file("icons/ditto3d-icon.o")

val compileWindowsIcon by tasks.registering {
    onlyIf { System.getProperty("os.name").startsWith("Windows") }
    dependsOn(":ditto3d-app:appIcons")
    val icoFile = project(":ditto3d-app").layout.buildDirectory.file("icons/ditto3d.ico")
    val rcFile = layout.buildDirectory.file("icons/ditto3d.rc")
    val outObj = windowsIconObject
    inputs.file(icoFile)
    outputs.file(outObj)
    doLast {
        val ico = icoFile.get().asFile
        check(ico.isFile) { "Missing generated icon: ${ico.absolutePath}" }
        val rc = rcFile.get().asFile.apply { parentFile.mkdirs() }
        val escapedIco = ico.absolutePath.replace('\\', '/')
        rc.writeText("1 ICON \"$escapedIco\"\n")
        val konanDeps = File(System.getProperty("user.home"), ".konan/dependencies")
        val windres = konanDeps.listFiles()
            ?.asSequence()
            ?.filter { it.isDirectory && it.name.startsWith("msys2-mingw-w64-x86_64") }
            ?.map { File(it, "bin/windres.exe") }
            ?.firstOrNull { it.isFile }
            ?: error("Kotlin/Native mingw windres.exe not found under ${konanDeps.absolutePath}")
        val out = outObj.get().asFile.apply { parentFile.mkdirs() }
        val mingwBin = windres.parentFile
        val gcc = File(mingwBin, "gcc.exe")
        val pb = ProcessBuilder(
            windres.absolutePath,
            "--use-temp-file",
            "--preprocessor=${gcc.absolutePath}",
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
        pb.environment()["PATH"] = "${mingwBin.absolutePath}${File.pathSeparator}${pb.environment()["PATH"].orEmpty()}"
        val proc = pb.start()
        val log = proc.inputStream.bufferedReader().readText()
        check(proc.waitFor() == 0) { "windres failed:\n$log" }
    }
}

kotlin {
    jvmToolchain(libs.versions.jdk.get().toInt())
    jvm()
    for (target in listOf(linuxX64(), mingwX64(), macosArm64())) {
        target.binaries.executable(listOf(NativeBuildType.RELEASE)) {
            entryPoint = "com.isycat.ditto3d.program.main"
            baseName = "ditto3D"
            // Optimise once at link time (matches dittoCODE: saves minutes on Windows release link).
            freeCompilerArgs += "-Xllvm-module-passes=globaldce"
            WindowedProgram.apply(this)
            if (target.konanTarget == KonanTarget.MINGW_X64) {
                if (System.getProperty("os.name").startsWith("Windows")) {
                    linkerOpts(windowsIconObject.get().asFile.absolutePath)
                }
                linkTaskProvider.configure {
                    enabled = System.getProperty("os.name").startsWith("Windows")
                    dependsOn(compileWindowsIcon)
                    inputs.file(windowsIconObject)
                }
            }
        }
    }

    sourceSets {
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
        nativeMain.dependencies {
            implementation(libs.editor.module.frame)
            implementation(libs.toolkit.bugs)
        }
    }
}

val symbolsFont: Configuration by configurations.creating {
    isCanBeConsumed = false
    isTransitive = false
}

val thumbnailerNatives: Configuration by configurations.creating {
    isCanBeConsumed = false
    isTransitive = false
}

dependencies {
    symbolsFont("com.isycat:toolkit-widgets-jvm:${libs.versions.isycat.host.get()}")
    thumbnailerNatives("com.isycat:toolkit-single-native:${libs.versions.isycat.host.get()}")
}

interface BesideOperations {
    @get:javax.inject.Inject
    val files: FileSystemOperations

    @get:javax.inject.Inject
    val archives: ArchiveOperations
}

kotlin.targets.withType<KotlinNativeTarget>().configureEach {
    val konan = konanTarget
    binaries.withType<Executable>().configureEach {
        val executable = this
        linkTaskProvider.configure {
            dependsOn(":ditto3d-app:appIcons")
            val directory = executable.outputDirectory
            val font = symbolsFont.elements.map { jars -> jars.map { it.asFile } }
            val thumbJars = thumbnailerNatives.elements.map { jars -> jars.map { it.asFile } }
            val iconPng = project(":ditto3d-app").layout.buildDirectory.file("icons/ditto3d.png")
            val markPng = project(":ditto3d-app").layout.buildDirectory.file("icons/ditto3d-mark.png")
            val docIconIco = project(":ditto3d-app").layout.buildDirectory.file("icons/ditto3d-doc.ico")
            val docIconPng = project(":ditto3d-app").layout.buildDirectory.file("icons/ditto3d-doc.png")
            val operations = objects.newInstance<BesideOperations>()
            inputs.files(symbolsFont)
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
