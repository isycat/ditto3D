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
    implementation(project(":dittomat-editor"))
    implementation(libs.editor.module.host)
    implementation(libs.editor.module.frame)
    implementation(libs.compose.runtime)
    implementation(libs.compose.foundation)
    implementation(libs.kotlinx.coroutines.swing)
    implementation(libs.toolkit.app.shell)
    implementation(libs.toolkit.ui)
    implementation(libs.toolkit.widgets)
    implementation(libs.toolkit.shell)
    implementation(libs.toolkit.files)
    implementation(libs.toolkit.bugs)
    implementation(libs.toolkit.crash)
    implementation(libs.hid4java)
    runtimeOnly(skikoRuntime)

    testImplementation(kotlin("test"))
    testRuntimeOnly(skikoRuntime)
}

application {
    mainClass.set("com.isycat.ditto3d.app.MainKt")
    applicationName = "ditto3D"
    applicationDefaultJvmArgs = listOf(
        "--enable-native-access=ALL-UNNAMED",
        "-Dtoolkit.product=ditto3d",
        "-Dtoolkit.company=isycat",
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

val appIcons by tasks.registering(JavaExec::class) {
    group = "distribution"
    description = "Draws ditto3D's packaging icons (ditto3d.ico, ditto3d.icns, ditto3d.png)."
    val dir = layout.buildDirectory.dir("icons")
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("com.isycat.ditto3d.app.Ditto3dIcons")
    jvmArgs("-Djava.awt.headless=true")
    argumentProviders += CommandLineArgumentProvider { listOf(dir.get().asFile.absolutePath) }
    outputs.dir(dir)
    doFirst { delete(dir) }
}

val appSplash by tasks.registering(JavaExec::class) {
    group = "distribution"
    description = "Draws ditto3D's OpeningCard splash assets into build/splash."
    val dir = layout.buildDirectory.dir("splash")
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("com.isycat.ditto3d.app.MainKt")
    jvmArgs(
        "--enable-native-access=ALL-UNNAMED",
        "-Djava.awt.headless=true",
    )
    argumentProviders += CommandLineArgumentProvider { listOf("--write-splash", dir.get().asFile.absolutePath) }
    outputs.dir(dir)
    doFirst { delete(dir) }
}

val packageApp by tasks.registering(Exec::class) {
    group = "distribution"
    description = "Packages standalone ditto3D with its own Java runtime into build/image/ditto3D."
    dependsOn("packageJars", appIcons, appSplash)
    val lib = layout.buildDirectory.dir("package-jars")
    val icons = layout.buildDirectory.dir("icons")
    val output = layout.buildDirectory.dir("image")
    val jdkVersion = libs.versions.jdk.get().toInt()
    val launcher = javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(jdkVersion)) }
    val windows = System.getProperty("os.name").startsWith("Windows")
    val imageName = Packaging.image("ditto3D")
    inputs.dir(lib)
    inputs.dir(icons)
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
            "--icon",
            Packaging.icon(icons.get().asFile, "ditto3d").absolutePath,
            "--java-options",
            "--enable-native-access=ALL-UNNAMED",
            "--java-options",
            "-Dtoolkit.product=ditto3d",
            "--java-options",
            "-Dtoolkit.company=isycat",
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

val singleExeWindows by tasks.registering(Exec::class) {
    group = "distribution"
    description = "Packs standalone Windows ditto3D.exe (icon, splash, %LOCALAPPDATA% cache)."
    dependsOn(packageApp, appIcons, appSplash)
    val image = layout.buildDirectory.dir("image/${Packaging.image("ditto3D")}")
    val icon = layout.buildDirectory.file("icons/ditto3d.ico")
    val splash = layout.buildDirectory.file("splash/splash.png")
    val script = rootProject.layout.projectDirectory.file("tools/package-windows.ps1")
    val launcherSource = rootProject.layout.projectDirectory.file("tools/PortableLauncher.cs")
    val outputExe = layout.buildDirectory.file("package/ditto3D.exe")
    val appVersion = project.version.toString().substringBefore('-')
    inputs.dir(image)
    inputs.file(icon)
    inputs.file(splash)
    inputs.file(script)
    inputs.file(launcherSource)
    outputs.file(outputExe)
    doFirst {
        outputExe.get().asFile.parentFile.mkdirs()
        executable = "powershell.exe"
        args(
            "-NoProfile",
            "-ExecutionPolicy",
            "Bypass",
            "-File",
            script.asFile.absolutePath,
            "-Image",
            image.get().asFile.absolutePath,
            "-Out",
            outputExe.get().asFile.absolutePath,
            "-Icon",
            icon.get().asFile.absolutePath,
            "-Splash",
            splash.get().asFile.absolutePath,
            "-Version",
            appVersion,
        )
    }
}

val singleExeUnix = singleFileTask(
    name = "singleExeUnix",
    directory = packageApp.map { layout.buildDirectory.dir("image/${Packaging.image("ditto3D")}").get() },
    launcher = Packaging.launcher("ditto3D"),
    program = layout.buildDirectory.dir("package").map { it.file(Packaging.program("ditto3D")) },
    product = "ditto3D",
    splash = appSplash.map { layout.buildDirectory.dir("splash").get() },
)

tasks.register("singleExe") {
    group = "distribution"
    description = "Builds the standalone single-file ditto3D executable for the current OS."
    dependsOn(if ("win" in hostOs) singleExeWindows else singleExeUnix)
}
