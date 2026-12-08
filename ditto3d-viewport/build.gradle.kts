plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.compose)
}

kotlin {
    jvmToolchain(libs.versions.jdk.get().toInt())
    jvm()

    sourceSets {
        commonMain.dependencies {
            api(project(":ditto3d-core"))
            implementation(libs.compose.runtime)
            implementation(libs.compose.foundation)
            implementation(libs.toolkit.widgets)
        }
        jvmMain.dependencies {
            api(project(":ditto3d-kernel"))
            implementation(libs.toolkit.ui)
        }
        jvmTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.skiko.windows)
        }
    }
}
