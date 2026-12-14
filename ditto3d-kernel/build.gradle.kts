import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.isycat.native)
}

val nativeLibName = System.mapLibraryName("dittomesh")
val siblingNativeLib = rootProject.projectDir.resolve("../dittomesh/target/release/$nativeLibName")

val bundleNativeLib by tasks.registering(Copy::class) {
    description = "Copies the built dittomesh native library into classpath resources for standalone packaging."
    if (siblingNativeLib.isFile) {
        from(siblingNativeLib)
        into(layout.buildDirectory.dir("generated-native/native"))
    }
}

kotlin {
    jvmToolchain(libs.versions.jdk.get().toInt())
    jvm()
    @OptIn(ExperimentalWasmDsl::class)
    wasmJs { d8() }

    sourceSets {
        jvmMain {
            kotlin.srcDir("src/main/kotlin")
            resources.srcDir(bundleNativeLib.map { layout.buildDirectory.dir("generated-native").get() })
        }
        jvmTest {
            kotlin.srcDir("src/test/kotlin")
            dependencies { implementation(kotlin("test")) }
        }
    }
}
