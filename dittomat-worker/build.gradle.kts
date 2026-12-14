import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl

plugins {
    alias(libs.plugins.kotlin.multiplatform)
}

kotlin {
    @OptIn(ExperimentalWasmDsl::class)
    wasmJs {
        outputModuleName.set("dittomat-worker")
        d8()
        binaries.executable()
    }

    sourceSets {
        wasmJsMain.dependencies { implementation(project(":dittomat-editor")) }
    }
}
