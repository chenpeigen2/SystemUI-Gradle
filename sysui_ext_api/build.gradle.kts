plugins {
    alias(libs.plugins.kotlin.jvm)
    id("java-library")
}

kotlin {
    jvmToolchain(25)
}

dependencies {
    api(libs.jsr330)
}
