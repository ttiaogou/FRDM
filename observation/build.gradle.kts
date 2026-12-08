plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.freedom.observation"
    compileSdk = 35
    defaultConfig { minSdk = 23 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
}

kotlin {
    sourceSets["main"].kotlin.srcDirs("api", "event", "logging", "incident", "metrics", "storage", "export")
    sourceSets["test"].kotlin.srcDir("test")
}

dependencies { testImplementation("junit:junit:4.13.2") }
