plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.freedom.accessibility"
    compileSdk = 35
    defaultConfig { minSdk = 26 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    sourceSets["main"].manifest.srcFile("AndroidManifest.xml")
    sourceSets["main"].java.srcDir("service")
    kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
}


dependencies {
    implementation(project(":runtime-log"))

    implementation(project(":gesture"))
    implementation(project(":private-messages"))
    implementation(project(":received-greetings"))
    implementation(project(":nearby-browse"))
    implementation(project(":dynamic-browsing"))
    implementation(project(":conversation"))
    implementation(project(":transactions"))
    implementation(project(":input"))
    implementation(project(":ai"))
    implementation(project(":ocr"))
    testImplementation("junit:junit:4.13.2")
}
