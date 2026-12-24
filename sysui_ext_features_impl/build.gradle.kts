plugins {
    alias(libs.plugins.kotlin.jvm)
    id("java-library")
    id("com.google.devtools.ksp")
}

kotlin {
    jvmToolchain(21)
}

dependencies {
    implementation(project(":sysui_ext_features"))
    implementation(project(":sysui_ext_api"))
    implementation(project(":sysui_ext_runtime"))
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.jsr330)
    compileOnly(libs.dagger)
    ksp(libs.dagger.compiler)
}
