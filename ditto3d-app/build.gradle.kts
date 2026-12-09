import ditto.gradle.Packaging
import ditto.gradle.singleFileTask

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.compose)
    application
    id("com.isycat.packaging")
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
    applicationName = "ditto3D"
    applicationDefaultJvmArgs = listOf(
        "--enable-native-access=ALL-UNNAMED",
        "-Dsun.awt.noerasebackground=true",
        "-Dsun.java2d.d3d=false",
    )
}

val javaModules = listOf(
    "java.base",
    "java.desktop",
    "java.logging",
    "java.management",
    "java.naming",
    "java.prefs",
    "java.xml",
    "jdk.unsupported",
    "jdk.accessibility",
    "jdk.zipfs",
)

val packageApp by tasks.registering(Exec::class) {
    group = "distribution"
    description = "Packages standalone ditto3D with its own Java runtime into build/image/ditto3D."
    dependsOn("packageJars")
    val lib = layout.buildDirectory.dir("package-jars")
    val output = layout.buildDirectory.dir("image")
    val jdkVersion = libs.versions.jdk.get().toInt()
    val launcher = javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(jdkVersion)) }
    val windows = System.getProperty("os.name").startsWith("Windows")
    val imageName = Packaging.image("ditto3D")
    inputs.dir(lib)
    outputs.dir(output.map { it.dir(imageName) })
    doFirst {
        delete(output.get().dir(imageName))
        executable = launcher.get().metadata.installationPath
            .file(if (windows) "bin/jpackage.exe" else "bin/jpackage").asFile.absolutePath
        args(
            "--type",
            "app-image",
            "--name",
            "ditto3D",
            "--description",
            "ditto3D",
            "--input",
            lib.get().asFile.absolutePath,
            "--main-jar",
            "ditto3d-app-${project.version}.jar",
            "--main-class",
            "com.isycat.ditto3d.app.MainKt",
            "--java-options",
            "--enable-native-access=ALL-UNNAMED",
            "--java-options",
            "-Dsun.awt.noerasebackground=true",
            "--java-options",
            "-Dsun.java2d.d3d=false",
            "--java-options",
            "-Xmx2g",
            *Packaging.JNA_OPTIONS.flatMap { listOf("--java-options", it) }.toTypedArray(),
            *Packaging.NATIVE_OPTIONS.flatMap { listOf("--java-options", it) }.toTypedArray(),
            "--add-modules",
            javaModules.joinToString(","),
            "--jlink-options",
            "--strip-debug --no-man-pages --no-header-files --compress=zip-9",
            "--dest",
            output.get().asFile.absolutePath,
        )
    }
    doLast {
        val image = output.get().dir(imageName)
        if (windows) {
            delete(fileTree(image.dir("runtime")) { include(Packaging.WINDOWS_UCRT) })
        }
        Packaging.unpackJna(image.dir(Packaging.APP_DIRECTORY).asFile)
        Packaging.unpackNativeJars(image.dir(Packaging.APP_DIRECTORY).asFile)
    }
}

val singleExe = singleFileTask(
    name = "singleExe",
    directory = packageApp.map { layout.buildDirectory.dir("image/${Packaging.image("ditto3D")}").get() },
    launcher = Packaging.launcher("ditto3D"),
    program = layout.buildDirectory.dir("package").map { it.file(Packaging.program("ditto3D")) },
    product = "ditto3D",
)
