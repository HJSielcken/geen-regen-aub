import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// Kotlin Multiplatform: the Android app uses the JVM build, the web app (web/) the JavaScript one through
// :web:bridge. Shared logic lives in commonMain; code that still needs java.time stays in jvmMain.
plugins {
    alias(libs.plugins.kotlin.multiplatform)
}

kotlin {
    jvm {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
    }
    js {
        nodejs()
    }

    sourceSets {
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
        jvmTest.dependencies {
            implementation(libs.junit)
        }
    }
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

// `test` runs the JVM tests, as before the move to Multiplatform (CI runs :core:domain:test).
val jvmTest = tasks.named<Test>("jvmTest")
tasks.register<Test>("test") {
    val jvm = jvmTest.get()
    testClassesDirs = jvm.testClassesDirs
    classpath = jvm.classpath
}
