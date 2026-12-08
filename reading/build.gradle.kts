plugins {
    id("org.jetbrains.kotlin.jvm")
}
kotlin {
    jvmToolchain(17)
    sourceSets["main"].kotlin.srcDir("algorithm")
    sourceSets["test"].kotlin.srcDir("test")
}
dependencies {
    testImplementation("junit:junit:4.13.2")
}
