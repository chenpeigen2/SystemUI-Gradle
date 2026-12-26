# 2026-12-26 默认编译工具链升级至 JDK 25

## 背景
将项目默认编译 JDK 从 JDK 21 升级到 JDK 25（OpenJDK 25），统一所有子模块的 `jvmToolchain(25)` 配置；同时保持 Android 字节码目标版本为 `JavaVersion.VERSION_21` / `JvmTarget.JVM_21`（对齐 AGP 9.3.1 内置 Kotlin 2.2.10 与 D8/ART 兼容性），并将 `:app` 的旧 `VERSION_17` 统一升级至 `VERSION_21`。

## 修改清单
- 所有含 `jvmToolchain(21)` 的 19 个子模块 `build.gradle.kts` 统一改为 `jvmToolchain(25)`。
- `app/build.gradle.kts`：`sourceCompatibility` / `targetCompatibility` 从 `JavaVersion.VERSION_17` 统一至 `JavaVersion.VERSION_21`。
- 根 `build.gradle.kts`：
  1. 统一所有 `JavaCompile` 的 `sourceCompatibility` / `targetCompatibility` 为 `21`，与 Kotlin 2.2.10 的 `JvmTarget.JVM_21` 保持一致，消除纯 JVM 模块下的 target 不一致报错。
  2. 解决 `javac 25` 在 AGP `--system core-for-system-modules.jar` 下编译 Java 21 `switch` 表达式（`TransPatterns.createEnumDesc`）报 `ClassDesc` / `Enum$EnumDesc` / `ConstantBootstraps not found` 的问题：从当前运行 JDK 25 的 `jmods/java.base.jmod` 提取上述编译期类到 `build/tmp/jdk-javac-bootstrap-ext-v4.jar`，并通过 `CommandLineArgumentProvider` 传入 `--patch-module java.base=...` 与 `--add-exports`（仅编译期有效，不打入 APK）；移除与 AGP `--system` 冲突的 `options.bootstrapClasspath` 覆写（保留 `framework.jar` 位于 `classpath` 最前）。
- 验证环境默认 JDK 切换为 OpenJDK 25（`25.0.5.1`）。

## 验证结果
- [x] `JAVA_HOME=/usr/lib/jvm/java-25-openjdk-amd64 ./gradlew :sysui_ext_product:test --no-daemon --console=plain --max-workers=4` → `BUILD SUCCESSFUL`
- [x] `JAVA_HOME=/usr/lib/jvm/java-25-openjdk-amd64 ./gradlew :SystemUI-core:compileDebugKotlin :app:assembleDebug --no-daemon --console=plain --max-workers=4` → `BUILD SUCCESSFUL`
- [x] `uv run python tools/check_aconfig_jarjar_references.py --apk app/build/outputs/apk/debug/app-debug.apk` → `RESULT=PASS`（`VIOLATIONS: 0`，`hidden-target definitions in APK: 0`）
