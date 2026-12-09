plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.isycat.fluent)
}

kotlin {
    jvmToolchain(libs.versions.jdk.get().toInt())
    jvm()

    sourceSets {
        commonMain.dependencies {
            api(project(":ditto3d-core"))
            api(project(":ditto3d-viewport"))
            api(libs.editor.module.api)
            api(libs.fluent.core)
            implementation(libs.compose.runtime)
            implementation(libs.compose.foundation)
            implementation(libs.kotlinx.coroutines.core)
            implementation(libs.kotlinx.serialization.json)
            implementation(libs.toolkit.app.shell)
            implementation(libs.toolkit.widgets)
            implementation(libs.toolkit.files)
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

fluent {
    bundles {
        create("dittomat") {
            packageName.set("com.isycat.dittomat.i18n")
            objectName.set("DittoMatStrings")
            sourceDir.set(layout.projectDirectory.dir("src/commonMain/fluent"))
            locale.set("en")
            embedResources.set(true)
        }
    }
}
