plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
}
android {
    namespace = "com.freedom.business.dynamicbrowsing"
    compileSdk = 35
    defaultConfig { minSdk = 26 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    sourceSets {
        getByName("main").java.srcDir("main")
        getByName("test").java.srcDir("test")
        getByName("test").resources.srcDir("test/fixtures")
    }
}
dependencies {
    implementation(project(":runtime"))
    implementation(project(":accessibility"))
    implementation(project(":gesture"))
    implementation(project(":reading"))
    implementation(project(":transactions"))
    implementation(project(":ocr"))
    testImplementation("junit:junit:4.13.2")
}
