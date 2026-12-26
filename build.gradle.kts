plugins {
    id("com.android.application") apply false
    id("com.android.library") apply false
    // KSP：用于跑 Dagger/Room 注解处理器（KAPT 1.9+ 与 Gradle 9.5 不兼容，改用 KSP）
    // KSP 2.2.10-2.0.2 对齐 AGP builtInKotlin 提供的 Kotlin 2.2.10
    id("com.google.devtools.ksp") version "2.2.10-2.0.2" apply false
}

// SysUISdk's source-identical libcore/DDMS slice is a platform optional library.
// Keep it on javac/Kotlin/R8/test classpaths, but outside android.jar's mockable
// transform. Never use implementation or disable UnitTest to work around this.
// Requires generator 045.3+; an older SDK fails with OPTIONAL_LIB_NOT_FOUND.
// See ADR 0006 and docs/issues/2026-10-03-sdk-optional-bridge-implementation.md.
subprojects {
    listOf("com.android.application", "com.android.library").forEach { pluginId ->
        pluginManager.withPlugin(pluginId) {
            extensions.configure<com.android.build.api.dsl.CommonExtension> {
                useLibrary("com.android.systemui.platform.bridge")
            }
        }
    }
}

// JVM modules do not get AGP's bootclasspath automatically. Reuse the app's
// public SDK provider so local.properties (including Windows escaping) and SDK
// environment variables have exactly the same meaning throughout the build.
project(":app").pluginManager.withPlugin("com.android.application") {
    val sdkDirectory = project(":app").extensions
        .getByType<com.android.build.api.variant.ApplicationAndroidComponentsExtension>()
        .sdkComponents.sdkDirectory
    val common = project(":SystemUI-common")
    common.pluginManager.withPlugin("java-library") {
        common.dependencies.add("compileOnly", files(sdkDirectory.map {
            it.file("platforms/android-SysUISdk/android.jar").also { jar ->
                check(jar.asFile.isFile) { "Missing SysUISdk platform: ${jar.asFile}" }
            }
        }))
    }
}

// Inject framework.jar + internal flags jars into every Java/Kotlin compile.
// SYSOPS: AOSP-only jars provide hidden APIs (aconfig Flags, @hide classes).
allprojects {
    gradle.projectsEvaluated {
        val frameworkJar = file("${rootProject.projectDir}/libs/compile/jars/framework.jar")
        val internalFlagsJars = listOf(
            file("${rootProject.projectDir}/libs/runtime/jars/systemui-flags.jar"),
            file("${rootProject.projectDir}/libs/runtime/jars/monet.jar")
        ).filter { it.exists() }
        val serverNotificationFlagsJar = file("${rootProject.projectDir}/libs/runtime/jars/notification-flags.jar")
        val jdkBootstrapExtJar: File? = run {
            val jmod = file("${System.getProperty("java.home")}/jmods/java.base.jmod")
            if (!jmod.isFile) return@run null
            val outJar = rootProject.layout.buildDirectory.file("tmp/jdk-javac-bootstrap-ext-v4.jar").get().asFile
            if (!outJar.isFile || outJar.lastModified() < jmod.lastModified()) {
                outJar.parentFile.mkdirs()
                java.util.zip.ZipFile(jmod).use { zin ->
                    java.util.jar.JarOutputStream(outJar.outputStream().buffered()).use { zout ->
                        val entries = zin.entries()
                        while (entries.hasMoreElements()) {
                            val e = entries.nextElement()
                            if (
                                !e.isDirectory &&
                                    e.name.endsWith(".class") &&
                                    (e.name.startsWith("classes/java/lang/constant/") ||
                                        e.name.startsWith("classes/java/lang/runtime/") ||
                                        e.name == "classes/java/lang/Enum.class" ||
                                        e.name == "classes/java/lang/Enum\$EnumDesc.class" ||
                                        e.name.startsWith("classes/java/lang/invoke/TypeDescriptor") ||
                                        e.name.startsWith("classes/java/lang/invoke/ConstantBootstraps"))
                            ) {
                                val targetName = e.name.removePrefix("classes/")
                                zout.putNextEntry(java.util.jar.JarEntry(targetName))
                                zin.getInputStream(e).use { it.copyTo(zout) }
                                zout.closeEntry()
                            }
                        }
                    }
                }
            }
            outJar
        }
        val isAndroidProject =
            this@allprojects.plugins.hasPlugin("com.android.application") ||
                this@allprojects.plugins.hasPlugin("com.android.library")
        tasks.withType<JavaCompile>().configureEach {
            // Compile with JDK 25 toolchain while emitting Java 21 bytecode to match
            // Kotlin 2.2.10 (max JvmTarget 24, project target JVM_21) and Android D8/ART.
            sourceCompatibility = JavaVersion.VERSION_21.toString()
            targetCompatibility = JavaVersion.VERSION_21.toString()
            if (isAndroidProject && jdkBootstrapExtJar != null) {
                val patchPath = jdkBootstrapExtJar.absolutePath
                options.compilerArgumentProviders.add(
                    org.gradle.process.CommandLineArgumentProvider {
                        listOf(
                            "--patch-module", "java.base=$patchPath",
                            "--add-exports", "java.base/java.lang.constant=ALL-UNNAMED",
                            "--add-exports", "java.base/java.lang.runtime=ALL-UNNAMED",
                        )
                    }
                )
            }
            if (frameworkJar.exists()) {
                classpath = files(frameworkJar) + classpath
            }
            // 把 server notification flags jar 放在 classpath 前面 (优先解析)
            // 否则 framework.jar 同名 stub 会遮蔽它
            if (serverNotificationFlagsJar.exists()) {
                classpath = files(serverNotificationFlagsJar) + classpath
            }
            // 添加 internalFlagsJars 到 JavaCompile (供 kotlin 的 javac 调用)
            classpath = files(internalFlagsJars) + classpath
        }
        // KotlinCompile: do NOT add framework.jar here. It pollutes the Compose runtime's
        // inline metadata lookup (Kotlin can't find inline bodies for CompositionLocal.getCurrent,
        // remember, etc., giving "Couldn't inline method call" internal errors).
        // framework.jar is added only to JavaCompile.classpath above for Java code; Kotlin code
        // sees the same hidden-API classes via SDK SysUISdk merge + AGP's automatic classpath.
        tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>().configureEach {
            compilerOptions {
                jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_21)
            }
        }
    }
}
