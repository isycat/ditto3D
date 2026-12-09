plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.isycat.native)
}

java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(libs.versions.jdk.get().toInt()))
    }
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

sourceSets.main {
    resources.srcDir(bundleNativeLib.map { layout.buildDirectory.dir("generated-native").get() })
}

dependencies {
    testImplementation(kotlin("test"))
}
