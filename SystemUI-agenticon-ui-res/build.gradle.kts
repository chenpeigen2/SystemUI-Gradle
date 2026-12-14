plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "com.android.systemui.agenticon.ui"
    compileSdkPreview = "SysUISdk"

    defaultConfig {
        minSdk = 32
    }

    sourceSets {
        getByName("main") {
            res.srcDir("res")
            manifest.srcFile("AndroidManifest.xml")
        }
    }
}

