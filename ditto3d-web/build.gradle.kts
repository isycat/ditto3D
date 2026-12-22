import io.gitlab.arturbosch.detekt.Detekt
import org.gradle.kotlin.dsl.support.serviceOf
import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl
import org.jetbrains.kotlin.gradle.targets.wasm.d8.D8EnvSpec

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.compose)
}

kotlin {
    @OptIn(ExperimentalWasmDsl::class)
    wasmJs {
        outputModuleName.set("ditto3d")
        d8()
        binaries.executable()
    }

    sourceSets {
        wasmJsTest.dependencies { implementation(kotlin("test")) }
        wasmJsMain.dependencies {
            implementation(project(":ditto3d-editor"))
            implementation(libs.editor.module.frame)
            implementation(libs.editor.module.host)
            implementation(libs.compose.foundation)
            implementation(libs.kotlinx.coroutines.core)
        }
    }
}

val pageLibraries by configurations.creating {
    isCanBeConsumed = false
    isTransitive = false
}

tasks.named<Detekt>("detekt") {
    source(
        file("src/wasmJsMain/kotlin"),
        project(":ditto3d-viewport").file("src/wasmJsMain/kotlin"),
        project(":ditto3d-editor").file("src/wasmJsMain/kotlin"),
    )
}

dependencies {
    pageLibraries("org.jetbrains.skiko:skiko-wasm-js:${libs.versions.skiko.get()}:skiko-runtime")
    pageLibraries("org.webjars.npm:js-joda__core:3.2.0")
    pageLibraries("org.webjars.npm:fflate:0.8.2")
}

apply(from = rootProject.file("gradle/d8-skiko.gradle.kts"))

tasks.named<ProcessResources>("wasmJsTestProcessResources") {
    from(project(":dittomat-editor").file("src/wasmJsMain/resources"))
    from(project(":ditto3d-viewport").file("src/wasmJsMain/resources"))
    from(project(":ditto3d-core").file("src/wasmJsMain/resources"))
    from(project(":ditto3d-editor").file("src/wasmJsMain/resources"))
}

val kernelRoot = providers.gradleProperty("dittomeshDir").map(::file)
    .orElse(
        rootProject.layout.projectDirectory.dir("../dittoMESH-kernel").asFile.takeIf { it.isDirectory }
            ?: rootProject.layout.projectDirectory.dir("../dittomesh").asFile,
    )
val kernelTarget = layout.buildDirectory.dir("cargo")
val kernel = tasks.register<Exec>("buildKernel") {
    workingDir(kernelRoot.get())
    environment("CARGO_TARGET_DIR", kernelTarget.get().asFile)
    commandLine("cargo", "build", "--locked", "--release", "--target", "wasm32-unknown-unknown", "-p", "dittomesh-wasm")
}

// Exercise the real worker message handler and kernel alongside the Kotlin Wasm tests.
@OptIn(ExperimentalWasmDsl::class)
val workerD8 = the<D8EnvSpec>().executable
val sceneWorkerTest = tasks.register<Exec>("sceneWorkerTest") {
    dependsOn(kernel, "kotlinWasmD8Setup")
    val script = project(":ditto3d-core").file("src/wasmJsTest/scripts/new-scene.mjs")
    val binary = kernelTarget.map { it.file("wasm32-unknown-unknown/release/dittomesh_wasm.wasm") }
    executable(workerD8.get())
    args(script, "--", binary.get().asFile)
}
val streamingTest = tasks.register<Exec>("streamingTest") {
    dependsOn(kernel, "kotlinWasmD8Setup")
    val script = project(":ditto3d-core").file("src/wasmJsTest/scripts/streaming.mjs")
    val binary = kernelTarget.map { it.file("wasm32-unknown-unknown/release/dittomesh_wasm.wasm") }
    executable(workerD8.get())
    args(script, "--", binary.get().asFile)
}
tasks.named("wasmJsD8Test") { dependsOn(sceneWorkerTest, streamingTest) }

fun registerSite(siteName: String, variant: String) = tasks.register<Sync>(siteName) {
    group = "build"
    val compile = "wasmJs${variant.replaceFirstChar { it.uppercase() }}ExecutableCompileSync"
    dependsOn(kernel, compile, ":dittomat-worker:$compile")
    val output = "compileSync/wasmJs/main/${variant}Executable"
    val binary = if (variant == "production") "optimized" else "kotlin"
    from(layout.buildDirectory.dir("$output/kotlin")) { include("*.mjs", "custom-formatters.js") }
    from(layout.buildDirectory.dir("$output/$binary")) { include("*.wasm") }
    val worker = project(":dittomat-worker").layout.buildDirectory.dir(output)
    from(worker.map { it.dir("kotlin") }) { include("dittomat-worker*.mjs") }
    from(worker.map { it.dir(binary) }) { include("dittomat-worker*.wasm") }
    from(project(":dittomat-editor").file("src/wasmJsMain/resources"))
    from(kernelTarget.map { it.file("wasm32-unknown-unknown/release/dittomesh_wasm.wasm") })
    from(project(":ditto3d-core").file("src/wasmJsMain/resources"))
    from(project(":ditto3d-editor").file("src/wasmJsMain/resources"))
    from(project(":ditto3d-viewport").file("src/wasmJsMain/resources"))
    val archives = serviceOf<ArchiveOperations>()
    from(pageLibraries.elements.map { files -> files.map { archives.zipTree(it.asFile) } }) {
        include("skiko.mjs", "skiko.wasm", "js-reexport-symbols.mjs", "**/dist/js-joda.esm.js", "**/js-joda__core/*/LICENSE")
        include("**/fflate/*/esm/browser.js", "**/fflate/*/LICENSE")
        eachFile {
            if ("fflate" in relativePath.segments) {
                path = if (name == "browser.js") "fflate/browser.mjs" else "fflate/$name"
            } else if ("webjars" in relativePath.segments) {
                path = "js-joda/$name"
            }
        }
        includeEmptyDirs = false
    }
    from("page")
    dependsOn(":ditto3d-app:appIcons")
    from(project(":ditto3d-app").layout.buildDirectory.dir("icons")) {
        include("ditto3d.ico", "ditto3d-mark.png")
        rename("ditto3d.ico", "favicon.ico")
    }
    into(layout.buildDirectory.dir(siteName))
}

val site = registerSite("site", "production")
registerSite("developmentSite", "development")

tasks.register<Exec>("serve") {
    group = "application"
    dependsOn(site)
    val java = serviceOf<JavaToolchainService>().launcherFor {
        languageVersion.set(JavaLanguageVersion.of(libs.versions.jdk.get().toInt()))
    }
    executable = java.get().executablePath.asFile.absolutePath
    args(
        "-Dcontent.types.user.table=" + file("serve/content-types.properties"), "-m", "jdk.httpserver",
        "-d", layout.buildDirectory.dir("site").get().asFile.absolutePath, "-p", "8080", "-b", "127.0.0.1",
    )
}
