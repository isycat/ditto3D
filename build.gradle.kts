import ditto.gradle.PlatformCodeCheck
import io.gitlab.arturbosch.detekt.Detekt
import io.gitlab.arturbosch.detekt.extensions.DetektExtension
import org.gradle.api.tasks.testing.logging.TestExceptionFormat
import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension
import org.jetbrains.kotlin.gradle.plugin.mpp.DisableCacheInKotlinVersion
import org.jetbrains.kotlin.gradle.plugin.mpp.KotlinNativeCacheApi
import org.jetbrains.kotlin.gradle.plugin.mpp.KotlinNativeTarget
import org.jetbrains.kotlin.gradle.plugin.mpp.TestExecutable
import org.jetbrains.kotlin.gradle.targets.wasm.d8.D8EnvSpec
import org.jetbrains.kotlin.gradle.targets.wasm.d8.D8Plugin
import org.jetbrains.kotlin.konan.target.KonanTarget
import org.jlleitschuh.gradle.ktlint.KtlintExtension

plugins {
    base
    alias(libs.plugins.kotlin.multiplatform) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.isycat.fluent) apply false
    alias(libs.plugins.isycat.native) apply false
    alias(libs.plugins.ktlint) apply false
    alias(libs.plugins.detekt) apply false
}

group = "com.isycat"
version = "0.1.0-SNAPSHOT"

val detektSources = listOf("commonMain", "hostMain", "commonTest", "jvmMain", "jvmTest", "nativeMain", "mingwX64Main", "linuxX64Main", "macosArm64Main", "hidapiMain", "main", "test")
    .map { "src/$it/kotlin" }

val platformCode by tasks.registering(PlatformCodeCheck::class) {
    group = "verification"
    description = "Checks that single-OS APIs stay inside platform seams listed in platform-code.txt."
    root.set(layout.projectDirectory)
    manifest.set(layout.projectDirectory.file("platform-code.txt"))
    report.set(layout.buildDirectory.file("reports/platform-code.txt"))
    found.set(layout.buildDirectory.file("reports/platform-code-found.txt"))
    sources.from(
        subprojects.flatMap { sub ->
            listOf("src/commonMain/kotlin", "src/hostMain/kotlin", "src/jvmMain/kotlin", "src/nativeMain/kotlin", "src/main/kotlin")
                .map { sub.file(it) }
                .filter { it.isDirectory }
                .map { sub.fileTree(it) { include("**/*.kt") } }
        },
    )
}

val unitTests by tasks.registering {
    group = "verification"
    description = "Runs every module's unit tests on the JVM."
    dependsOn(platformCode)
}

tasks.register("test") {
    group = "verification"
    description = "Runs every module's unit tests on the JVM, as unitTests does."
    dependsOn(unitTests)
}

val lint by tasks.registering {
    group = "verification"
    description = "Runs ktlint and detekt across every module."
}

subprojects {
    group = rootProject.group
    version = rootProject.version

    apply(plugin = "org.jlleitschuh.gradle.ktlint")
    apply(plugin = "io.gitlab.arturbosch.detekt")

    configure<KtlintExtension> {
        version.set(rootProject.libs.versions.ktlint.asProvider())
        coloredOutput.set(false)
        filter {
            exclude { element -> element.file.path.contains("${File.separator}generated${File.separator}") }
        }
    }

    configure<DetektExtension> {
        buildUponDefaultConfig = true
        parallel = true
        config.setFrom(rootProject.file("config/detekt/detekt.yml"))
        source.from(detektSources)
    }

    configurations.matching { it.name == "detekt" }.configureEach {
        resolutionStrategy.eachDependency {
            if (requested.group == "org.jetbrains.kotlin") {
                useVersion(io.gitlab.arturbosch.detekt.getSupportedKotlinVersion())
            }
        }
    }

    tasks.withType<Detekt>().configureEach {
        jvmTarget = "22"
    }

    tasks.withType<Test>().configureEach {
        useJUnitPlatform()
        maxHeapSize = "1g"
        jvmArgs(
            "--enable-native-access=ALL-UNNAMED",
            "-Dsun.awt.noerasebackground=true",
            "-Dsun.java2d.d3d=false",
        )
        testLogging {
            events("failed")
            exceptionFormat = TestExceptionFormat.FULL
        }
    }

    unitTests {
        dependsOn(tasks.withType<Test>().matching { it.name == "test" || it.name == "jvmTest" })
    }

    lint {
        dependsOn(tasks.named("ktlintCheck"), tasks.named("detekt"))
    }

    @OptIn(ExperimentalWasmDsl::class)
    plugins.withType<D8Plugin> {
        the<D8EnvSpec>().installationDirectory.set(rootProject.layout.buildDirectory.dir("tools/d8"))
    }

    plugins.withId("org.jetbrains.kotlin.multiplatform") {
        val targets = the<KotlinMultiplatformExtension>().targets.withType<KotlinNativeTarget>()
        targets.matching { it.konanTarget == KonanTarget.MINGW_X64 }.configureEach {
            binaries.withType<TestExecutable>().configureEach {
                linkTaskProvider.configure { enabled = System.getProperty("os.name").startsWith("Windows") }
            }
        }
        targets.matching { it.konanTarget == KonanTarget.LINUX_X64 }.configureEach {
            binaries.all {
                linkTaskProvider.configure { enabled = System.getProperty("os.name") == "Linux" }
                @OptIn(KotlinNativeCacheApi::class)
                disableNativeCache(
                    DisableCacheInKotlinVersion.`2_4_21`,
                    "skiko's linuxX64 klib embeds Skia's static archives, which its compiler cache does not link",
                )
            }
        }
    }
}

val wasmCheck by tasks.registering {
    group = "verification"
    description = "Compiles WebAssembly targets across multiplatform modules."
    dependsOn(":ditto3d-core:compileKotlinWasmJs")
}

tasks.named("check") {
    group = "verification"
    description = "Runs unit tests, platform-code check, WebAssembly compilation, ktlint, and detekt across every module."
    dependsOn(unitTests, lint, wasmCheck)
}

apply(from = "hosting/hosting.gradle.kts")
