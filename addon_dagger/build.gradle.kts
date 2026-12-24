plugins {
    alias(libs.plugins.kotlin.jvm)
}

kotlin {
    jvmToolchain(21)
}

dependencies {
    api(project(":addon_interface"))
    api(project(":addon_impl"))
    implementation(libs.dagger)
}
