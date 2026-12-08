plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
}
android {
    namespace = "com.freedom.transactions"
    compileSdk = 35
    defaultConfig { minSdk = 26 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    sourceSets {
        getByName("main").java.srcDirs("message", "navigation", "profile", "conversation")
        getByName("test").java.srcDirs("test")
    }
}
dependencies {
    implementation(project(":runtime"))
    implementation(project(":accessibility"))
    implementation(project(":gesture"))
    implementation(project(":input"))
    implementation(project(":message"))
    implementation(project(":ai"))
    implementation(project(":conversation"))
    implementation(project(":ocr"))
    testImplementation("junit:junit:4.13.2")
}
