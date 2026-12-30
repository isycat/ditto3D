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

/**
 * Packs what others made (third-party/third-party.txt) into a Kotlin file with its licence texts, for About. Fails when a
 * library of the desktop programs or the browser app isn't in the list.
 */
val thirdPartyLicences by tasks.registering {
    class Line(fields: List<String>) {
        val name = fields[2]
        val whose = fields[3]
        val licences = fields[4].split(' ')
        val from = fields[5].split(' ')
        val texts = fields[6].split(' ')
    }

    val list = rootProject.layout.projectDirectory.file("third-party/third-party.txt")
    val texts = rootProject.layout.projectDirectory.dir("third-party/licenses")
    val out = layout.buildDirectory.dir("generated/thirdParty")
    val libraries = objects.setProperty<String>()
    val desktops = listOf("linuxX64", "mingwX64", "macosArm64").map { "${it}CompileKlibraries" }
    for (built in desktops + "wasmJsRuntimeClasspath") {
        libraries.addAll(
            configurations.named(built).flatMap { it.incoming.resolutionResult.rootComponent }.map { root ->
                val seen = LinkedHashSet<ResolvedComponentResult>()
                val waiting = ArrayDeque(listOf(root))
                while (waiting.isNotEmpty()) {
                    val next = waiting.removeFirst()
                    if (seen.add(next)) next.dependencies.filterIsInstance<ResolvedDependencyResult>().mapTo(waiting) { it.selected }
                }
                seen.mapNotNull { it.id as? ModuleComponentIdentifier }.map { "${it.group}:${it.module}" }
            },
        )
    }
    inputs.file(list).withPathSensitivity(PathSensitivity.NONE)
    inputs.dir(texts).withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.property("libraries", libraries)
    outputs.dir(out)
    outputs.cacheIf { true }
    doLast {
        val rows = list.asFile.readLines().filter { it.isNotBlank() && !it.startsWith("#") }.map { row -> row.split("|").map { it.trim() } }
        val allowed = rows.single { it[0] == "allow" }[1].split(' ').toSet()
        val written = rows.filter { it[0] != "allow" }
        written.forEach { check(it[0] in setOf("module", "part") && it.size == 7) { "Not a line of ${list.asFile.name}: $it" } }
        val lines = written.map { Line(it) }
        val patterns = written.filter { it[0] == "module" }.flatMap { it[1].split(' ') }
            .map { pattern -> Regex(pattern.split('*').joinToString(".*") { Regex.escape(it) }) }
        val named = lines.flatMap { it.texts }.toSet()
        val there = texts.asFile.walk().filter { it.isFile }.map { it.relativeTo(texts.asFile).invariantSeparatorsPath }.toSet()
        val problems = libraries.get().filter { library -> patterns.none { it.matches(library) } }.map { "no module line covers $it" } +
            lines.flatMap { it.licences }.filter { it !in allowed }.map { "the licence $it is not allowed" } +
            (named - there).map { "there is no text $it" } + (there - named).map { "no line names the text $it" }
        check(problems.isEmpty()) { "third-party/third-party.txt is not right:\n" + problems.distinct().joinToString("\n") }

        // A constant of a class file holds at most 65535 bytes.
        fun pieces(text: String) = text.chunked(16000).joinToString(",\n        ", "listOf(\n        ", ",\n    )") { piece ->
            piece.asIterable().joinToString("", "\"", "\"") {
                when (it) {
                    '\n' -> "\\n"
                    '\t' -> "\\t"
                    '\u000c' -> ""
                    '"', '\\', '$' -> "\\$it"
                    else -> it.toString()
                }
            }
        }
        val numbers = named.sorted().withIndex().associate { (at, name) -> name to at }
        val held = numbers.map { (name, at) ->
            val text = texts.file(name).asFile.readText().replace("\r\n", "\n").trimEnd()
            "    private fun text$at() = ${pieces(text)}"
        }
        val licences = lines.map { line ->
            val about = "${line.whose}.\n\nLicence: ${line.licences.joinToString(", ")}\n${line.from.joinToString("\n")}"
            "        licence(${pieces(line.name)}, ${pieces(about)}, ${line.texts.joinToString { "text${numbers.getValue(it)}()" }}),"
        }
        out.get().file("ThirdPartyLicences.kt").asFile.writeText(
            """
            |package com.isycat.ditto3d.app
            |
            |import com.isycat.compose.ditto.Licence
            |
            |/** What ditto3D holds that others made, from third-party/third-party.txt. */
            |internal object ThirdPartyLicences {
            |    fun all(): List<Licence> = listOf(
            |${licences.joinToString("\n")}
            |    )
            |
            |    private fun licence(name: List<String>, about: List<String>, vararg texts: List<String>) =
            |        Licence(name.joinToString(""), (listOf(about) + texts).joinToString("\n\n" + "-".repeat(80) + "\n\n") { it.joinToString("") })
            |
            |${held.joinToString("\n\n")}
            |}
            |
            """.trimMargin(),
        )
    }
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
        commonMain { kotlin.srcDir(thirdPartyLicences) }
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

// What the tests draw stays in their process, outside its heap: in one process it filled a machine of 32 GB.
tasks.withType<Test>().configureEach {
    setForkEvery(15)
}
