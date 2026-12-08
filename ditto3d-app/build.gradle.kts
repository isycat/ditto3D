plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.compose)
    application
}

java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(libs.versions.jdk.get().toInt()))
    }
}

val hostOs = System.getProperty("os.name").lowercase()
val hostArch = System.getProperty("os.arch").lowercase()
val skikoRuntime = when {
    "win" in hostOs -> libs.skiko.windows
    "mac" in hostOs && ("aarch64" in hostArch || "arm64" in hostArch) -> libs.skiko.macos.arm64
    "mac" in hostOs -> libs.skiko.macos.x64
    else -> libs.skiko.linux
}

dependencies {
    implementation(project(":ditto3d-editor"))
    implementation(libs.editor.module.host)
    implementation(libs.editor.module.frame)
    implementation(libs.compose.runtime)
    implementation(libs.compose.foundation)
    implementation(libs.kotlinx.coroutines.swing)
    implementation(libs.toolkit.app.shell)
    implementation(libs.toolkit.ui)
    implementation(libs.toolkit.widgets)
    implementation(libs.toolkit.bugs)
    implementation(libs.toolkit.crash)
    runtimeOnly(skikoRuntime)

    testImplementation(kotlin("test"))
    testRuntimeOnly(skikoRuntime)
}

application {
    mainClass.set("com.isycat.ditto3d.app.MainKt")
    applicationDefaultJvmArgs = listOf(
        "--enable-native-access=ALL-UNNAMED",
        "-Dsun.awt.noerasebackground=true",
        "-Dsun.java2d.d3d=false",
    )
}
