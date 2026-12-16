import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.isycat.fluent)
    alias(libs.plugins.isycat.native)
}

val hostOs = System.getProperty("os.name").lowercase()
val hostArch = System.getProperty("os.arch").lowercase()
val lwjglNatives = when {
    "win" in hostOs -> "natives-windows"
    "mac" in hostOs && ("aarch64" in hostArch || "arm64" in hostArch) -> "natives-macos-arm64"
    "mac" in hostOs -> "natives-macos"
    else -> "natives-linux"
}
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
    @OptIn(ExperimentalWasmDsl::class)
    wasmJs {
        d8()
    }

    sourceSets {
        commonMain.dependencies {
            api(project(":ditto3d-core"))
            implementation(libs.fluent.core)
            implementation(libs.compose.runtime)
            implementation(libs.compose.foundation)
            implementation(libs.toolkit.widgets)
        }
        jvmMain.dependencies {
            api(project(":ditto3d-kernel"))
            implementation(libs.toolkit.ui)
            implementation(libs.lwjgl.core)
            implementation(libs.lwjgl.opengl)
            implementation(libs.lwjgl.glfw)
            runtimeOnly("org.lwjgl:lwjgl:${libs.versions.lwjgl.get()}:$lwjglNatives")
            runtimeOnly("org.lwjgl:lwjgl-opengl:${libs.versions.lwjgl.get()}:$lwjglNatives")
            runtimeOnly("org.lwjgl:lwjgl-glfw:${libs.versions.lwjgl.get()}:$lwjglNatives")
        }
        jvmTest.dependencies {
            implementation(kotlin("test"))
            implementation(skikoRuntime)
        }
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
