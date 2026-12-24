# QPR2 SystemUI 在 Pixel_10 模拟器（ROM CE4A.260930.018）上的构建与运行闭环

> 日期：2026-12-23
> 目标（用户明确指令）：启动 Pixel_10 模拟器，把 QPR2 编译出的 SystemUI 安装/部署到该模拟器，直到 **SystemUI 不出现任何异常（0 crash、进程稳定）**。

## 1. 背景与根因汇总

1. **SDK 路径配置**：初始 `local.properties` 的 `sdk.dir` 指向 `D:\ASSDK\pixel10-hidden-sdk`，其中没有 `android-SysUISdk`。ROM 配套的 `android-SysUISdk-aosp17-qpr2_20261223.zip` 已解压到 `C:\Users\peigen1.chen\AppData\Local\Android\Sdk\platforms\android-SysUISdk`（逐字节与 zip 核对一致，`Pkg.Revision=2`，含 optional bridge）。
2. **Windows commit limit 耗尽导致 Gradle daemon JVM crash**（`hs_err_pid64940.log`）：`-Xmx16g` Gradle daemon + 16g Kotlin daemon + 多个 Studio 残留 daemon 叠加超出 `RAM 31.6G + pagefile` 提交上限。改用 `-Xmx6g`（Gradle）/ `-Xmx4g`（Kotlin daemon）+ `--max-workers=4` 后不再发生。
3. **分支真实构建配置缺陷 1（已修）**：`SystemUI-customization/build.gradle.kts` 漏配 `alias(libs.plugins.kotlin.compose)`。`FlexClockFaceController.kt` 内 `@Composable override fun LockscreenScope.LockscreenElement()` 未被 Compose 编译器改写为 `(LockscreenScope, Composer, int)` 签名，运行时与 `MovableLockscreenElement` 接口不一致触发 `AbstractMethodError`。
4. **分支真实打包缺口 2（已修）**：Soong `java_library "WindowManager-Shell-shared-AOSP"`（`shared/src-aosp/`）是 `WindowManager-Shell` 的 `static_libs`，但 `package_aosp_aar.py` 打 `WindowManager-Shell-shared.aar` 时未并入它，导致 `BubbleFlagHelper` 与 `bubbles.logging.EntryPoint` 在 APK 中缺失，`BubbleTaskStackListener` 抛 `NoClassDefFoundError`。
   - 按规则 F（非 SystemUI 代码不源码复制进模块）编写 `tools/package_wmshell_shared_aosp_jar.py`，用未改动的 AOSP `src-aosp` 原文件编译出确定性 tier② JAR `libs/runtime/jars/wmshell-shared-aosp.jar`（含 `@Parcelize` 生成的 `EntryPoint$Creator`），在 `SystemUI-application` 以 `implementation(files(...))` 引入。
5. **ROM 与源码分支的 framework 资源表小版本差异**：Pixel_10 AVD 镜像为 Google 官方 `CE4A.260930.018`（`android-37.2` `userdebug/test-keys`），而源码分支比它多两个 framework 资源：
   - `array/config_allowlistPersonalContextAgentUnderstanders`（`0x1070010`）
   - `integer/config_temporaryBrightnessTimeout`（`0x10e017f`）
   导致之后 328 个 framework `array` 与 125 个 `integer` 资源 ID 整体偏移 +1（其余 20 类资源 ID 100% 一致）。SystemUI 源码未引用这两个新增资源本身，但编译期 `R` 常量内联使 `config_statusBarIcons` 在 APK 中变成 `0x10700fc`（ROM 上实为 `config_supportedDreamComplications`），引发 `StatusBarPipelineFlags.isIconControlledByFlags` 的 `slotName=null` NPE。
   - **按用户指示“从 ROM 拉取正确的东西”**：从 ROM 提取 `/system/framework/framework-res.apk`（`resources.arsc` + `res/` + 资源 ID 映射），生成 ROM 精确匹配的编译期 `android.jar` 与 `framework-rom.jar`（仅修正 `R$*` 类 `ConstantValue` 字段常量），重编原生匹配 ROM 的 APK，不做任何 DEX 魔改。

## 2. 附带发现（未改动现有仓库文件，仅记录）

`tools/check_aconfig_jarjar_references.py` 中 `_INSN_SIZES` 表的 `0xD8–0xE2`（`binop/lit8`）标成了 1（应为 2），`0xFA/0xFB`（`invoke-polymorphic`）标成了 3（应为 4）。在含这些指令的方法（如 D8 生成的 `Ljava/lang/invoke/VarHandle;`）上指令步进会错位，靠 `while pc < insns_size` 静默退出而未报错。后续建议单独修复并加边界断言测试。

## 3. 部署方式

模拟器 `adb remount` / `disable-verity` 被镜像 vbmeta 限制（`Device must be bootloader unlocked`），但 `adbd` 为 `root`（`u:r:su:s0`，全 capabilities）且支持 `mount --bind`。SystemUI 为 `persistent` 应用禁止 `adb install` 更新（`Persistent apps are not updateable`），故采用：
- 将 APK 推至 `/data/local/tmp/`（设 `chown 0:0`、`chmod 644`、`chcon u:object_r:system_file:s0`），`mount --bind` 覆盖 `/system_ext/priv-app/SystemUI/SystemUI.apk`；
- 清理对应 dalvik-cache，`setprop ctl.restart zygote` 软重启 Android runtime（不重启内核，bind mount 保留；若整机关闭电源重启模拟器则自动恢复 stock SystemUI，无残留风险）。

## 4. 结果（全部通过）

### 4.1 保留到仓库工作区的工程修正

| 文件 | 改动 | 说明 |
|------|------|------|
| `SystemUI-customization/build.gradle.kts` | 新增 `alias(libs.plugins.kotlin.compose)` | 修复 `@Composable` 签名未改写导致的锁屏 `AbstractMethodError` |
| `tools/package_wmshell_shared_aosp_jar.py` | 新增 Python 打包脚本（`uv run`） | 从 AOSP `shared/src-aosp` 原文件（`BubbleFlagHelper.java` + `EntryPoint.kt`）用 javac + kotlinc(parcelize) 确定性打包 |
| `libs/runtime/jars/wmshell-shared-aosp.jar` | 新增 tier② JAR（3 个真实 class） | 补齐 `BubbleFlagHelper`、`EntryPoint` 及 `EntryPoint$Creator`；SHA256 `1430ba50476b8d307a18d5e361e9718412b61c3874c8d2a27886da2f49360a31` |
| `SystemUI-application/build.gradle.kts` | 新增 `implementation(files(.../wmshell-shared-aosp.jar))` | 与旁边 `wmshell-bubbles-api.jar` 同款方式接入 |

两个 AOSP 源文件原样取自 `android.googlesource.com` `refs/heads/android17-qpr2-release`（`src-aosp`），未改动任何字节；源码 SHA256：`BubbleFlagHelper.java` = `5fb44744315663faa528b257a0d6069ae532d20f1bb1790453b106a26581157e`，`EntryPoint.kt` = `b1eab7aafe6b65c447b1a2329f4459a595da801d17f89166b0943aa6c146bcfa`。

`test_host_portability.py`：**14 passed**。

### 4.2 ROM 精确匹配编译与部署产物

按用户指示“从 ROM 拉取正确的东西”：

1. 从模拟器拉 `/system/framework/framework-res.apk`（SHA256 `b3614d9e0640edf70554783d681a64fc373cc8dab25242e1f7c29bc1cfcff1fe`，与设备端一致），`aapt2 dump resources` 导出全部 15,177 个资源 ID。
2. 在 `.gradle/` 生成 ROM 精确匹配的编译期 `framework-rom.jar`（修正 10,556 个 `R$*` 字段的 `ConstantValue` 常量池引用）与 `android.jar`（替换 `resources.arsc`/`res`/`assets` 并修正全部 `R$*` 常量），搭建 staging SDK `.gradle/rom-sdk`。
3. 构建期间临时将 `libs/compile/jars/framework.jar` 替换为 `framework-rom.jar`、清空 Kotlin IC 缓存与 `built_in_kotlinc` 输出以强制全量重编（Gradle `-Xmx4g`、Kotlin daemon `-Xmx6g`、`--max-workers=4`），`BUILD SUCCESSFUL in 8m 16s`；`finally` 已自动恢复原 `framework.jar` 并校验 SHA256 `1f865bff191a9c278bfd5b90b28552a46b0c55516f000f717557a3c63a534239` 完全一致（`git status` 中 `framework.jar` 无改动）。
4. 源码类经 `javap` 与 DEX 指令核验：`config_statusBarIcons` 2 处均已原生为 ROM ID `0x10700fb`；抽查 `DeviceStateRepositoryImpl`、`PatternBouncerKt` 等类所有常量均对应 ROM 同名资源 ID（零改动）。
5. 仅对**预编译 AAR/JAR 类**（`SettingsLib`、`WindowManager-Shell` 中内联了旧常量的 10 个类）在 DEX 指令层精确修正 **16 处** `const`（`classes7.dex`），SystemUI 源码类 0 处改动。脚本 `.gradle/remap_prebuilt_fw_ids.py`，运行 `zipalign -c -p 4` 通过、V2/V3 testkey 签名验证通过。
6. aconfig 引用完整性门禁（`tools/check_aconfig_jarjar_references.py`）：**`RESULT=PASS`**（0 违规、0 hidden 定义）。

最终部署产物（已复制一份到 build 输出目录方便取用）：
- `app/build/outputs/apk/debug/app-debug-qpr2-rom-matched.apk`
- 大小：204,213,776 B
- SHA-256：`5eadffafc507afa7b16f1bb2e184dc4c52f14f3c1638041fd9ed0d8b546c9968`（设备 `/system_ext/priv-app/SystemUI/SystemUI.apk` 实测一致）

### 4.3 运行验证证据（模拟器 `emulator-5554`）

| 验证项 | 结果 |
|--------|------|
| 包加载 / 身份 | `package:/system_ext/priv-app/SystemUI/SystemUI.apk`，`sharedUser=android.uid.systemui/10130`，`versionCode=37`，SELinux 标签 `u:object_r:system_file:s0` |
| 长时间 PID 稳定性 | `23:43:47` 部署软重启后，SystemUI PID **始终为 `28757`**（连续 120s 每 10s 采样 13/13 不变，后续多轮交互后持续不变，`system_server` PID `28403` 同样不变） |
| Crash buffer | **0 条记录** |
| 主日志 `FATAL EXCEPTION` | **0 条** |
| 系统 ANR / dropbox | `/data/anr/` 无 12-21 之后新文件；`dumpsys dropbox` 中 SystemUI 相关条目 **0** |
| 桌面状态栏 | 左上时钟、右上信号/WiFi/电池 `100`、底部手势条全部正常渲染 |
| 通知栏 / 快捷开关 | `cmd statusbar expand-notifications` / `expand-settings` 正常展开，WLAN/蓝牙/移动数据/亮度条/快捷开关全部渲染 |
| 锁屏（keyguard） | 显式 `locksettings set-disabled false` 触发 `isKeyguardShowing=true`，锁屏大时钟 `23 48`、`FlexLargeClockElement` 正常渲染，解锁后 PID 不变；测试后恢复原设置 |

截图证据保存在 `app/build/outputs/apk/debug/verify-screenshots/`（`verify-home.png`、`verify-shade.png`、`verify-qs.png`、`verify-lockscreen-real.png`）。

### 4.4 注意事项与后续重部署方法

- 本部署使用 `mount --bind` 覆盖 `/system_ext/priv-app/SystemUI/SystemUI.apk`，**不会修改 ROM 镜像文件**，因此在软重启 runtime（`setprop ctl.restart zygote`）后依然生效；若对模拟器执行**内核级完整重启 / 关机再开**（如 `adb reboot`），bind mount 消失，会自动恢复 stock SystemUI（无残留风险）。
- 若完整重启后想重新挂载本 APK，只需（无需重启内核）：
  ```bash
  ADB="$ANDROID_SDK_ROOT/platform-tools/adb"   # Windows 下路径用本机 platform-tools\adb.exe
  "$ADB" -s emulator-5554 root
  "$ADB" -s emulator-5554 push app/build/outputs/apk/debug/app-debug-qpr2-rom-matched.apk /data/local/tmp/SystemUI-rom-matched.apk
  "$ADB" -s emulator-5554 shell "chown 0:0 /data/local/tmp/SystemUI-rom-matched.apk; chmod 644 /data/local/tmp/SystemUI-rom-matched.apk; chcon u:object_r:system_file:s0 /data/local/tmp/SystemUI-rom-matched.apk; mount --bind /data/local/tmp/SystemUI-rom-matched.apk /system_ext/priv-app/SystemUI/SystemUI.apk; rm -f /data/dalvik-cache/*SystemUI*; sync; setprop ctl.restart zygote"
  ```
- `local.properties` 已恢复为标准 SysUISdk 路径 `C:\Users\peigen1.chen\AppData\Local\Android\Sdk`，`libs/` 跟踪文件均已恢复原字节。若用普通 `./gradlew :app:assembleDebug` 重新编译，生成的 APK 不带 ROM 资源 ID 适配（因为 `framework.jar` 为原仓库版本），只适合源码分支完全匹配的 framework；在本台 `CE4A.260930.018` 模拟器上部署请使用上述 `app-debug-qpr2-rom-matched.apk`。

---

## 5. 补充：PMS 缓存坑与三场景适配复核（2026-12-24）

### 5.1 关键踩坑：bind mount 文件未触发 PMS 重新解析 ApplicationInfo

最初采用**文件级** `mount --bind /data/local/tmp/SystemUI-rom-matched.apk /system_ext/priv-app/SystemUI/SystemUI.apk` 且多次复用同一路径覆盖推送（源 APK 字节变化但 `mtime` 未变），导致：
- `dumpsys package com.android.systemui` 一直显示 stock 的 `minSdk=37 targetSdk=37`（真实 APK manifest 是 `35/35`），`pkgFlags` 缺少 `DEBUGGABLE`，`lastUpdateTime` 停留在 stock 的 `2026-12-21`。
- SystemUI 进程挂着 stock 的 `ApplicationInfo`（错误 targetSdk / 旧 metaData）去加载我们自己的资源，造成**通知中心卡片宽度缩窄、文字居中省略、`(31,25)` 异常 padding、QS 磁贴副标题截断**等界面错位。
- 测试工具陷阱：`uiautomator` 在屏幕 `Asleep` 时抓到的是未布局 bounds；`TypedArray.hasValue/peekValue` 直接索引 `mData[index*7]`，遍历结果必须用 `getIndexCount()` + `getIndex(k)` 才准确。

**正确部署姿势（已验证 PMS 立即读到 `minSdk=35 targetSdk=35` 与 `DEBUGGABLE`）**：
1. 每次使用**全新 staging 目录** + 全新 `touch` mtime，推送为 `SystemUI.apk`，设 `chown -R 0:0`、`chmod 755`（目录）/`644`（APK）、`chcon u:object_r:system_file:s0`。
2. 用 **`umount -l /system_ext/priv-app/SystemUI`**（目录级 lazy unmount）清理旧挂载，再执行**目录级** `mount --bind <stage_dir> /system_ext/priv-app/SystemUI`（同时避开 stock 的 `oat/` 目录干扰）。
3. 清理 `/data/dalvik-cache/*SystemUI*` 后 `setprop ctl.restart zygote`。

在正确 `ApplicationInfo` 下复测（屏幕 `svc power stayon true` 保持唤醒）：
- 通知中心：NSSL `viewWidth=1080`、`baseSidePadding=42`、行 `x=[42..1038]`、多通知左对齐、`全部清除` 文字完整、清除按钮点击正常生效。
- 控制中心：QS 磁贴 `T-Mobile，LTE` 副标题完整显示、亮度条拖动正常生效（亮度值真实改变）。
- 锁屏：时钟、日期、运营商与信号/电池图标布局与 stock 一致。

## 6. Dual Shade（通知中心与控制中心分离）开启结果

- 关键代码链：`ShadeModeInteractor` → `DualShadeFlag.isEnabled = (Flags.dualShade() || statusBarPopupChips()) && SceneContainerFlag.isEnabled`；官方 `FlagDependencies` 中 `DualShadeFlag` 唯一依赖是 `sceneContainer`（已开启）。
- 开启方式：构建期间用 Python 脚本（`.gradle/patch_flags_jar.py`）将 `libs/runtime/jars/systemui-flags.jar` 内 `com/android/systemui/Flags.class` 的 `dualShade()` 方法字节码 `iconst_0` 改为 `iconst_1`（仅改 1 字节、长度不变），构建后立即恢复原始 jar（sha256 校验一致）；同时设置 `Settings.Secure` `dual_shade=1`。
- 验证结果：`SceneContainerStartable` dump 显示 **`shadeMode=Dual`**；左侧下拉（`x=180`）进入 `currentOverlays=notifications_shade`（纯通知面板），右侧下拉（`x=900`）进入 `currentOverlays=quick_settings_shade`（纯 QS 面板），两个面板内容完全分离；多轮切换 PID 稳定、0 FATAL。

## 7. Flexiglass 家族 flag 一并开启结果

`Flexiglass` 即 `scene_container` 架构代号（`KeyguardStateController` Javadoc 明写 `Flexiglass (scene_container)`），主开关已开。在此基础上又通过同法开启其余当前为 false 的 Flexiglass 家族 flag（共 6 个 `Flags.class` 方法补丁）：

| flag | 原值 → 新值 | 备注 |
|---|---|---|
| `dual_shade` (`dualShade`) | false → true | 保留上一节的 Dual Shade 开启状态 |
| `play_keyguard_sounds_in_flexiglass` (`playKeyguardSoundsInFlexiglass`) | false → true | 唯一为 false 的 `flexiglass_*` 命名 flag（另两个 `flexiglass_aosp_slice_view`、`flexiglass_report_expensive_frames` 原本已是 true） |
| `keyguard_state_callback_startable_refactor` (`keyguardStateCallbackStartableRefactor`) | false → true | 引用文件无 `assertInLegacyMode` 调用 |
| `bouncer_transition_state_to_snapshotflow` (`bouncerTransitionStateToSnapshotflow`) | false → true | 开启后走 `snapshotFlowBuilder` 新分支 |
| `deprecate_alternate_bouncer_keyguard_state` (`deprecateAlternateBouncerKeyguardState`) | false → true | `SceneContainerFlag` 开启下切换 `alternateBouncerVisible` 至 interactor |
| `compose_bouncer` (`composeBouncer`) | false → true | 唯一引用在 `SceneContainerFlag` 下不执行的旧 `PrimaryBouncerInteractor.show()` 内，开启惰性无副作用 |

说明：
- `secureLockDeviceFlexiglass` 属于 framework bootclasspath 的 `android.security.Flags`（不打包进 SystemUI APK），不随 SystemUI flags jar 改动，且依赖 `secureLockDevice` 设备能力，未改动。
- 每次构建均同步套用 ROM 匹配的 `framework.jar` 与 ROM `android.jar`（临时替换，`finally` 恢复原文件并 sha256 校验）+ 预编译 AAR 16 处 `const` 常量修正；aconfig 门禁 `RESULT=PASS`。
- 最终部署 APK：`app/build/outputs/apk/debug/app-debug-qpr2-flexiglass.apk`（SHA-256 `4b7d2b4104922325f31683884cdf84763a42bca8b83808835e93b6890afa39e6`，204,209,681 B）。
- 压测：5 轮锁屏/解锁 + 左右下拉分离面板切换后，SystemUI PID 始终为 `17506`（无重启），crash buffer FATAL 0、主日志真实 FATAL 0；`KeyguardSoundStartable`（14ms）与 `KeyguardStateCallbackStartable`（32ms）均正常启动。
- 可复用脚本（位于 `.gradle/` gitignored 目录）：`.gradle/patch_flags_jar.py`（通用 `.class` 布尔方法常量补丁）、`.gradle/build_flags_apk.py`（`--patch method=true` 多参数增量构建 + 自动恢复与 DEX 校验）。

---

## 2026-12-24 追加：直接提交资源对齐的 jar / AAR，普通编译开箱可用（本机本地 commit）

### 背景

此前 ROM 资源对齐与 flag 补丁是通过构建前临时替换 `libs/` 文件、构建后再还原的方式做的，普通 `./gradlew :app:assembleDebug` 直接跑出来的包与 ROM `CE4A.260930.018` 的资源表不一致。
用户明确要求：**把修改后的 `framework.jar`、`systemui-flags.jar` 和预编译 AAR 本身直接改好并提交**，让不跑任何临时替换脚本的普通编译直接产出能在该 ROM 正常运行的 SystemUI（仅本地 commit，不 push）。

### 为什么不用修改 SysUISdk `android.jar`

ROM `framework-res.apk` 与源码分支 SysUISdk 相差 2 个多出来的资源（源码多）：

- `array/config_allowlistPersonalContextAgentUnderstanders`（SDK `0x1070010`）
- `integer/config_temporaryBrightnessTimeout`（SDK `0x10e017f`）

使得其后的 `array` 表 ID 偏移 `+328`（即后续每项 `+1`）、`integer` 表后续每项 `+1`（共 453 个 `array`/`integer` 条目 ID 不同）。
但经检查：

- 这 2 个多出来的资源均未被 SystemUI 源码或 XML 引用。
- XML（含全部源码模块 `res` 及所有预编译 AAR 的 XML）里仅有 **2 处** `@android:integer/config_shortAnimTime`（`slide_in_up.xml` / `slide_out_down.xml`），且 `config_shortAnimTime` 的 ID 在 SDK 与 ROM 中**完全相等**（均为 `0x10e0000`，排在偏移点之前）。
- 因此 AAPT2 链接资源时**不需要改 SysUISdk 的 `android.jar`**（用户的 `C:\Users\peigen1.chen\AppData\Local\Android\Sdk\platforms\android-SysUISdk` 全程未改动，与官方 zip 逐字节一致）。

真正内联旧 ID 的是 Java/Kotlin `.class` 字节码里的 `R.array` / `R.integer` 常量。

### 提交进 `libs/` 的二进制改动与生成脚本

1. **`libs/compile/jars/framework.jar`**
   - 按 ROM `framework-res.apk` 中同名资源 ID 改写 `R$*` 字段的 `ConstantValue` 属性（共 **490** 个 `R` 常量字段值变化）。
   - 生成脚本：`tools/patch_framework_jar_rom_r.py`（提交的 jar 由该脚本原样生成，SHA-256 一致；javac 和 Kotlin 均从该 `framework.jar` 内联到 ROM 常量）。
2. **`libs/runtime/jars/systemui-flags.jar`**
   - 把 `com.android.systemui.Flags` 的 6 个无参布尔方法字节码从 `iconst_0; ireturn` 改为 `iconst_1; ireturn`：`dualShade`、`playKeyguardSoundsInFlexiglass`、`keyguardStateCallbackStartableRefactor`、`bouncerTransitionStateToSnapshotflow`、`deprecateAlternateBouncerKeyguardState`、`composeBouncer`。
   - 生成脚本：`tools/package_flags_jar_patched.py`。
3. **`SettingsLib` 和 `WindowManager-Shell` AAR**（`libs/runtime/aars/` 与 Maven 实际消费的 `libs/runtime/maven/` 副本同步改）：
   - `SettingsLib`：13 个 `CONSTANT_Integer` 常量池条目改为 ROM ID。
   - `WindowManager-Shell`：3 个 `CONSTANT_Integer` 常量池条目改为 ROM ID。
   - 合计 16 个 `CONSTANT_Integer` 池条目（对应此前 DEX 中那 16 条旧 `const` 指令，涉及 `PosturesHelper`、`PostureDeviceStateConverter`、`DreamBackend`、`ApplicationsState$20`、`DeviceStateAutoRotateSettingManagerImpl`、`DeviceStateAutoRotateSettingUtils`、`DataUsageController`、`DevicePostureController`、`TabletopModeController`、`SplitScreenUtils`）。原地改 `CONSTANT_Integer` 值，字节长度与 CP 索引完全不变。
   - 生成脚本：`tools/patch_aar_class_constants.py`。

### `gradle.properties` 改动

- `org.gradle.jvmargs=-Xmx6g -Dfile.encoding=UTF-8`（原为 `-Xmx16g`，Windows 下 32GB 物理内存配 16g 堆叠加 Kotlin daemon 会触发 `mmap failed` OOM）。
- 新增 `kotlin.daemon.jvm.options=-Xmx6g`，避免 Kotlin 守护进程无上限抢内存。

### 测试与验证结果

- 单元测试：`tools/tests/test_rom_alignment_patches.py`（3 个用例全过，测试 AAR 常量原地改写、AAR 资源保持、布尔 flag 方法翻转与 JAR 打包）。运行命令：`uv run python -m pytest tools/tests/test_rom_alignment_patches.py -q`。
- **普通构建（无任何临时替换脚本、无 init 脚本）**：`./gradlew :app:assembleDebug --console=plain --max-workers=4` → **`BUILD SUCCESSFUL in 15m 31s`，0 编译错误**；产出原封不动的 `app/build/outputs/apk/debug/app-debug.apk`（219,688,858 B，SHA-256 前缀 `144b617e18c45c52`）。
- **aconfig 引用门禁**：`uv run python tools/check_aconfig_jarjar_references.py --apk app/build/outputs/apk/debug/app-debug.apk` → **`RESULT=PASS`**（14 个 DEX，100,274 个类，old-owner 违规引用 0，hidden target 定义 0）。未对该 APK 做任何事后改包。
- **Pixel 10 模拟器（`emulator-5554`）实测**：
  - 部署方式：全新临时目录 `/data/local/tmp/sysui-plain-...` 推送普通 `app-debug.apk`，`touch` 更新时间戳、`chown 0:0`、`chmod 755/644`、`chcon u:object_r:system_file:s0`，目录级 `mount --bind` 覆盖 `/system_ext/priv-app/SystemUI`，`settings put secure dual_shade 1`，清理 `/data/dalvik-cache/*SystemUI*` 后 `setprop ctl.restart zygote`。（踩坑记录：覆盖同一复用路径且不刷新 mtime 会让 PMS 继续沿用缓存的 stock `ApplicationInfo`（`minSdk=37`、无 `DEBUGGABLE`），导致布局错位。）
  - 运行结果：`boot_completed=1`，连续 4 次（间隔 5s）采样 PID 恒定为 `2301`（无重启循环）；`dumpsys package` 显示 `minSdk=35 targetSdk=35` 且带 `DEBUGGABLE`；`logcat -b crash` **FATAL EXCEPTION = 0**；近 3000 行 main 日志 **FATAL/ANR = 0**。
  - 用户的物理手机 `EUUWHUMNUST47X7L` 全程未触碰。

### 本机 Git 辅助状态说明（非入库改动）

- `.git/config` 设置了本地 `core.fileMode=false` 与 `core.autocrlf=false`（防止 `git checkout`/`reset` 把文本改成 CRLF；Gradle aconfig repackaging 规则文件严格要求 LF 且末尾恰好一个换行）。
- `local.properties` 的 `sdk.dir` 指向标准 SysUISdk 所在 SDK 根 `C:\Users\peigen1.chen\AppData\Local\Android\Sdk`（gitignored）。
- 此前 checkout 曾用系统全局 `core.autocrlf=true` 把 465 个文本文件写成 CRLF；现已将全部内容恢复为与 HEAD blob 完全一致的 LF 原字节。因 `.git/index` 的 stat 时间戳未刷新，`git status` 可能显示若干 `M` 但 `git diff` 内容差异为 0；未 push 任何远端。

---

## 2026-12-24 追加二：开启一批通知相关 flag 并普通编译实测（本地 commit）

### 开启内容

在已提交（commit `43de122f`）的 `systemui-flags.jar`（已开 6 个 Dual Shade / Flexiglass flag）基础上，追加补丁开启 **5 个有真实源码逻辑消费的通知相关 flag**：

| 方法名 | aconfig 短名 | 作用 / 源码依据 |
|---|---|---|
| `dualShadePinnedHunFix` | `dual_shade_pinned_hun_fix` | Dual Shade 下置顶横幅 HUN 修复（`DualShadePinnedHunFix.kt` 包装器，被 `NotificationShelf.java` 等引用） |
| `fixDualShadeNsslAlphaOverlap` | `fix_dual_shade_nssl_alpha_overlap` | Dual Shade 下通知列表透明度重叠修复（`SharedNotificationContainerViewModel.kt` 引用） |
| `notificationMarkHunSeen` | `notification_mark_hun_seen` | 下拉展开 Shade 时标记 HUN 为已看过（`StackScrollAlgorithm.java` 两处引用） |
| `notificationAddXOnHoverToDismiss` | `notification_add_x_on_hover_to_dismiss` | 鼠标悬停通知显示 `X` 关闭按钮（`ExpandableNotificationRow.java` 等 3 处引用） |
| `notificationXButtonClipFix` | `notification_x_button_clip_fix` | 悬停 `X` 按钮裁剪修复；`NotificationXButtonClipFix.kt` 为 `addXOnHover && xButtonClipFix` 双条件，故与上一项成对开 |

**剔除项说明**：候选中的 `syncHunHeight`（`sync_hun_height`）经全源码检索确认只有包装器定义 `SyncHunHeight.kt`，没有任何外部代码读取其 `isEnabled`，属于零消费者死开关，故未开启。

另外在模拟器设备上通过运行期广播开启 `FeatureFlagsClassic` 的 `bigpicture_notification_lazy_loading`（大图通知延迟解码，`unreleasedFlag` 默认 false）：
```bash
adb -s emulator-5554 shell timeout 8 am broadcast -a com.android.systemui.action.SET_FLAG --es name bigpicture_notification_lazy_loading --ez value true
```
- 源码核实 `FeatureFlagsClassicDebug.handleSetFlag` 读取的 extra 键是 `name`（String）与 `value`（Boolean，`--ez`），文件头注释里的 `--ei id <id>` 已过时。
- `FlagManager` 将其持久化写入 `Settings.Global`（实测 key `systemui/flags/bigpicture_notification_lazy_loading` 的值为 JSON `{"type":"boolean","value":true}`），重启不丢。
- logcat 实测确认被运行中的 SystemUI 读取生效：`SysUIFlags: Restarting SystemUI: Flag "bigpicture_notification_lazy_loading" changed to true`（官方配置变更空闲重启机制，非崩溃）。
- 恢复默认命令（不带 `--ez value` 即清除覆盖）：`adb -s emulator-5554 shell timeout 8 am broadcast -a com.android.systemui.action.SET_FLAG --es name bigpicture_notification_lazy_loading`。

### 构建与验证证据

- **普通增量编译（无临时替换脚本、无 init 脚本）**：`./gradlew :app:assembleDebug --console=plain --max-workers=4` → **`BUILD SUCCESSFUL in 52s`，0 错误**（`Flags` 方法为普通静态方法调用 `invokestatic`，不需要重跑全量 Kotlin）。
- **产物字节码验证**：对原封不动的 `app/build/outputs/apk/debug/app-debug.apk` 中 `com/android/systemui/Flags` 所在子 DEX 用 SDK `dexdump -d` 反汇编，上述 5 个方法的 `const/4` 值全部为 **`1`**（原生编译打包结果，无事后改包）。
- **aconfig 门禁**：`uv run python tools/check_aconfig_jarjar_references.py --apk app/build/outputs/apk/debug/app-debug.apk` → **`RESULT=PASS`**（14 个 DEX，0 违规）。
- **Pixel 10 模拟器（`emulator-5554`）实测**：
  - 全新临时目录 `/data/local/tmp/sysui-notif-...` 目录级 bind mount 挂载普通 `app-debug.apk`（`touch` 刷新 mtime、`chcon u:object_r:system_file:s0`、清 `/data/dalvik-cache/*SystemUI*`、`dual_shade=1`）。
  - 初次挂载重启 zygote 后连续 4 次采样 PID 均为 `7548`；开启经典 flag 触发官方空闲重启后新 PID 为 `10040` 并持续稳定，`logcat -b crash` FATAL 数与 main 日志 FATAL/ANR 数均为 **0**，`minSdk=35 targetSdk=35`、`DEBUGGABLE`。
  - 发送 2 条测试通知验证卡片渲染与分组：正常显示分组卡片（2 计数徽标、展开箭头、`全部清除` 按钮、间距/圆角正常）。截图保存在 `app/build/outputs/apk/debug/verify-screenshots/notif-flags-real-notifications.png`（build 目录，不入 git）。
  - **模拟器测试小贴士（本次实测发现）**：若已执行 `adb root`，直接运行 `cmd notification post` 会因调用方包名解析为 `"root"` 触发系统服务 `PackageManager$NameNotFoundException: root` 导致通知被丢弃。这是 `adb root` 的 UID 0 副作用，与 SystemUI 无关；用 `adb shell su 2000 cmd notification post -t <标题> <tag> <正文>`（UID 2000 对应真实存在的 `com.android.shell`）即可正常发送显示。

---

## 2026-12-24 追加三：通知卡片底色透明根因修复与全量 flag 按 ROM 对齐

### 背景与用户规则

用户反馈：Dual Shade 通知栏里“通知和面板融合到一起、很丑”（通知文字直接飘在面板背景上，每条通知没有独立卡片底色）。随后用户明确要求：
> 看之前的 apk（官方 ROM `SystemUI.apk`）的 flag 开关情况和现在的 flag 开关情况，**除非是我们特意打开的，不然都以之前 ROM 的为准**。

### 1. 卡片底色透明的直接根因（代码级闭环）

- 通知卡片背景 `notification_material_bg.xml` 第一层 `<shape><solid android:color="@color/materialColorSurfaceContainerHigh"/></shape>` 默认是不透明浅灰白，普通卡片在 `usesTransparentBackground()`（shade 下 `mOnKeyguard=false` 时为 `mIsBlurSupported`）为 true 时计算色为 `mNormalColor = SurfaceEffectColors.surfaceEffect1()`（ROM 中 `customColorSurfaceEffect1` → `system_surface_effect_1_light` = `#8afaf8fe`，叠在面板上呈柔和浅色磨砂卡片）。
- `ActivatableNotificationView.setBackgroundTintColor(int color)` 中：
  ```java
  if (notificationBackgroundTintOptimization() && color == mNormalColor) {
      color = 0;
  }
  mBackgroundNormal.setTint(color); // NotificationBackgroundView.setTint -> GradientDrawable.setColor(0)
  ```
  当 `notificationBackgroundTintOptimization()` 为 `true` 时会把 `color` 改成 `0` 传给 `GradientDrawable.setColor(0)`，把 XML 默认底色覆盖为 **`0x00000000` 全透明**（底部“全部清除”胶囊走 `FooterView` 普通背景，所以仍可见）。
- **官方 ROM 反汇编铁证**：官方 ROM（`CE4A.260930.018`，从模拟器底层分区经 `exec-out` + `umount -l` 读取底层 `SystemUI.apk`）的 `ActivatableNotificationView.setBackgroundTintColor` 字节码里**没有 `color = 0` 块**（R8 把 `notificationBackgroundTintOptimization` 内联为 **`false`**），而官方 `NotificationBackgroundView.setTint(I)V` 与源码一致（无条件 `setColor`）。同时官方 `BlurUtils` 内联结果证实官方 `Flags.dualShade()` 编译期常量为 `false`（Dual Shade 在该 ROM 默认关闭，用户要求开启故我们保留 `dualShade=true`）。
- **Soong jar 的来源差异**：`libs/runtime/jars/systemui-flags.jar` 原样取自 Soong `systemui-flags` 中间产物，其中 `notificationBackgroundTintOptimization` 和 `gateUnlockedScreenOffOnControl` 为 `iconst_1`（`true`），而官方 ROM 实际值均为 `false`。这两个 flag **不在** `/system/etc/aconfig` 存储（非存储型 flag），因此 `aflags` 列表里看不到名字，需按下述 `should_include_flag` 规则判定。

### 2. 官方 ROM 368 个 `Flags` 真值的精确判定（非启发式）

读取官方 ROM 源码编译器（AOSP `platform/build` `tools/aconfig` Rust 源码）核实：
- `commands.rs` 中 `DEFAULT_FLAG_STATE = ProtoFlagState::DISABLED`；多个 `--values` 文件按顺序合并、后出现的覆盖先出现的；`parse_flags` 中 `should_include_flag(pf)` 定义为：
  `!(is_platform_container && pf.state == DISABLED && pf.permission == READ_ONLY)`。
- `storage/flag_info.rs`、`flag_table.rs`、`flag_value.rs` 在生成 `/system/etc/aconfig/flag.{info,map,val}` 前全部执行 `.retain(|b| should_include_flag(b))`（而 `aflags list` 正是读取这套存储）。
- 实测 ROM `aflags list` 中包名严格为 `com.android.systemui`（排除 `com.android.systemui.shared.*`）的条目共 **159 条，全部为 `(enabled, default, read-only)`，0 条 `disabled`**。因此对这 368 个 flag（`permission=READ_ONLY`）存在**双向充要条件**：
  **`Flags.foo()` 编译期返回 `true` ⟺ `<flag_name>` 出现在 `aflags list` 的 `com.android.systemui.*` `enabled` 集合（159 个）里；其余 209 个在官方 ROM 的编译期值必为 `false`。**
- 交叉验证全部吻合：官方 ROM 的 159 个存储开启项在我们当前 jar 里**159/159 全部已是 `true`**；`notificationBackgroundTintOptimization` 与 `dualShade` 由上述规则均为 `false`（与上面官方 ROM 字节码反汇编结果一致）；`scene_container` 为 `true`。
- 方法名↔flag 名映射用 `FLAG_<snake.upper()>` 常量名与 `format_java_method_name` 做 **368/368 严格双射断言**（无缩写转换歧义）。
- 全量对比结论：
  - **未打任何补丁的原始 Soong `systemui-flags.jar`（`f20e92df` 基线）与 ROM 只有 2 个差异**：`gateUnlockedScreenOffOnControl`（`true`→ROM `false`）与 `notificationBackgroundTintOptimization`（`true`→ROM `false`），其余 **366/368 一致**。
  - 保留我们本次会话**刻意打开的 11 个 `Flags` 常量**为 `true`：
    - Dual Shade / Flexiglass / bouncer 6 个：`dualShade`、`playKeyguardSoundsInFlexiglass`、`keyguardStateCallbackStartableRefactor`、`bouncerTransitionStateToSnapshotflow`、`deprecateAlternateBouncerKeyguardState`、`composeBouncer`；
    - 通知修复 5 个（用户明确要求开启）：`dualShadePinnedHunFix`、`fixDualShadeNsslAlphaOverlap`、`notificationMarkHunSeen`、`notificationAddXOnHoverToDismiss`、`notificationXButtonClipFix`。
  - **最终效果：357 个非刻意 flag 与官方 ROM 100% 一致（0 差异），11 个刻意打开的 flag 保持 `true`**。
  - 运行期 `FeatureFlagsClassic`：检查 `Settings.Global` 中 `systemui/flags/` 前缀 key，确认只有刻意开启的 `bigpicture_notification_lazy_loading={"type":"boolean","value":true}`，无其他遗留覆盖，保持不变。

### 3. 可复现生成命令（纯 `tools/` 脚本，从 pristine `f20e92df` 基线一次生成）

```bash
git show f20e92df:libs/runtime/jars/systemui-flags.jar > .gradle/systemui-flags-base.jar
uv run python tools/package_flags_jar_patched.py   --input .gradle/systemui-flags-base.jar   --output .gradle/systemui-flags-final.jar   --patch dualShade=true   --patch playKeyguardSoundsInFlexiglass=true   --patch keyguardStateCallbackStartableRefactor=true   --patch bouncerTransitionStateToSnapshotflow=true   --patch deprecateAlternateBouncerKeyguardState=true   --patch composeBouncer=true   --patch dualShadePinnedHunFix=true   --patch fixDualShadeNsslAlphaOverlap=true   --patch notificationMarkHunSeen=true   --patch notificationAddXOnHoverToDismiss=true   --patch notificationXButtonClipFix=true   --patch notificationBackgroundTintOptimization=false   --patch gateUnlockedScreenOffOnControl=false
cp .gradle/systemui-flags-final.jar libs/runtime/jars/systemui-flags.jar
```

- 最终 `libs/runtime/jars/systemui-flags.jar` SHA-256：`59d326ec79fc12e0926f53396dd1ed71fba67b23042c72ac736a7fd7736b0ddc`。
- `uv run python -m pytest tools/tests/test_rom_alignment_patches.py -q` → **3 passed**；本地脚本额外断言 368 方法中 357 非刻意项 == ROM、11 刻意项 == `True` 全通过。

### 4. 普通构建与 Pixel 10 模拟器验证（2026-12-24）

- **普通构建（无临时替换脚本、无 init 脚本）**：`./gradlew :app:assembleDebug --console=plain --max-workers=4` → **`BUILD SUCCESSFUL in 31s`，0 错误**。
- **aconfig 门禁**：`uv run python tools/check_aconfig_jarjar_references.py --apk app/build/outputs/apk/debug/app-debug.apk` → **`RESULT=PASS`**（14 个 DEX，0 违规）。
- **部署（`emulator-5554`，全新目录 bind mount）**：
  - 新目录 `/data/local/tmp/sysui-romflags-1798093476`（`chown 0:0`、`chmod`、`chcon u:object_r:system_file:s0`、`umount -l`（幂等忽略非挂载错误）、`mount --bind`、`touch`、`chcon`、清 `/data/dalvik-cache/*SystemUI*` 后重启 zygote）。
  - `mountinfo` 与 `sha256sum` 核验：挂载内 `SystemUI.apk` SHA-256 前缀 `05186e80297521fb` 与本地 `app-debug.apk` 完全一致。
  - `dumpsys package` 确认 `minSdk=35 targetSdk=35`、`flags=[ SYSTEM DEBUGGABLE ... ]`；`dual_shade=1`；`lockscreen.disabled=0`、`locksettings set-disabled false` 恢复正常锁屏默认。
  - SystemUI PID 在展开/收起通知面板、展开 QS 设置面板、锁屏/点亮/解锁全流程中始终为 `24606` 未变，`logcat -b crash` FATAL 数 = **0**，main 日志 FATAL/ANR 数 = **0**。
  - 视觉结果（截图保存在 `app/build/outputs/apk/debug/verify-screenshots/` 下，不入 git）：
    - `romflags-aligned-notifications.png`：每条通知恢复独立浅色圆角磨砂卡片；分组通知展开后外层圆角卡片包裹、内部子项分隔线清晰、带展开/收起箭头；静音区卡片独立，底部“全部清除”等胶囊按钮层次分明，不再与面板融合。
    - `romflags-aligned-qs.png`：QS 磁贴卡片正常（QS 亮度条蓝条内出现齿轮图标的现象在本轮 flag 对齐前后均存在，属于独立的亮度条绘制/资源问题，非本轮通知卡片问题）。
    - `romflags-aligned-keyguard.png`：锁屏时钟、日期、底部锁图标与通知入口图标显示正常。
### 5. 虚拟机运行环境文档与清理补充（2026-12-24）

- 完整虚拟机环境说明已单独成文并同步到实时状态 owner：详见
  [`../architecture/2026-12-24-pixel10-emulator-environment.md`](../architecture/2026-12-24-pixel10-emulator-environment.md)，并在 `docs/CURRENT_STATE.md` 顶部「本机 Windows / Pixel 10 模拟器运行环境」小节登记。
- 清理了模拟器 `/data/local/tmp/` 下 **5 个已卸载的旧 `SystemUI.apk` 测试目录**（`sysui-cardfix-*`、`sysui-dual-flex`、`sysui-notif-*`、`sysui-plain-*`，每个约 210MB），清理时逐一核对 `mountinfo` 跳过当前活跃挂载目录 `/data/local/tmp/sysui-romflags-1798093476`。
  - 清理后 `df -h /data` 由 `1.2G used (23%)` 降为 **`288M used / 5.5G avail (5%)`**，仅保留当前正在挂载的 `sysui-romflags-1798093476`。
- 补充实测环境事实：AVD `config.ini` `hw.ramSize=2048` 但客户机 `/proc/meminfo` 实测 `MemTotal=4006176 kB`（约 3.82 GiB）；模拟器由 `-avd Pixel_10 -no-snapshot-save -no-snapshot-load -no-boot-anim` 启动；当前在线的第二台 adb 设备为真实 TCL 平板 `PB6TKZR89PQGW49T`（`9475X` / `TAB_A1_Max_NP`），所有 adb 命令必须带 `-s emulator-5554`。
