// The shared Kotlin (core:domain) compiled to an ES module for the web app (web/), with a small
// JavaScript-friendly surface: plain numbers, arrays and objects instead of Kotlin types.
// `./gradlew -PwebOnly=true :web-bridge:jsNodeProductionLibraryDistribution` (from android/) builds it into
// build/dist/js/productionLibrary, where web/vite.config.ts looks for it (`pnpm bridge` does both).
plugins {
    alias(libs.plugins.kotlin.multiplatform)
}

kotlin {
    js {
        outputModuleName = "bridge"
        nodejs()
        useEsModules()
        binaries.library()
        generateTypeScriptDefinitions()
    }

    compilerOptions {
        optIn.add("kotlin.js.ExperimentalJsExport")
    }

    sourceSets {
        jsMain.dependencies {
            implementation(project(":core:domain"))
        }
    }
}
