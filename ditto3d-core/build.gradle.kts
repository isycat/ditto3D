import org.jetbrains.kotlin.gradle.ExperimentalKotlinGradlePluginApi
import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl
import java.util.Base64
import javax.imageio.ImageIO

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.isycat.native)
}

/** Writes the painted brush tips into a Kotlin file, so that every target has them without reading files. */
val tipPictures by tasks.registering {
    val pictures = layout.projectDirectory.dir("src/brushTips").asFileTree.matching { include("*.png") }
    val origins = layout.projectDirectory.file("src/brushTips/README.md")
    val out = layout.buildDirectory.dir("generated/tipPictures")
    inputs.files(pictures, origins).withPathSensitivity(PathSensitivity.NAME_ONLY)
    outputs.dir(out)
    outputs.cacheIf { true }
    doLast {
        val sizes = setOf(192, 256)
        val row = Regex("""\| (\w+\.png) \|.*""")
        val listed = origins.asFile.readLines().mapNotNull { row.matchEntire(it)?.groupValues?.get(1) }.toSet()
        val there = pictures.files.map { it.name }.toSet()
        check(listed == there) { "Pictures and the list in ${origins.asFile} differ: ${(listed - there) + (there - listed)}" }
        val constants = pictures.files.sortedBy { it.name }.map { file ->
            val picture = ImageIO.read(file).raster
            val size = picture.width
            check(size in sizes && picture.height == size && picture.numBands == 1) { "$file is not a gray square of $sizes pixels" }
            val most = (1 shl picture.sampleModel.getSampleSize(0)) - 1
            val levels = List(size * size) { picture.getSample(it % size, it / size, 0) * 15 / most }
            val packed = ByteArray(levels.size / 2) { (levels[it * 2] shl 4 or levels[it * 2 + 1]).toByte() }
            "    const val ${file.nameWithoutExtension.uppercase()} = \"${Base64.getEncoder().encodeToString(packed)}\""
        }
        out.get().file("TipPictures.kt").asFile.writeText(
            "package com.isycat.ditto3d.core.brushes\n\ninternal object TipPictures {\n" +
                constants.joinToString("\n") + "\n}\n",
        )
    }
}

kotlin {
    jvmToolchain(libs.versions.jdk.get().toInt())
    jvm()
    mingwX64()
    linuxX64()
    macosArm64()
    iosArm64()
    iosSimulatorArm64()
    androidNativeArm64()
    @OptIn(ExperimentalWasmDsl::class)
    wasmJs {
        d8()
    }
    // hostMain holds what needs the editor host's toolkit, which has no iOS or Android variants.
    @OptIn(ExperimentalKotlinGradlePluginApi::class)
    applyDefaultHierarchyTemplate {
        common {
            group("host") {
                withJvm()
                withMingw()
                withLinux()
                withMacos()
                withWasmJs()
            }
        }
    }

    sourceSets {
        commonMain { kotlin.srcDir(tipPictures) }
        commonMain.dependencies {
            api(libs.xmlutil.core)
            api(project(":ditto3d-kernel"))
            implementation(libs.kotlinx.coroutines.core)
            implementation(libs.kotlinx.serialization.json)
        }
        named("hostMain") {
            dependencies {
                api(libs.toolkit.app.shell)
            }
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
    }
}

apply(from = rootProject.file("gradle/d8-skiko.gradle.kts"))
