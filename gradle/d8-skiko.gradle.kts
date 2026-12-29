import org.apache.tools.ant.filters.ConcatFilter
import org.gradle.kotlin.dsl.support.serviceOf

val d8Skiko by configurations.creating {
    isCanBeConsumed = false
    isTransitive = false
}
val versions = extensions.getByType<VersionCatalogsExtension>().named("libs")
dependencies.add(d8Skiko.name, "org.jetbrains.skiko:skiko-wasm-js:${versions.findVersion("skiko").get().requiredVersion}:skiko-runtime")

// The development test linker retains Skiko imports. d8 loads the same Maven binary
// through its filesystem API, whereas the production ES module uses browser fetch.
// Skiko loads before any test, so it also brings what d8 lacks of a browser.
tasks.named<ProcessResources>("wasmJsTestProcessResources") {
    inputs.property("d8SkikoPatch", 3)
    val crypto = rootProject.file("gradle/d8-crypto.mjs")
    inputs.file(crypto)
    val archives = serviceOf<ArchiveOperations>()
    val jars = d8Skiko.elements.map { files -> files.map { archives.zipTree(it.asFile) } }
    from(jars) { include("skiko.wasm", "js-reexport-symbols.mjs") }
    from(jars) {
        include("skiko.mjs")
        filter<ConcatFilter>("prepend" to crypto)
        filter { line ->
            line.replace(
                "loadSkikoWASM()",
                """loadSkikoWASM({ locateFile: f => f, wasmBinary: read(import.meta.url.replace(/\.mjs$/, '.wasm'), 'binary') })""",
            )
        }
    }
}
