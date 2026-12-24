plugins {
    alias(libs.plugins.kotlin.jvm)
}

kotlin {
    jvmToolchain(21)
}

dependencies {
    api(project(":addon_interface"))
    implementation(libs.jsr330)

    testImplementation(kotlin("test"))
}

tasks.test {
    useJUnitPlatform()
}
