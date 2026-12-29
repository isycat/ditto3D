import org.jetbrains.kotlin.gradle.ExperimentalKotlinGradlePluginApi
import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl
import org.jetbrains.kotlin.gradle.plugin.mpp.KotlinNativeTarget
import org.jetbrains.kotlin.konan.target.HostManager
import org.jetbrains.kotlin.konan.target.KonanTarget
import java.util.concurrent.TimeUnit

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.isycat.native)
}

val useLocalDittomesh = providers.gradleProperty("dittomeshLocal").map { it.toBoolean() }.getOrElse(false)
val nativeLibName = System.mapLibraryName("dittomesh")
val siblingDittomeshDir = providers.gradleProperty("dittomeshDir").orNull?.let(::File)?.takeIf { it.isDirectory }
    ?: rootProject.projectDir.resolve("../dittoMESH-kernel").takeIf { it.isDirectory }
    ?: rootProject.projectDir.resolve("../dittomesh")
val siblingNativeDir = siblingDittomeshDir.resolve("target/release")
val siblingNativeLib = siblingNativeDir.resolve(nativeLibName)
val siblingIncludeDir = siblingDittomeshDir.resolve("include")

configurations.all {
    resolutionStrategy.cacheChangingModulesFor(
        if (System.getenv("CI") != null) 0 else 5,
        if (System.getenv("CI") != null) TimeUnit.SECONDS else TimeUnit.MINUTES,
    )
}

fun rustStaticTarget(target: KonanTarget): String? = when (target) {
    KonanTarget.MINGW_X64 -> "x86_64-pc-windows-gnu"
    KonanTarget.LINUX_X64 -> "x86_64-unknown-linux-gnu"
    KonanTarget.MACOS_ARM64 -> "aarch64-apple-darwin"
    KonanTarget.IOS_ARM64 -> "aarch64-apple-ios"
    KonanTarget.IOS_SIMULATOR_ARM64 -> "aarch64-apple-ios-sim"
    KonanTarget.ANDROID_ARM64 -> "aarch64-linux-android"
    else -> null
}

/** Mobile archives are opt-in: they need extra Rust targets (`rustup target add ...`) that desktop work does not. */
val buildMobileKernel = providers.gradleProperty("dittomeshMobile").map { it.toBoolean() }.getOrElse(false)

/** Set by `-PwindowsFromLinux=true`: a Linux machine then builds the Windows program whole (README, "Windows from Linux"). */
val windowsFromLinux = HostManager.hostIsLinux && providers.gradleProperty("windowsFromLinux").map { it.toBoolean() }.getOrElse(false)

fun matchesHostOs(target: KonanTarget): Boolean = when (target) {
    KonanTarget.MINGW_X64 -> HostManager.hostIsMingw || windowsFromLinux
    KonanTarget.LINUX_X64 -> HostManager.hostIsLinux
    KonanTarget.MACOS_ARM64 -> HostManager.hostIsMac
    KonanTarget.IOS_ARM64, KonanTarget.IOS_SIMULATOR_ARM64 -> buildMobileKernel && HostManager.hostIsMac
    KonanTarget.ANDROID_ARM64 -> buildMobileKernel
    else -> false
}

fun staticKernelArchive(target: KonanTarget): File? {
    val rustTarget = rustStaticTarget(target) ?: return null
    return siblingDittomeshDir.resolve("target/$rustTarget/release/libdittomesh.a")
}

val bundleNativeLib by tasks.registering(Copy::class) {
    description = "Copies a locally built dittomesh native library into classpath resources when -PdittomeshLocal=true."
    if (useLocalDittomesh && siblingNativeLib.isFile) {
        from(siblingNativeLib)
        into(layout.buildDirectory.dir("generated-native/native"))
    }
}

kotlin {
    jvmToolchain(libs.versions.jdk.get().toInt())
    jvm()
    @OptIn(ExperimentalKotlinGradlePluginApi::class)
    applyDefaultHierarchyTemplate {
        common {
            group("native") {
                group("desktopNative") {
                    withMingwX64()
                    withLinuxX64()
                    withMacosArm64()
                }
                group("mobileNative") {
                    withIos()
                    withAndroidNative()
                }
            }
        }
    }
    val nativeTargets = listOf(
        mingwX64(),
        linuxX64(),
        macosArm64(),
        iosArm64(),
        iosSimulatorArm64(),
        androidNativeArm64(),
    )
    for (target: KotlinNativeTarget in nativeTargets) {
        val rustTarget = rustStaticTarget(target.konanTarget)
        val staticArchive = staticKernelArchive(target.konanTarget)
        val canBuildStatic = rustTarget != null &&
            staticArchive != null &&
            matchesHostOs(target.konanTarget) &&
            siblingDittomeshDir.resolve("Cargo.toml").isFile
        val buildStatic = if (canBuildStatic) {
            tasks.register<Exec>("buildDittomeshStatic${target.name.replaceFirstChar(Char::uppercase)}") {
                group = "build"
                description = "Builds static libdittomesh.a for $rustTarget via Cargo."
                workingDir = siblingDittomeshDir
                if (target.konanTarget == KonanTarget.MINGW_X64) {
                    val konanDeps = File(System.getProperty("user.home"), ".konan/dependencies")
                    val mingwBin = konanDeps.listFiles()
                        ?.firstOrNull { it.isDirectory && it.name.startsWith("msys2-mingw-w64-x86_64") }
                        ?.resolve("bin")
                    if (mingwBin != null && mingwBin.isDirectory) {
                        val currentPath = System.getenv("PATH").orEmpty()
                        environment("PATH", "${mingwBin.absolutePath}${File.pathSeparator}$currentPath")
                    }
                }
                commandLine(
                    "cargo",
                    "rustc",
                    "-p",
                    "dittomesh-ffi",
                    "--release",
                    "--target",
                    rustTarget,
                    "--lib",
                    "--crate-type",
                    "staticlib",
                )
                val sources = listOf("crates/dittomesh-core", "crates/dittomesh-gpu", "crates/dittomesh-ffi", "zig", "include", ".cargo")
                val settings = listOf("Cargo.toml", "Cargo.lock", "rust-toolchain.toml")
                inputs.files(sources.map { siblingDittomeshDir.resolve(it) }, settings.map { siblingDittomeshDir.resolve(it) })
                    .withPropertyName("kernelSources")
                    .ignoreEmptyDirectories()
                    .withPathSensitivity(PathSensitivity.RELATIVE)
                for (variable in listOf("DITTOMESH_CPU", "RUSTFLAGS")) {
                    inputs.property(variable, providers.environmentVariable(variable).orElse(""))
                }
                // A fresh checkout with the same kernel takes the archive from Gradle's build cache instead of compiling it again.
                outputs.cacheIf("the archive depends on the kernel's sources and the toolchain they pin") { true }
                outputs.file(staticArchive)
            }
        } else {
            null
        }
        target.compilations.getByName("main").cinterops.create("dittomesh") {
            definitionFile.set(project.file("src/nativeInterop/cinterop/dittomesh.def"))
            includeDirs(siblingIncludeDir)
            if (staticArchive != null && (canBuildStatic || staticArchive.isFile)) {
                extraOpts("-libraryPath", staticArchive.parentFile.absolutePath, "-staticLibrary", staticArchive.name)
                tasks.named(interopProcessingTaskName) {
                    if (buildStatic != null) dependsOn(buildStatic)
                    inputs.file(staticArchive)
                }
            }
        }
    }
    @OptIn(ExperimentalWasmDsl::class)
    wasmJs { d8() }

    sourceSets {
        jvmMain {
            kotlin.srcDir("src/main/kotlin")
            resources.srcDir(bundleNativeLib.map { layout.buildDirectory.dir("generated-native").get() })
            dependencies {
                implementation(libs.dittomesh.kernel)
            }
        }
        jvmTest {
            kotlin.srcDir("src/test/kotlin")
            dependencies { implementation(kotlin("test")) }
        }
        nativeMain {
            dependencies { implementation(libs.kotlinx.atomicfu) }
        }
        getByName("desktopNativeMain").dependencies { implementation(libs.ditto3d.renderer) }
        nativeTest {
            dependencies { implementation(kotlin("test")) }
        }
    }
}
