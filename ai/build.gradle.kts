plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.freedom.ai"
    compileSdk = 35
    defaultConfig { minSdk = 26 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    sourceSets {
        getByName("main").java.srcDirs("api", "config", "generation")
        getByName("test").java.srcDirs("test")
    }
}

dependencies {
    implementation(project(":runtime-log"))
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
