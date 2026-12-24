# Pixel 10 模拟器当前运行环境说明（2026-12-24 实时快照）

> 快照采集时间：2026-12-24。本文描述当前正在运行的 **Windows 宿主机 + `Pixel_10` 模拟器（`emulator-5554`）** 的完整环境、SystemUI 部署方式、已开启的 flag/设置、持久性边界与常用运维命令。
> **重要纪律**：本机同时连接有真实 TCL 设备，**任何 `adb` 命令必须显式带 `-s emulator-5554`**（切勿裸跑 `adb shell` / `adb install`）。

---

## 1. 当前 adb 设备列表

```text
PB6TKZR89PQGW49T    device product:9475X_EEA model:9475X device:TAB_A1_Max_NP   ← 真实 TCL 平板，禁止操作
emulator-5554       device product:sdk_phone64_x86_64 model:Android_SDK_built_for_x86_64 device:emu64x
```

- 早期曾连接过手机 `EUUWHUMNUST47X7L`，2026-12-24 当前实际在线的外部物理设备为平板 `PB6TKZR89PQGW49T`（型号 `9475X` / `TAB_A1_Max_NP`）。本环境所有改动只针对 `emulator-5554`。

---

## 2. 宿主机与 SDK / 构建工具链

| 项 | 当前实际值 |
|---|---|
| 宿主机系统 | Windows 10 (`10.0 amd64`)，32 GB 物理内存机器（避免 Gradle + Kotlin daemon 大堆 OOM） |
| 项目仓库路径 | `D:\code\SystemUI-Gradle-AOSP17-QPR2` |
| 当前分支 | `main`（跟踪 `github/android17-qpr2`，remote URL 仍为 `git@github.com:chenpeigen2/SystemUI-Gradle.git`） |
| SDK 根目录 | `C:\Users\peigen1.chen\AppData\Local\Android\Sdk`（`local.properties` 中 `sdk.dir` 指向此处，不入 git） |
| 自定义编译 SDK | `compileSdkPreview = "SysUISdk"`，位于 `<SDK>\platforms\android-SysUISdk`（`Pkg.Revision=2`，保持官方发布包原样未修改） |
| build-tools | `37.0.0`（含 `aapt2.exe`、`dexdump.exe`、`zipalign.exe`、`lib/apksigner.jar`） |
| Android Emulator | **37.3.10.0**（`build_id 16970787`），二进制在 `<SDK>\emulator\emulator.exe` |
| adb 二进制 | `<SDK>\platform-tools\adb.exe` |
| Gradle / JVM | **Gradle 9.5.0**；Launcher JVM **Microsoft OpenJDK 21.0.13.1**（`gradle/gradle-daemon-jvm.properties` 要求兼容 Java 21） |
| Gradle 内存参数 | `gradle.properties`：`org.gradle.jvmargs=-Xmx6g -Dfile.encoding=UTF-8`，`kotlin.daemon.jvm.options=-Xmx6g`；命令行推荐 `--console=plain --max-workers=4` |
| 普通构建命令 | `./gradlew :app:assembleDebug --console=plain --max-workers=4`（当前**无需任何临时替换脚本、无需 init 脚本**，直接产出可在本 ROM 运行的 APK） |
| aconfig 门禁 | `uv run python tools/check_aconfig_jarjar_references.py --apk app/build/outputs/apk/debug/app-debug.apk`（当前 `RESULT=PASS`） |

---

## 3. AVD 定义与 ROM 版本

### 3.1 AVD 硬件与配置（`Pixel_10`）

- AVD 名称：`Pixel_10`；显示名 `Pixel 10`（`avd.ini.displayname=Pixel 10`）。
- `config.ini` 路径：`C:\Users\peigen1.chen\.android\avd\Pixel_10.avd\config.ini`。
- 硬件机型档案：`hw.device.manufacturer=Google`，`hw.device.name=pixel_10`（Pixel 10 轮廓配置）。
- 屏幕：`1080 x 2424`（`wm size` 实测 `Physical size: 1080x2424`），密度 **`420` dpi**（`hw.lcd.density=420`，`wm density` 实测 `420`）。
- CPU / 内存：ABI `x86_64`（`abi.type=x86_64`），`hw.cpu.ncore=4`（4 核）；`config.ini` 中 `hw.ramSize=2048`、`vm.heapSize=228`，但客户机内核 `/proc/meminfo` 实测 **`MemTotal: 4006176 kB`（约 3.82 GiB / 4 GB）**，以运行时实测为准。
- GPU：`hw.gpu.enabled=yes`，`hw.gpu.mode=auto`。
- 数据分区：`disk.dataPartition.size=6G`；清理旧测试目录后 `df -h /data` 实测 **5.8G 总量、288M 已用、5.5G 可用（5%）**。
- `PlayStore.enabled=false`，非 Google Play 版镜像。

### 3.2 系统镜像与 ROM build 信息

- 系统镜像目录：`C:\Users\peigen1.chen\AppData\Local\Android\Sdk\system-images\android-37.2\default\x86_64\`（`config.ini` 的 `image.sysdir.1=system-images\android-37.2\default\x86_64\`）。
- 该镜像为**官方 Android SDK System Image**（带 `package.xml`、`VerifiedBootParams.textproto`、`NOTICE.txt`）：
  - `Pkg.Desc=Android SDK System Image`，`Pkg.Revision=8`
  - `AndroidVersion.ApiLevel=37.2`，`AndroidVersion.ExtensionLevel=24`
  - `SystemImage.TagId=default`（Default Android System Image），`SystemImage.Abi=x86_64`
- 客户机内实测 `getprop`：

| 属性 | 值 |
|---|---|
| `ro.build.fingerprint` | `Android/sdk_phone64_x86_64/emu64x:17/CE4A.260930.018/17096306:userdebug/test-keys` |
| `ro.build.id` / `ro.build.display.id` | `CE4A.260930.018` / `sdk_phone64_x86_64-userdebug 17 CE4A.260930.018 17096306 test-keys` |
| `ro.build.version.release` / `ro.build.version.sdk` | `17` / **`37`**（Android API 37，非 35；我们构建的 APK 是 `minSdk=35 targetSdk=35`） |
| `ro.build.version.incremental` | `17096306` |
| `ro.product.name` / `ro.product.device` / `ro.product.model` | `sdk_phone64_x86_64` / `emu64x` / `Android SDK built for x86_64` |
| `ro.build.type` / `ro.build.tags` | `userdebug` / `test-keys`（因此 `adb root` 可用，`adbd` 以 root 运行） |
| `ro.hardware` / 内核版本 | `ranchu` / `Linux 6.12.81-android16-6-g4f69fc7b210c-ab16167562` |
| `ro.build.date`（换算 UTC+8） | `2026-12-03 03:29:53 +0800`（镜像分区文件 mtime 同为 `2026-12-03`；Build ID 中 `260930` 为分支清单切分代号） |
| `persist.sys.locale` | `zh-Hans-CN`（中文界面） |
| `ro.serialno`（内部属性） | `EMULATOR37X3X10X0`（adb 序列号仍为 `emulator-5554`） |

---

## 4. 模拟器当前启动方式与进程

当前由两条进程组成（父子关系）：

- `emulator.exe` PID `8284`：
  `C:\Users\peigen1.chen\AppData\Local\Android\Sdk\emulator\emulator.exe -avd Pixel_10 -no-snapshot-save -no-snapshot-load -no-boot-anim`
- 子进程 `qemu-system-x86_64.exe` PID `27984`：同样的 `-avd Pixel_10 -no-snapshot-save -no-snapshot-load -no-boot-anim` 参数。

**关键含义（持久性边界）**：

| 操作 | SystemUI 定制 bind mount 是否保留 | `/data`（设置、通知 flag 覆盖等）是否保留 |
|---|---|---|
| `setprop ctl.restart zygote`（软重启 SystemUI/zygote） | **保留**（挂载命名空间不变） | **保留** |
| `adb shell stop && start` 或 SystemUI 自身空闲重启 | **保留** | **保留** |
| **模拟器冷关机再启动 / 关闭窗口重启 / `adb reboot`** | **丢失！恢复官方 ROM 原版 `SystemUI.apk`** | **保留**（`/data` 分区持久化在 qcow2 镜像中；但挂载不会自动重做） |

原因：启动参数带 `-no-snapshot-load -no-snapshot-save`，不加载也不保存 QuickBoot 快照；同时 `/system_ext` 是**只读 (`ro`) 分区**，我们从未往分区里写文件，只用运行时内存挂载命名空间里的 `mount --bind` 覆盖挂载点。因此：
- 底层官方 ROM `SystemUI.apk`（大小 `44,701,834` 字节）完好无损；
- 模拟器重启后只需重新执行 §6 的部署命令即可再次挂载最新 APK，**无需刷机**。

---

## 5. 当前 SystemUI 运行状态与已生效的 flag / 设置

### 5.1 当前挂载与包信息

- 包名：`com.android.systemui`，`pm path` 为 `package:/system_ext/priv-app/SystemUI/SystemUI.apk`。
- 实际加载来源：目录级 bind mount 把 `/data/local/tmp/sysui-romflags-1798093476` 挂到了 `/system_ext/priv-app/SystemUI`。
  - `mountinfo` 行：`197 31 254:6 /local/tmp/sysui-romflags-1798093476 /system_ext/priv-app/SystemUI rw,nosuid,...`
  - 当前挂载目录是 `/data/local/tmp/` 下**唯一保留**的 `sysui-*` 目录（其余 5 个未挂载的旧拷贝已于 2026-12-24 清理，释放约 1 GB 空间）。
  - 挂载内 `SystemUI.apk` SHA-256 与本地 `app/build/outputs/apk/debug/app-debug.apk` **完全一致**：`05186e80297521fb0e55416d50bf365f59225d46d31747c8ce4ba2c988a7cf7f`。
- 包属性：`versionCode=37`、`versionName=17`、`minSdk=35 targetSdk=35`，`flags=[ SYSTEM DEBUGGABLE HAS_CODE PERSISTENT TEST_ONLY ALLOW_BACKUP ]`（`DEBUGGABLE` 生效，`FeatureFlagsClassic` 支持运行期覆盖）。
- 当前 SystemUI PID：`24606`（最近一次全流程截图/面板/锁屏操作期间稳定未重启，`0 FATAL / 0 ANR`）。

### 5.2 编译期 flag（`com.android.systemui.Flags`，提交在 git 的 `libs/runtime/jars/systemui-flags.jar` 中）

- 共 368 个常量 flag：**357 个非刻意 flag 与官方 ROM 默认值 100% 一致**，**11 个刻意打开的 flag 保持 `true`**：
  - Dual Shade / Flexiglass / bouncer 6 个：`dualShade`、`playKeyguardSoundsInFlexiglass`、`keyguardStateCallbackStartableRefactor`、`bouncerTransitionStateToSnapshotflow`、`deprecateAlternateBouncerKeyguardState`、`composeBouncer`；
  - 通知修复 5 个：`dualShadePinnedHunFix`、`fixDualShadeNsslAlphaOverlap`、`notificationMarkHunSeen`、`notificationAddXOnHoverToDismiss`、`notificationXButtonClipFix`。
- 其中修复通知卡片透明底色的关键两项：`notificationBackgroundTintOptimization=false`、`gateUnlockedScreenOffOnControl=false`（均与 ROM 对齐）。
- 完整对齐方法、证据与复现命令见 `docs/issues/2026-12-23-qpr2-pixel10-emulator-deployment.md` 的「2026-12-24 追加三」；完整 flag 表见 `docs/architecture/2026-12-24-systemui-feature-flags-inventory.md`。

### 5.3 设备端运行期设置与 classic flag 覆盖（在 `/data` 中，不入 git）

| 设置项 | 当前值 | 说明 |
|---|---|---|
| `Settings.Secure` `dual_shade` | **`1`** | Dual Shade 运行时开关（`DualShadeFlag` 还需 `Flags.dualShade()` 与 `scene_container` 为 true；jar 已满足，ROM 默认 `scene_container` 本身为 `true`） |
| `Settings.Secure` `lockscreen.disabled` | `0` | 锁屏已恢复开启（不再是早期测试时的禁用状态） |
| `locksettings get-disabled` | `false` | 密码锁禁用标志已恢复正常 |
| `Settings.Global` `stay_on` | `null`（未设置） | 当前未开启常亮覆盖 |
| `Settings.Global` `systemui/flags/bigpicture_notification_lazy_loading` | `{"type":"boolean","value":true}` | **唯一**的 `FeatureFlagsClassic` 运行期覆盖（大图通知延迟加载，用户要求开启），持久化在 Settings.Global 中，冷重启也不丢 |
| 其他 `Settings.Global` `systemui/flags/*` | 无 | 已核对无其他遗留 flag 覆盖 |

---

## 6. 常用运维操作速查（只在 `emulator-5554` 上执行）

> 设置 `ADB="C:/Users/peigen1.chen/AppData/Local/Android/Sdk/platform-tools/adb.exe"`（PowerShell 则 `$env:ADB=...`）。

### 6.1 启动模拟器（与当前一致，不加载/不保存快照）

```bash
"C:/Users/peigen1.chen/AppData/Local/Android/Sdk/emulator/emulator.exe" -avd Pixel_10 -no-snapshot-save -no-snapshot-load -no-boot-anim
```

### 6.2 普通构建 + 部署我们的 APK（全新目录 bind mount，安全可逆）

```bash
./gradlew :app:assembleDebug --console=plain --max-workers=4
```

部署要点（每次换新目录名，避免 PMS 缓存旧的 `ApplicationInfo`）：

```bash
ADB="C:/Users/peigen1.chen/AppData/Local/Android/Sdk/platform-tools/adb.exe"
"$ADB" -s emulator-5554 root
# 1) 创建全新目录并推入 app-debug.apk（假设远端目录为 $DIR）
# 2) chown -R 0:0、chmod 755 目录 / 644 apk、chcon -R u:object_r:system_file:s0
# 3) umount -l /system_ext/priv-app/SystemUI（若报未挂载则忽略）
# 4) mount --bind $DIR /system_ext/priv-app/SystemUI
# 5) touch /system_ext/priv-app/SystemUI/SystemUI.apk；chcon u:object_r:system_file:s0 ...apk
# 6) settings put secure dual_shade 1；rm -rf /data/dalvik-cache/*SystemUI*；sync
# 7) setprop ctl.restart zygote
# 8) 检查 /proc/self/mountinfo 确认 $DIR 在挂载源路径、sha256sum 与本地 APK 一致
```

### 6.3 临时切回官方原版 SystemUI（不重启模拟器）

```bash
"$ADB" -s emulator-5554 root
"$ADB" -s emulator-5554 shell umount -l /system_ext/priv-app/SystemUI
"$ADB" -s emulator-5554 shell rm -rf /data/dalvik-cache/*SystemUI*
"$ADB" -s emulator-5554 shell setprop ctl.restart zygote
```

### 6.4 运行期 classic flag 开关（安全写法，带 `timeout`）

```bash
# 开启（当前 bigpicture_notification_lazy_loading 已开启）
"$ADB" -s emulator-5554 shell timeout 8 am broadcast -a com.android.systemui.action.SET_FLAG --es name bigpicture_notification_lazy_loading --ez value true
# 恢复默认（去掉 --ez value）
"$ADB" -s emulator-5554 shell timeout 8 am broadcast -a com.android.systemui.action.SET_FLAG --es name bigpicture_notification_lazy_loading
```

- **切勿**运行不带参数的裸 `cmd statusbar flag`（此前导致 system_server 与 SystemUI binder 死锁）。
- `FeatureFlagsClassicDebug.handleSetFlag` 读取 extra 键为 `name`（String）和 `value`（Boolean，`--ez`）；旧注释里的 `--ei id` 已过时。

### 6.5 发测试通知（`adb root` 后避免 `NameNotFoundException: root`）

`adb root` 后直接 `cmd notification post` 会以 UID 0（包名解析为 `root`）调用 `NotificationManagerService` 被拒绝丢弃；用 `su 2000`（UID 2000 对应真实包 `com.android.shell`）发送：

```bash
"$ADB" -s emulator-5554 shell "su 2000 cmd notification post -t 'Title' -i @android:drawable/ic_dialog_email tag1 'Body text'"
```

### 6.6 Git 与远端推送状态提醒

- 提交链（本地 `main`）：`f20e92df`（zip 基线）→ `8910a7c3` → `43de122f` → `8f48d304` → `d5890fa4` → 本次环境文档 commit。
- GitHub `github/android17-qpr2` 远端当前停在 `43de122f`（`8910a7c3`、`43de122f` 已推送成功）。本地 `8f48d304`、`d5890fa4` 等后续 commit **尚未 push 到 GitHub**（当前公司网络对命令行出站 TCP 到 GitHub 有拦截/重置，需打开代理软件 `127.0.0.1:7897` 或切换手机热点后再推）。
- `origin`（公司 GitLab）与 `github/main` 均不要动；推送仅目标 `github/android17-qpr2`，快进推送（不要 force-push）。
