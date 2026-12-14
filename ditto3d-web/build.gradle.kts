import io.gitlab.arturbosch.detekt.Detekt
import org.gradle.kotlin.dsl.support.serviceOf
import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl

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
    pageLibraries("org.jetbrains.skiko:skiko-js-wasm-runtime:${libs.versions.skiko.get()}")
    pageLibraries("org.webjars.npm:js-joda__core:3.2.0")
}

apply(from = rootProject.file("gradle/d8-skiko.gradle.kts"))

tasks.named<ProcessResources>("wasmJsTestProcessResources") {
    from(project(":ditto3d-editor").file("src/wasmJsMain/resources"))
}

val kernelRoot = providers.gradleProperty("dittomeshDir").map(::file)
    .orElse(rootProject.layout.projectDirectory.dir("../dittomesh").asFile)
val kernelTarget = layout.buildDirectory.dir("cargo")
val kernel = tasks.register<Exec>("buildKernel") {
    workingDir(kernelRoot.get())
    environment("CARGO_TARGET_DIR", kernelTarget.get().asFile)
    commandLine("cargo", "build", "--locked", "--release", "--target", "wasm32-unknown-unknown", "-p", "dittomesh-wasm")
}
val site = tasks.register<Sync>("site") {
    group = "build"
    dependsOn(kernel, "wasmJsProductionExecutableCompileSync")
    val output = "compileSync/wasmJs/main/productionExecutable"
    from(layout.buildDirectory.dir("$output/kotlin")) { include("*.mjs") }
    from(layout.buildDirectory.dir("$output/optimized")) { include("*.wasm") }
    from(kernelTarget.map { it.file("wasm32-unknown-unknown/release/dittomesh_wasm.wasm") })
    from(project(":ditto3d-editor").file("src/wasmJsMain/resources"))
    from(project(":ditto3d-viewport").file("src/wasmJsMain/resources"))
    val archives = serviceOf<ArchiveOperations>()
    from(pageLibraries.elements.map { files -> files.map { archives.zipTree(it.asFile) } }) {
        include("skiko.mjs", "skiko.wasm", "js-reexport-symbols.mjs", "**/dist/js-joda.esm.js", "**/js-joda__core/*/LICENSE")
        eachFile { if ("webjars" in relativePath.segments) path = "js-joda/$name" }
        includeEmptyDirs = false
    }
    from("page")
    into(layout.buildDirectory.dir("site"))
}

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
