import ditto.gradle.ClassArchive
import ditto.gradle.HeadlessDisplay
import ditto.gradle.Packaging
import ditto.gradle.linuxFront
import ditto.gradle.packagingToolJars
import ditto.gradle.singleFileTask
import java.util.concurrent.TimeUnit
import java.util.zip.ZipFile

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

val appJvmOptions = listOf(
    "--enable-native-access=ALL-UNNAMED",
    "-Dtoolkit.product=ditto3d",
    "-Dtoolkit.company=isycat",
    "-Dsun.awt.noerasebackground=true",
    "-Dsun.java2d.d3d=false",
    "-XX:+ExplicitGCInvokesConcurrent",
    "-XX:GCTimeRatio=4",
    "-XX:MaxHeapFreeRatio=30",
    "-XX:MinHeapFreeRatio=10",
    "-XX:G1PeriodicGCInterval=5000",
)

application {
    mainClass.set("com.isycat.ditto3d.app.MainKt")
    applicationName = "ditto3D"
    applicationDefaultJvmArgs = appJvmOptions
}

val javaModules = listOf(
    "java.base",
    "java.desktop",
    "java.logging",
    "java.management",
    "java.naming",
    "java.net.http",
    "java.prefs",
    "java.xml",
    "jdk.crypto.ec",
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
    description = "Packages standalone ditto3D with its own Java runtime and AOT class cache into build/image/ditto3D."
    dependsOn("packageJars", appIcons, appSplash)
    val lib = layout.buildDirectory.dir("package-jars")
    val icons = layout.buildDirectory.dir("icons")
    val output = layout.buildDirectory.dir("image")
    val jdkVersion = libs.versions.jdk.get().toInt()
    val launcher = javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(jdkVersion)) }
    val windows = System.getProperty("os.name").startsWith("Windows")
    val mac = System.getProperty("os.name").startsWith("Mac")
    val display = HeadlessDisplay.of(gradle)
    usesService(display)
    val tool = packagingToolJars()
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
            "--vendor",
            "isycat",
            "--input",
            lib.get().asFile.absolutePath,
            "--main-jar",
            "ditto3d-app-${project.version}.jar",
            "--main-class",
            "com.isycat.ditto3d.app.MainKt",
            "--icon",
            Packaging.icon(icons.get().asFile, "ditto3d").absolutePath,
            *appJvmOptions.flatMap { listOf("--java-options", it) }.toTypedArray(),
            "--java-options",
            "-Xmx2g",
            "--java-options",
            "-Djna.library.path=\$APPDIR",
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
        val appDir = image.dir(Packaging.APP_DIRECTORY).asFile
        Packaging.unpackJna(appDir)
        Packaging.unpackNativeJars(appDir)
        // Extract hidapi native from hid4java-*.jar beside jnidispatch so -Djna.nounpack=true never breaks SpaceMouse.
        val hidJar = appDir.listFiles { f -> f.name.startsWith("hid4java-") && f.extension == "jar" }?.singleOrNull()
        if (hidJar != null) {
            val hidPrefix = when {
                "win" in hostOs -> "win32-x86-64/"
                "mac" in hostOs && ("aarch64" in hostArch || "arm64" in hostArch) -> "darwin-aarch64/"
                "mac" in hostOs -> "darwin-x86-64/"
                else -> "linux-x86-64/"
            }
            ZipFile(hidJar).use { zip ->
                zip.entries().asSequence()
                    .filter { !it.isDirectory && it.name.startsWith(hidPrefix) }
                    .forEach { entry ->
                        val fileName = entry.name.substringAfterLast('/')
                        for (dstDir in listOf(appDir, File(appDir, "jna").apply { mkdirs() })) {
                            zip.getInputStream(entry).use { input ->
                                File(dstDir, fileName).outputStream().use { input.copyTo(it) }
                            }
                        }
                    }
            }
        }
        val bin = image.dir(
            when {
                windows -> "runtime/bin"
                mac -> "Contents/runtime/Contents/Home/bin"
                else -> "lib/runtime/bin"
            },
        )
        delete(
            fileTree(bin) {
                include(if (windows) "*.exe" else "*")
                exclude(if (windows) "java.exe" else "java")
            },
        )
        // Train Java 25 AOT class cache (matching dittoCODE's packageIde) so JVM classloading is pre-archived.
        ClassArchive.train(
            image.asFile,
            "ditto3D",
            temporaryDir.resolve("class-cache"),
            display.get().display(),
            ClassArchive.desktopProgram(tool.files, temporaryDir.resolve("desktop")),
        ) {
            listOf("--off-screen", "--timed")
        }
        Packaging.declareDocumentTypes(
            image = image.asFile,
            types = listOf(
                Packaging.MacDocumentType(
                    extension = "ditto3d",
                    description = "ditto3D scene",
                    mimeType = "application/x-ditto3d",
                    identifier = "com.isycat.ditto3d.scene",
                    owns = true,
                    thumbnail = true,
                ),
                Packaging.MacDocumentType(
                    extension = "dittomat",
                    description = "ditto3D material",
                    mimeType = "application/x-dittomat",
                    identifier = "com.isycat.ditto3d.material",
                    owns = true,
                    thumbnail = true,
                ),
            ),
            docIconIcns = icons.get().file("ditto3d-doc.icns").asFile,
            bundleId = "com.isycat.ditto3d",
            appName = "ditto3D",
            thumbnailerSource = Packaging.extractMacThumbnailerSource(tool.files, temporaryDir),
        )
        Packaging.resign(image.asFile)
    }
    linuxFront(output.map { it.dir("ditto3D") }, "ditto3D")
}

val singleExe = singleFileTask(
    name = "singleExe",
    directory = packageApp.map { layout.buildDirectory.dir("image/${Packaging.image("ditto3D")}").get() },
    launcher = Packaging.launcher("ditto3D"),
    program = layout.buildDirectory.dir("package").map { it.file(Packaging.program("ditto3D")) },
    product = "ditto3d",
    splash = appSplash.map { layout.buildDirectory.dir("splash").get() },
    icon = appIcons.map { layout.buildDirectory.file("icons/ditto3d.ico").get() },
)

tasks.register("deployExe") {
    group = "distribution"
    description = "Deploys the built standalone ditto3D executable to -PdeployDir (default ../ditto3D-dist)."
    dependsOn("singleExe", appIcons)
    val pkgDir = layout.buildDirectory.dir("package")
    val iconsDir = layout.buildDirectory.dir("icons")
    val outDirProp = providers.gradleProperty("deployDir").orElse("../ditto3D-dist")
    doLast {
        val dstDir = rootProject.file(outDirProp.get()).apply { mkdirs() }
        val srcDir = pkgDir.get().asFile
        val docIcons = listOf("ditto3d-doc.ico", "ditto3d-doc.png")
            .map { iconsDir.get().file(it).asFile }
            .filter { it.isFile }
        (srcDir.listFiles()?.filter { it.isFile }.orEmpty() + docIcons).forEach { src ->
            val dst = dstDir.resolve(src.name)
            val old = dstDir.resolve("${src.name}.old")
            if (old.exists()) old.delete()
            if (dst.exists()) {
                try {
                    src.copyTo(dst, overwrite = true)
                    return@forEach
                } catch (_: Exception) {
                    dst.renameTo(old)
                }
            }
            src.copyTo(dst, overwrite = true)
        }
    }
}

tasks.register("captureUiModes") {
    group = "verification"
    description = "Captures headless live UI screenshots for all 7 editor modes using Gradle's JDK 25 toolchain."
    dependsOn("installDist")
    val outDir = providers.gradleProperty("captureDir").orElse(layout.buildDirectory.dir("ui-captures").map { it.asFile.absolutePath })
    val prefix = providers.gradleProperty("capturePrefix").orElse("verify_")
    val jdkVersion = libs.versions.jdk.get().toInt()
    val launcher = javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(jdkVersion)) }
    val distLibDir = layout.buildDirectory.dir("install/ditto3D/lib")
    val workDir = rootProject.projectDir
    doLast {
        val dir = file(outDir.get()).apply { mkdirs() }
        val javaExe = launcher.get().executablePath.asFile.absolutePath
        val cpStr = "${distLibDir.get().asFile.absolutePath}${File.separator}*"
        val specs = listOf(
            "edit" to listOf("--new-scene", "--mode", "edit"),
            "sculpt" to listOf("--sculpt-demo"),
            "paint" to listOf("--sculpt-demo", "--mode", "paint-stroke"),
            "uv" to listOf("--new-scene", "--mode", "uv"),
            "nodes" to listOf("--new-scene", "--mode", "nodes"),
            "rig" to listOf("--new-scene", "--mode", "rig"),
            "dittomat" to listOf("--open-mat"),
        )
        for ((name, extra) in specs) {
            val outFile = dir.resolve("${prefix.get()}$name.png")
            val cmd = listOf(
                javaExe,
                "--enable-native-access=ALL-UNNAMED",
                "-Dtoolkit.product=ditto3d",
                "-Dtoolkit.company=isycat",
                "-Dsun.awt.noerasebackground=true",
                "-Dsun.java2d.d3d=false",
                "-cp",
                cpStr,
                "com.isycat.ditto3d.app.MainKt",
                "--ui-capture",
                outFile.absolutePath,
            ) + extra
            val logFile = dir.resolve("${prefix.get()}$name.log")
            val proc = ProcessBuilder(cmd)
                .directory(workDir)
                .redirectErrorStream(true)
                .redirectOutput(logFile)
                .start()
            val done = proc.waitFor(30, TimeUnit.SECONDS)
            if (!done) {
                proc.destroyForcibly()
                val out = if (logFile.isFile) logFile.readText() else ""
                error("UI capture timed out for $name:\n$out")
            }
            val code = proc.exitValue()
            val out = if (logFile.isFile) logFile.readText() else ""
            logFile.delete()
            println(out.trim())
            check(code == 0 && outFile.isFile) { "UI capture failed for $name (exit=$code):\n$out" }
        }
    }
}
