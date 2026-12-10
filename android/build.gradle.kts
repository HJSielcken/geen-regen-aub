plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.multiplatform) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.sentry.android) apply false
}

// Kotlin/JS (the web app's shared code, ../web/bridge) uses the Node.js on the PATH instead of downloading it:
// with repositories in settings only (FAIL_ON_PROJECT_REPOS) there is no place for its download repository.
// Its own packages are installed with Node's npm (kotlin.js.yarn=false in gradle.properties, lockfile
// kotlin-js-store/package-lock.json). The web app itself (../web) uses pnpm.
allprojects {
    plugins.withType<org.jetbrains.kotlin.gradle.targets.js.nodejs.NodeJsPlugin> {
        extensions.getByType<org.jetbrains.kotlin.gradle.targets.js.nodejs.NodeJsEnvSpec>().download.set(false)
    }
    plugins.withType<org.jetbrains.kotlin.gradle.targets.js.nodejs.NodeJsRootPlugin> {
        extensions.getByType<org.jetbrains.kotlin.gradle.targets.js.nodejs.NodeJsEnvSpec>().download.set(false)
    }
}
