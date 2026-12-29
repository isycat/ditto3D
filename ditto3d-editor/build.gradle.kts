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
    @OptIn(ExperimentalWasmDsl::class)
    wasmJs {
        d8()
    }

    sourceSets {
        commonMain.dependencies {
            api(project(":ditto3d-core"))
            api(project(":ditto3d-viewport"))
            api(project(":dittomat-editor"))
            api(libs.editor.module.api)
            api(libs.editor.module.host)
            api(libs.editor.module.api.ui)
            implementation(libs.editor.module.frame)
            api(libs.fluent.core)
            implementation(libs.compose.runtime)
            implementation(libs.compose.foundation)
            implementation(libs.kotlinx.coroutines.core)
            implementation(libs.toolkit.app.shell)
            implementation(libs.toolkit.widgets)
            implementation(libs.toolkit.files)
        }
        jvmMain.dependencies {
            implementation(libs.xmlutil.stax)
            api(project(":ditto3d-kernel"))
            implementation(libs.toolkit.ui)
        }
        nativeMain.dependencies {
            api(project(":ditto3d-kernel"))
            implementation(libs.kotlinx.serialization.json)
        }
        wasmJsMain.dependencies { implementation(libs.kotlinx.serialization.json) }
        jvmTest.dependencies {
            implementation(kotlin("test"))
            implementation(skikoRuntime)
            implementation(libs.compose.ui.test)
            implementation(libs.kotlinx.serialization.json)
        }
        nativeTest.dependencies {
            implementation(kotlin("test"))
        }
    }
}

fluent {
    bundles {
        create("ditto3d") {
            packageName.set("com.isycat.ditto3d.i18n")
            objectName.set("Ditto3dStrings")
            sourceDir.set(layout.projectDirectory.dir("src/commonMain/fluent"))
            locale.set("en")
            embedResources.set(true)
        }
    }
}
