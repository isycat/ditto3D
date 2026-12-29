import org.gradle.api.credentials.HttpHeaderCredentials
import org.gradle.authentication.http.HttpHeaderAuthentication

rootProject.name = "ditto3D"

pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
        maven("https://repo.isycat.com") {
            val token = System.getenv("ISYCAT_REPO_MASTER_TOKEN")
            if (!token.isNullOrBlank()) {
                credentials(HttpHeaderCredentials::class) {
                    name = "Authorization"
                    value = "Bearer $token"
                }
                authentication { create<HttpHeaderAuthentication>("header") }
            }
            content {
                includeGroupAndSubgroups("com.isycat")
                includeGroupAndSubgroups("cat.isy")
            }
        }
    }
}

plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

dependencyResolutionManagement {
    repositories {
        mavenCentral()
        google {
            content { includeGroupByRegex("""androidx\..*""") }
        }
        maven("https://repo.isycat.com") {
            val token = System.getenv("ISYCAT_REPO_MASTER_TOKEN")
            if (!token.isNullOrBlank()) {
                credentials(HttpHeaderCredentials::class) {
                    name = "Authorization"
                    value = "Bearer $token"
                }
                authentication { create<HttpHeaderAuthentication>("header") }
            }
            content {
                includeGroupAndSubgroups("com.isycat")
                includeGroupAndSubgroups("cat.isy")
            }
        }
    }
}

include(":ditto3d-kernel")
include(":ditto3d-core")
include(":ditto3d-viewport")
include(":dittomat-editor")
include(":dittomat-worker")
include(":ditto3d-viewport-worker")
include(":ditto3d-editor")
include(":ditto3d-program")
include(":ditto3d-web")
