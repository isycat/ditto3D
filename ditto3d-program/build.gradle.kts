import ditto.gradle.WindowedProgram
import org.jetbrains.kotlin.gradle.plugin.mpp.Executable
import org.jetbrains.kotlin.gradle.plugin.mpp.KotlinNativeTarget
import org.jetbrains.kotlin.gradle.plugin.mpp.NativeBuildType
import org.jetbrains.kotlin.konan.target.KonanTarget

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.isycat.native)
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
                linkTaskProvider.configure { enabled = System.getProperty("os.name").startsWith("Windows") }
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
        }
        nativeMain.dependencies {
            implementation(libs.editor.module.frame)
            implementation(libs.toolkit.shell)
        }
    }
}

val symbolsFont: Configuration by configurations.creating {
    isCanBeConsumed = false
    isTransitive = false
}

dependencies {
    symbolsFont("com.isycat:toolkit-widgets-jvm:${libs.versions.isycat.host.get()}")
}

interface BesideOperations {
    @get:javax.inject.Inject
    val files: FileSystemOperations

    @get:javax.inject.Inject
    val archives: ArchiveOperations
}

kotlin.targets.withType<KotlinNativeTarget>().configureEach {
    binaries.withType<Executable>().configureEach {
        val executable = this
        linkTaskProvider.configure {
            val directory = executable.outputDirectory
            val font = symbolsFont.elements.map { jars -> jars.map { it.asFile } }
            val operations = objects.newInstance<BesideOperations>()
            inputs.files(symbolsFont)
            doLast {
                operations.files.copy {
                    font.get().forEach {
                        from(operations.archives.zipTree(it)) {
                            include("fonts/toolkit-symbols.ttf", "toolkit/ui/spell/**")
                        }
                    }
                    into(directory)
                }
            }
        }
    }
}
