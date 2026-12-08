plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.isycat.native)
}

java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(libs.versions.jdk.get().toInt()))
    }
}

dependencies {
    testImplementation(kotlin("test"))
}
