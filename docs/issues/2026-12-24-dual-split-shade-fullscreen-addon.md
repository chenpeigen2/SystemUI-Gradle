# Dual / Split Shade 全屏 Addon 化改造

> 日期：2026-12-24  
> 状态：实施中  
> 设备边界：只允许操作 `emulator-5554`；TCL 平板 `PB6TKZR89PQGW49T` 不操作。

## 1. 背景与已确认需求

用户要求通知中心与控制中心在完全展开时充分利用可用空间，并要求采用解耦的 Addon 架构：

- `:addon_interface`：中立布局策略 API；
- `:addon_impl`：唯一全屏策略实现；
- `:addon_dagger`：Dagger 绑定，接入 `ReferenceSysUIComponent`；
- `SystemUI-core` 仅依赖接口，通过可选单实现扩展点获取策略；产品根组件必须安装实现；
- AOSP 源码只做带 `CONV_ADD` 标记的薄插装，不修改资源，不创建 stub，不修改 SysUISdk。

行为边界：

| 模式 | 策略 |
|---|---|
| Dual | 当前通知中心或控制中心面板全宽、全高 |
| Split | 保留左右分栏宽度，两栏全高 |
| Single | 保持 AOSP 原布局 |

仅针对已解锁设备的完全展开态；锁屏、QQS、系统 Insets、过渡动画及内容自身尺寸不改。容器、滚动 Viewport 与背景铺满，不拉伸通知卡片或 QS 磁贴，不改变列数。无运行时开关，接入后必须生效。

## 2. 修改前定位证据

在 `emulator-5554` 分别执行：

```bash
adb -s emulator-5554 shell cmd statusbar expand-notifications
adb -s emulator-5554 shell cmd statusbar expand-settings
```

修改前截图保存在本地临时目录（不入 git）：

- `/tmp/sysui-before-notifications.png`
- `/tmp/sysui-before-qs.png`

两张截图均显示面板背景在内容底部结束，下方存在大面积非面板区域。

代码根因：

1. Dual 使用 `NotificationsShadeOverlay` / `QuickSettingsShadeOverlay`，而非 `ShadeScene` 的普通 Scene 内容；
2. 两者共用 `scene/ui/composable/OverlayPanel.kt`；
3. `VerticalExpandContainer` 仅调用 `.width(panelWidth)`，未设置高度，因此面板根背景和内部内容按内容高度收缩；
4. 通知 Overlay 的 `ScrollingNotificationPanel` 使用 `shouldFillMaxHeight=false` 默认值；
5. Split 的经典 View 布局 `status_bar_expanded.xml` 已为 `qs_frame` 设置 `0dp` 高度及 top/bottom constraints，通知容器为 `match_parent`，现有约束已经满足全高，不需要重复修改。

## 3. 实施计划

1. 新建三个独立 Kotlin/JVM Gradle 模块，注册到 `settings.gradle.kts`；
2. 接口定义 `ShadeSurface`、`ShadeLayoutMode`、`ShadeDimension`、`ShadeLayoutPolicy` 与 `ShadeLayoutAddon`；
3. 实现 Dual 全宽全高、Split 原宽全高、Single 原布局，并用 focused tests 固定六种 surface/mode 组合；
4. 在 `ShadeModule` 用 `@BindsOptionalOf` 声明可选扩展点；在 `AddonDaggerModule` 用 `@Binds` 安装唯一实现；
5. 两个 Dual Overlay 注入 `Optional<ShadeLayoutAddon>`，将策略传给共用 `OverlayPanel`；
6. `OverlayPanel` 将中立策略映射为 Compose `fillMaxWidth/fillMaxHeight`，内容区域占据头部之外的剩余高度；
7. 通知 Overlay 的滚动 Viewport 与 QS 默认滚动内容使用全高策略；QS 编辑/详情继承同一全屏外层容器；
8. `ReferenceSysUIComponent` 安装 `AddonDaggerModule`，确保产品构建默认生效；
9. AOSP 文件内新增内容均使用 `CONV_ADD BEGIN/END`；
10. 验证 focused tests、Debug/Release 构建、aconfig 静态门禁与模拟器运行。只在模拟器可安全进入 Split 时做 Split 运行验证，否则明确记录未运行验证。

## 4. 错误数演变

当前尚未修改源码，未运行构建。按项目规则，错误数仅作诊断信息，不作为回滚或审批阈值。

## 5. 待解决问题

- 确认全高后的通知滚动 Viewport 与 QS 自适应布局无内部约束冲突；
- 验证展开/收起、Dual 通知与 QS 切换、横竖屏及 SystemUI 稳定性；
- Split 当前运行架构下是否能在模拟器独立验证，需在不修改 TCL 平板、不破坏现有 Dual 配置的前提下评估。

## 6. 验证记录

尚未运行构建或修改后运行验证。

---

# 实施完成与验收报告（2026-12-24 补充）

## 7. 最终实现架构（Addon 三层 + Dagger）

### 7.1 Gradle 模块与依赖方向

新增三个独立 Kotlin/JVM 模块（与 17 个 AOSP 对齐模块完全隔离，原 17 模块边界未动）：

- `:addon_interface`：零 SystemUI 依赖的中立接口层：
  - `ShadeLayoutAddon`：`layoutFor(request: ShadeLayoutRequest): ShadeLayoutPolicy`
    - `ShadeLayoutRequest` 包含 `surface`、`mode`、`container: Any?`（**真实 SystemUI 对象**，如 `shadeDimensions`、`viewModel`、`context`、`mView`）、`availableWidthPx`、`isFullWidthMode`，实现层可直接访问。
    - `ShadeLayoutPolicy` 包含 `width`、`height`（`ORIGINAL` / `FILL_AVAILABLE`）与 `horizontalPosition`（`ORIGINAL` / `CENTER_AVAILABLE`）。
  - `ShadeNotificationActionsAddon`：`actionsFor(request: ShadeNotificationActionsRequest): ShadeNotificationActionsSpec`
    - 请求含 `mode`、`isUnlocked`、`isLandscape`、`container: Any?`；
    - 策略含 `hideNativeFooter`、`showClearAllButton`、`clearAllPlacement`（`BOTTOM_CENTER` / `END_CENTER`）、`showSettingsButton`、X 胶囊宽高（`88dp × 44dp`）与边距（竖屏底部 `32dp`、横屏右侧 `38dp`）。
- `:addon_impl`：仅依赖 `:addon_interface` 与 `javax.inject`：
  - `FullscreenShadeLayoutAddon`：Dual 全宽全高（宽屏/横屏 Dual 下通知堆叠 `CENTER_AVAILABLE` 居中、窄屏 `ORIGINAL` 不变）；Split 保持分栏宽、全高；Single 完全保持原布局。
  - `FullscreenShadeNotificationActionsAddon`：仅在 **已解锁（`isUnlocked=true`）且 `ShadeMode.Dual`** 下隐藏原生 Footer、启用 X 清空按钮（竖屏 `BOTTOM_CENTER`、横屏 `END_CENTER`）与右上角设置入口；锁屏、Single、Split 一律返回 `DEFAULT` 原生行为。
- `:addon_dagger`：`AddonDaggerModule` 用 `@Binds` 绑定上述两个唯一实现；装入 `:SystemUI-application` 的 `ReferenceSysUIComponent`（产品构建默认必生效，无运行时开关）。
- 系统侧解耦：`ShadeModule` 使用 `@BindsOptionalOf` 声明两个可选扩展点，`SystemUI-core` 只依赖 `Optional<Shade*Addon>` 接口，绝不 import `addon_impl` 或 `addon_dagger`。

### 7.2 AOSP 薄插装点（均带 `CONV_ADD` / `CONV_MOD` 标记）

- `OverlayPanel.kt`：策略映射为 `fillMaxWidth` / `fillMaxHeight`；全宽策略忽略宽屏悬浮半宽 `panelMargins`；内容区在 header 下方 `weight(1f)` 填充剩余高度。
- `NotificationsShadeOverlay.kt` / `QuickSettingsShadeOverlay.kt`：传入 `ShadeLayoutRequest(container = shadeDimensions / contentViewModel)` 获取策略；通知滚动 Viewport `shouldFillMaxHeight` 与 `weight(1f)`；QS 容器与默认布局继承全高（编辑/详情共用同一全屏外层容器）。
- `NotificationsQSContainerController.kt`：Split 下显式应用全高策略约束（`qs_frame` `MATCH_CONSTRAINT` + bottom 连接，通知列表 `MATCH_PARENT`）。
- 横屏通知居中：`SharedNotificationContainerViewModel` 与 `SharedNotificationContainer` 新增 `HorizontalPosition.Centered(maxWidth)`（水平 bias `0.5f`、左右对称 margin、不拉宽成整条横幅），由 `ShadeLayoutRequest(container = context, isFullWidthMode = shadeModeInteractor.isFullWidthShade)` 驱动。
- OPPO 风格通知动作（参考 `D:\code\oppo\jadx-output\SystemUI` 只读分析）：
  - OPPO 源码依据：`OplusNotificationFooterViewExImpl.hideFooterView()` 直接隐藏整个原生 Footer；`ClearAllController.updateLayoutParams()` 在 `isLandInSeparateMode` 时将 `clear_all` 放到右侧（`endToEnd` + `marginEnd=clear_all_icon_margin_end_land`），竖屏放底部居中（`32dp + navBarHeight`）；`OplusClearAllButton` 尺寸 `88dp × 44dp`、X 图标。
  - 我们的实现（不复制 OPPO 代码/资源、**零新增 res 文件**）：
    - `NotificationListViewBinder`：组合 `shouldShowFooterView`、`shadeMode`、`isShowingOnLockscreen` 与横屏流，命中策略时 `footerView.setVisible(false, false, null)`（真实 `GONE`、不占位不拦截触摸），锁屏或模式变化时响应式恢复原 Footer。
    - `NotificationsShadeOverlay`：用 Compose 画 X 胶囊（复用现有 `R.drawable.ic_close`）与右上角齿轮（复用现有 `R.drawable.ic_qs_footer_settings`，通过 `OverlayShadeHeader` 新增的默认空参 `leadingEndContent` 放在系统图标胶囊左侧、与日期/时间同排，QS 不受影响）；显示状态直接订阅 `FooterViewModel.clearAllButton.isVisible` 与 `settingsButtonVisible`。
    - 点击行为：X 调用原生 `NotificationStackScrollLayout.clearAllNotifications(!hasNonClearableSilent)`（与原生“全部清除”同函数，清空后收起面板）；齿轮使用 `ActivityStarter.startActivity(Intent(Settings.ACTION_NOTIFICATION_SETTINGS).addFlags(CLEAR_TOP | SINGLE_TOP), dismissShade = true)`。

## 8. 验证证据（实测命令与结果）

### 8.1 单元测试

`:addon_impl:test`：**11/11 通过，0 失败 0 错误**（`FullscreenShadeLayoutAddonTest` 7 个 + `FullscreenShadeNotificationActionsAddonTest` 4 个，覆盖 Dual 宽/窄屏居中、Split、Single、锁屏 `isUnlocked=false` 保持原生 Footer、以及 `container` 真实对象透传断言）。

### 8.2 构建与 aconfig 静态门禁

- Debug：`:app:assembleDebug` → **BUILD SUCCESSFUL**；`check_aconfig_jarjar_references.py` → **`RESULT=PASS`**（0 old-owner 违规，0 hidden target 定义）。
- Release：**按用户 2026-12-24 最新指令“不要跑release直接提交commit吧”，最终验收未跑 Release**。早前一次 Release 尝试在并发构建污染 `build/` 时失败（`Factory` 重复方法），未在最终干净隔离状态下重跑。

### 8.3 Pixel 10 模拟器（`emulator-5554`）运行实测

最终部署 APK SHA-256：`84ae968a6996b3cd3171f6d9467ffc58518b61383b31ae0956901f3264d71348`（目录级 bind mount，`dual_shade=1`；TCL 平板 `PB6TKZR89PQGW49T` 全程未操作）。

| 验证项 | 实测结果 |
|---|---|
| Dual 竖屏全屏 | 面板容器 `notifications_container` bounds `[0,63][1080,2424]`，背景铺满至底部；6 条测试通知 + 静音分区同屏可见（修改前同屏仅约 2 组且下方大片非面板留白） |
| QS 控制中心全屏 | 面板全高铺满；编辑模式 `EditModeRoot` bounds `[42,105][1038,2382]` 全高生效 |
| 横屏 Dual 全屏与通知居中 | 面板全宽全高（2424×1080 方向）；通知卡片水平居中（两侧留白对称），不贴左/右半屏 |
| 原生底部按钮去除 | 已解锁 Dual 通知中心视图树中不再出现 `history_button`、`dismiss_text`、`settings_button` 原生节点 |
| X 清空按钮（竖屏） | 88dp×44dp 胶囊位于底部正中，实测 bounds `[425,2161][656,2277]`（中心 x=540）；点击后 4 条可清除通知全部被清空收起，仅保留不可清除的“序列控制台”通知；随后无剩余可清除通知时 X 按钮自动隐藏 |
| X 清空按钮（横屏） | 横屏有可清除通知时 X 胶囊位于屏幕**右侧垂直居中**（`CenterEnd`、距右 `38dp`），与居中的通知卡片互不遮挡 |
| 右上角设置齿轮 | 位于顶部栏右上角、系统图标胶囊左侧（bounds `[664,0][774,63]`），与左侧日期/时间同排；点击成功打开 `Settings$ConfigureNotificationSettingsActivity`（原生“通知”设置页），SystemUI PID 保持不变 |
| 锁屏边界 | 单测已验证 `isUnlocked=false` 返回原生策略；binder 通过 `isShowingOnLockscreen` 响应式恢复原生 Footer 可见性。注：本模拟器为非加密滑动锁屏，`cmd statusbar expand-notifications` 会绕过锁屏进入已解锁 Overlay，故锁屏锁定态未单独截图（如实记录） |
| 稳定性 | 多轮通知/控制中心切换 + 横竖屏切换后 SystemUI PID 全程恒定（如 `12208`），crash buffer FATAL 0、main 日志 FATAL 0 |
| Split 运行验证 | **未在运行期进入 Split**（Pixel 10 手机上 `DualShadeFlag=true` 使 `ShadeModeInteractor` 只产生 Single/Dual；Split 策略由单测覆盖，经典 View Split 约束已接线），TCL 平板按约定未操作 |

## 9. 踩坑与并行环境问题记录

1. **`startSettingsIntent(view, ...)` 在 Compose 根 View 上崩溃（已修复）**：AOSP `StatusBarNotificationActivityStarter` 内部调用 `ActivityTransitionAnimator.fromView(view)`，强制要求 `View` 实现 `LaunchableView`，传 `ComposeView` 会在 `AsyncTask` 抛 `IllegalArgumentException` 杀死 SystemUI（曾导致 PID 31803 重启）。改用 `ActivityStarter.startActivity(intent, dismissShade = true)` 后实测零崩溃。
2. **并行 Agent 同目录并发构建污染（环境级问题）**：本任务执行期间，另一个并行 Agent 在同一工作目录开发 `sysui_ext_*` 框架并持续运行 Gradle / `./gradlew --stop`。共享 `build/` 目录导致 Dagger `Factory` 重复、`NoClassDefFoundError: KClasses`、DEX `UP-TO-DATE` 假命中与 daemon 被停。最终通过本地 gitignored 脚本 `.gradle/addon-isolated-builds.init.gradle` 将全部项目 `buildDir` 重定向到 `.gradle/addon-builds/` 并配合 `--no-daemon`（避免 `--stop` 杀掉注册 daemon）完成干净隔离构建，未修改或回滚对方任何源码与模块配置。
3. **提交归属说明**：并行 Agent 在其本地提交 `5ca42db7` 中把工作区里本任务的 `addon_*` 与 Shade 插装文件连同其 `sysui_ext_*` 框架一并提交到了本地 `main`（未 push）。为避免重写对方正在使用的共享分支历史，本任务不执行 reset/rebase，仅用后续文档提交收口并如实记录该事实。
