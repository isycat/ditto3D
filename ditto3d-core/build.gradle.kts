import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.isycat.native)
}

kotlin {
    jvmToolchain(libs.versions.jdk.get().toInt())
    jvm()
    mingwX64()
    linuxX64()
    macosArm64()
    @OptIn(ExperimentalWasmDsl::class)
    wasmJs {
        d8()
    }

    sourceSets {
        commonMain.dependencies {
            api(libs.xmlutil.core)
            api(project(":ditto3d-kernel"))
            implementation(libs.kotlinx.coroutines.core)
            implementation(libs.kotlinx.serialization.json)
            api(libs.toolkit.app.shell)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
    }
}

apply(from = rootProject.file("gradle/d8-skiko.gradle.kts"))
