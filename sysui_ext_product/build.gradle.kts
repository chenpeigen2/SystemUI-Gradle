plugins {
    alias(libs.plugins.kotlin.jvm)
    id("java-library")
    id("application")
    id("com.google.devtools.ksp")
}

kotlin {
    jvmToolchain(21)
}

dependencies {
    implementation(project(":sysui_ext_api"))
    implementation(project(":sysui_ext_runtime"))
    implementation(project(":sysui_ext_features"))
    implementation(project(":sysui_ext_features_impl"))
    implementation(libs.dagger)
    implementation(libs.jsr330)
    ksp(libs.dagger.compiler)

    testImplementation(kotlin("test"))
}

application {
    mainClass.set("org.aosp.sysui.ext.product.HelloWorldMainKt")
}

tasks.test {
    useJUnitPlatform()
}
