pluginManagement {
    repositories {
        maven { url = uri("https://mirrors.cloud.tencent.com/nexus/repository/maven-public/") }
        maven { url = uri("https://mirrors.cloud.tencent.com/nexus/repository/gradle-plugins/") }
        maven { url = uri("https://maven.aliyun.com/repository/google") }
        maven { url = uri("https://maven.aliyun.com/repository/gradle-plugin") }
        maven { url = uri("https://maven.aliyun.com/repository/public") }

        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

plugins {
    id("com.android.application") version "9.3.1" apply false
    id("com.android.library") version "9.3.1" apply false
    id("org.jetbrains.kotlin.jvm") version "2.2.10" apply false
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        maven { url = uri("https://mirrors.cloud.tencent.com/nexus/repository/maven-public/") }
        maven { url = uri("https://maven.aliyun.com/repository/google") }
        maven { url = uri("https://maven.aliyun.com/repository/public") }

        google()
        mavenCentral()
        maven { url = uri("${rootProject.projectDir}/libs/runtime/maven") }
    }
}

rootProject.name = "SystemUI"
include(":app")
include(":SystemUI-core")
include(":SystemUI-application")
include(":SystemUI-res")
include(":SystemUI-common")
include(":SystemUI-animation")
include(":SystemUI-plugin-core")
include(":SystemUI-plugin-processor")
include(":SystemUI-plugin")
include(":SystemUI-unfold")
include(":SystemUI-customization")
include(":SystemUI-clocks-common")
include(":SystemUI-shared")
include(":SystemUI-shared-biometrics")
include(":SystemUI-compose")
include(":SystemUI-accessibility-floatingmenu-res")
include(":SystemUI-utils-kairos")

// Product addon extensions. These modules are intentionally separate from the AOSP source mirror.
include(":addon_interface")
include(":addon_impl")
include(":addon_dagger")

// SysUI Ext Framework (reusable modernized OPPO-style decoupling framework, AOSP-mirror-free)
include(":sysui_ext_api")
include(":sysui_ext_runtime")
include(":sysui_ext_features")
include(":sysui_ext_features_impl")
include(":sysui_ext_product")
