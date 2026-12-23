# AOSP 17 QPR2 SystemUI — 17-Module Gradle Project (Verified)

本项目基于 `convivae/SystemUI-Gradle` 架构完整适配升级至 **AOSP 17 QPR2 (`android17-qpr2-release`, `aosp_cf_x86_64_phone-cp4a-userdebug`)**，全量 17 个模块 `./gradlew :app:assembleDebug` 已实测 **BUILD SUCCESSFUL**（产出 195 MB `app-debug.apk`）。

## 关键特性
1. **严格 1:1 源码与资源对齐**：`python3 tools/check_source_alignment.py --strict` 零缺失/零错位/零多余（含全部 133 个 QPR2 生产 `pods` 源码目录）。
2. **`libs/compile/` 与 `libs/runtime/` 清晰分离**：
   - `libs/compile/jars/`：7 个 `compileOnly` 平台/隐藏 API/注解 JAR
   - `libs/runtime/jars/`：48 个运行期字节码 JAR + `systemui-aconfig-flags.txt`
   - `libs/runtime/aars/`（36 个运行期 AAR）+ `libs/runtime/maven/`（本地 Maven 仓）
3. **腾讯云镜像源优先**：Gradle Wrapper (`gradle-9.5.0-bin.zip`) 与 Maven 仓库均优先走 `mirrors.cloud.tencent.com`，保留官方源兜底。
4. **完整分步 Git 提交历史**：
   - Commit 1: 纯净 AOSP 17 QPR2 SystemUI 原始源码与资源
   - Commit 2: Gradle 9.5 + AGP 9.3.1 17 模块构建脚本与腾讯云镜像配置
   - Commit 3: `libs/compile/` 与 `libs/runtime/`（JAR / AAR / 本地 Maven 仓）
   - Commit 4: 极小化 QPR2 Gradle 适配修改（`res-product` `CONV_DEL`、manifest、反射与 Lottie `CONV_MOD`）
   - Commit 5: 一键 QPR 升级脚本（`tools/sync_aosp_qpr.py`）与 Agent Skill（`.agents/skills/aosp-systemui-gradle-upgrade/SKILL.md`）

## 快速开始
1. 将配套上传的 `android-SysUISdk-aosp17-qpr2_20261223.zip` 解压到本机 `$ANDROID_SDK_ROOT/platforms/`，确保存在 `$ANDROID_SDK_ROOT/platforms/android-SysUISdk/android.jar`。
2. 复制 `local.properties.template` 为 `local.properties`，填写本机 `sdk.dir`（JDK 21+）。
3. 执行构建：
   ```bash
   ./gradlew :app:assembleDebug
   ```
