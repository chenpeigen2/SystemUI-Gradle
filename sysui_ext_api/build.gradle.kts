plugins {
    alias(libs.plugins.kotlin.jvm)
    id("java-library")
}

kotlin {
    jvmToolchain(21)
}

dependencies {
    api(libs.jsr330)
}
