plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
}
android {
    namespace = "com.freedom.business.receivedgreetings"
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
    implementation(project(":runtime-log"))

    implementation(project(":conversation"))
    implementation(project(":gesture"))
    implementation(project(":transactions"))
    implementation(project(":message"))
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.mockito:mockito-core:5.14.2")
}
