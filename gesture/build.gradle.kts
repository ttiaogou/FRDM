plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
}
android {
    namespace = "com.freedom.gesture"
    compileSdk = 35
    defaultConfig { minSdk = 26 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    sourceSets["main"].manifest.srcFile("AndroidManifest.xml")
    kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
}
kotlin {
    sourceSets["main"].kotlin.srcDirs("api", "algorithm", "execution", "android")
    sourceSets["test"].kotlin.srcDir("test")
}
dependencies {
    implementation(project(":runtime-log"))
    testImplementation("junit:junit:4.13.2")
}
