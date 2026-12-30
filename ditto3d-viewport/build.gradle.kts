import org.jetbrains.kotlin.gradle.ExperimentalKotlinGradlePluginApi
import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.isycat.fluent)
    alias(libs.plugins.isycat.native)
}

val hostOs = System.getProperty("os.name").lowercase()
val hostArch = System.getProperty("os.arch").lowercase()
val skikoRuntime = when {
    "win" in hostOs -> libs.skiko.windows
    "mac" in hostOs && ("aarch64" in hostArch || "arm64" in hostArch) -> libs.skiko.macos.arm64
    "mac" in hostOs -> libs.skiko.macos.x64
    else -> libs.skiko.linux
}

kotlin {
    jvmToolchain(libs.versions.jdk.get().toInt())
    jvm()
    mingwX64()
    linuxX64()
    macosArm64()
    iosArm64()
    iosSimulatorArm64()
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
        commonMain.dependencies {
            api(project(":ditto3d-core"))
            implementation(libs.fluent.core)
            implementation(libs.compose.runtime)
            implementation(libs.compose.foundation)
        }
        named("hostMain") {
            dependencies {
                implementation(libs.toolkit.widgets)
                api(libs.compose.lib.ditto)
            }
        }
        jvmMain.dependencies {
            api(project(":ditto3d-kernel"))
            implementation(libs.toolkit.ui)
        }
        jvmTest.dependencies {
            implementation(kotlin("test"))
            implementation(skikoRuntime)
        }
        nativeMain.dependencies { implementation(libs.kotlinx.atomicfu) }
        nativeTest.dependencies {
            implementation(kotlin("test"))
        }
    }
}

fluent {
    bundles {
        create("viewport") {
            packageName.set("com.isycat.ditto3d.viewport.i18n")
            objectName.set("ViewportStrings")
            sourceDir.set(layout.projectDirectory.dir("src/commonMain/fluent"))
            locale.set("en")
            embedResources.set(true)
        }
    }
}
