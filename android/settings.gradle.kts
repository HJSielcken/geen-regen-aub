pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "GeenRegenAub"

// The shared Kotlin, also compiled to JavaScript for the web app (../web).
include(":core:domain")
include(":web-bridge")
project(":web-bridge").projectDir = file("../web/bridge")

// -PwebOnly=true builds only the shared Kotlin for the web app, without the Android SDK
// (the relay's Docker build and the Web workflow do this).
if (providers.gradleProperty("webOnly").orNull != "true") {
    include(":app")
    include(":core:data")
    include(":core:ui")
    include(":feature:home")
    include(":feature:alerts")
    include(":feature:forecast")
    include(":feature:map")
    include(":widget")
}
