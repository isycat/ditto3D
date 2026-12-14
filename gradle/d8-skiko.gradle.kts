import org.gradle.kotlin.dsl.support.serviceOf

val d8Skiko by configurations.creating {
    isCanBeConsumed = false
    isTransitive = false
}
val versions = extensions.getByType<VersionCatalogsExtension>().named("libs")
dependencies.add(d8Skiko.name, "org.jetbrains.skiko:skiko-js-wasm-runtime:${versions.findVersion("skiko").get().requiredVersion}")

// The development test linker retains Skiko imports. d8 loads the same Maven binary
// through its filesystem API, whereas the production ES module uses browser fetch.
tasks.named<ProcessResources>("wasmJsTestProcessResources") {
    val archives = serviceOf<ArchiveOperations>()
    val jars = d8Skiko.elements.map { files -> files.map { archives.zipTree(it.asFile) } }
    from(jars) { include("skiko.wasm", "js-reexport-symbols.mjs") }
    from(jars) {
        include("skiko.mjs")
        filter { line ->
            line.replace(
                "awaitSkiko = loadSkikoWASM()",
                """awaitSkiko = loadSkikoWASM({ locateFile: f => f, wasmBinary: read(import.meta.url.replace(/\.mjs$/, '.wasm'), 'binary') })""",
            )
        }
    }
}
