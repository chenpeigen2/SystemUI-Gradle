# 2026-12-25 OPPO ColorOS 通知全量视觉对齐（单条 + 组通知 + 毛玻璃卡片 + 按钮）

## 背景
对照真实 OPPO ColorOS 通知中心截图（`photo-20261225-142839-wfs9l4.jpg`），排查当前实现（仅覆盖折叠组通知局部样式）与真实 ColorOS 通知的核心差异：

1. **单条通知完全未适配**：当前仅处理 `NotificationChildrenContainer`（`childCount > 1` 的组通知），单条通知与展开后的子通知仍显示 AOSP 原生小图标 + 应用名顶栏 + 大圆形展开胶囊。ColorOS 单条通知应为：左侧 `38dp` 全彩圆角应用图标（`10dp` 圆角），右侧第 1 行为 semibold 标题 + 右对齐时间 + 仅可展开时显示的细折线箭头（无应用名顶栏），第 2–3 行为最多 2 行正文，右侧可选 `36dp` 大图/缩略图。
2. **卡片表面与独立圆角间距未对齐**：AOSP 列表项默认 `notification_divider_height = 2dp`、`notification_corner_radius_small = 4dp`，导致中间卡片紧贴且近直角。ColorOS 所有通知卡片均为**独立 `24dp` 全圆角卡片**、`10dp` 卡片间距、半透明毛玻璃底色 + `1dp` 顶部高光渐变边框。
3. **折叠组通知细节偏差**：
   - 应用图标偏小（`32dp` → 应为 `38dp`，`10dp` 圆角）；
   - 角标胶囊在深色下发暗（`hsv[2]=0.28` → 应为高对比度珍珠白 `#F5FFFFFF` + 深色加粗数字 `#E61C1E22`，单位数正圆 `18dp`，多位数水平胶囊，叠于图标右上角）；
   - 多行预览字重不统一（原仅第 1 行全粗体、第 2/3 行全常规小字 → 应每行均用 `Spannable`：**标题/发信人 semibold 亮色 + 正文 regular 次亮色**，统一 `14dp` 字号、`6dp` 行距）；
   - 缺少每行左侧 `16dp` 圆形发信人头像（如 Telegram 组通知每行消息前的小头像）。
4. **通知栏顶部设置按钮与底部清除按钮**：应同步采用 ColorOS 半透明毛玻璃圆形/胶囊底与 `1dp` 高光描边。

## 架构设计（严格遵循 `systemui-oppo-ext-architecture`）
- **契约层**（`:sysui_ext_features`）：在 `NotificationGroupStyleEx.kt` 新增 `NotificationCardStyle` 数据类与 `cardStyle()` 方法（默认 `NotificationCardStyle.ORIGINAL` 保持 AOSP 原生行为）。
- **实现层**（`:sysui_ext_features_impl`）：在 `OplusNotificationGroupStyleExImpl.kt` 返回 ColorOS `NotificationCardStyle` 与更新后的 `NotificationGroupSpacing`。
- **非镜像 UI 宿主**（`SystemUI-core/ext-src`）：
  - `NotificationCardSurfaceHost.kt`：负责在 `NotificationBackgroundView` 上绘制 ColorOS 毛玻璃底色与 `1dp` 渐变高光边框。
  - `NotificationSingleCardOverlayHost.kt`：负责渲染 ColorOS 折叠态单条通知卡片（自动跳过自定义 RemoteViews / MediaStyle / CallStyle / 进度条 / 展开态 / 锁屏隐藏态，展开时无感切回 AOSP 原生展开视图）。
  - `NotificationGroupStyleOverlayHost.kt`：升级折叠组通知图标（`38dp`）、珍珠白角标、每行 `16dp` 圆形发信人头像、`Spannable` 分段字重、时间兜底与毛玻璃过渡表面。
  - `ShadeNotificationActionsOverlayHost.kt`：升级顶部设置按钮与底部清除胶囊为毛玻璃 + `1dp` 高光描边。
- **AOSP 镜像最小 Hook**（全量 `CONV_ADD` / `CONV_MOD` 闭环，零 AOSP XML 资源改动）：
  - `NotificationBackgroundView.java`：委托 `NotificationCardSurfaceHost` 绘制毛玻璃表面与边框。
  - `ExpandableNotificationRow.java`：转发 `cardStyle` 至 `mBackgroundNormal` 与 `mSingleCardHost`，统一 `24dp` 圆角与全圆角请求，折叠高度与布局委托 `mSingleCardHost`。
  - `NotificationStackScrollLayout.java` / `StackScrollAlgorithm.java` / `NotificationStackScrollLayoutController.java`：通过已注入单图 `@SysUISingleton` 的 `NotificationGroupStyleEx` 将卡片间距对齐为 `10dp`。

## 验证记录
- [x] `uv run python .agents/skills/systemui-oppo-ext-architecture/scripts/audit_ext_architecture.py --strict` → `PASS (errors=0 warnings=0 infos=0)`
- [x] `./gradlew :sysui_ext_product:test --no-daemon --console=plain` → `BUILD SUCCESSFUL`（含 `NotificationCardStyle` 与更新后的 ColorOS 间距断言）
- [x] `./gradlew :app:assembleDebug --no-daemon --console=plain --max-workers=4` → `BUILD SUCCESSFUL`（已从 GitHub Release 安装 `android-SysUISdk` 并修复 `ExpandableNotificationRow.calculateMaxRadius()` 重复定义，产出 195 MB [app-debug.apk](file:///home/antigravity/chenpeigen2/SystemUI-Gradle/app/build/outputs/apk/debug/app-debug.apk)）
- [x] `uv run python tools/check_aconfig_jarjar_references.py --apk app/build/outputs/apk/debug/app-debug.apk` → `RESULT=PASS`（14 dex, 100,322 classes, `VIOLATIONS: 0`）
- [ ] 云端无 `/dev/kvm` 硬件虚拟化：已安装 `emulator` 37.3.10 与 `system-images;android-37.2;default;x86_64` 并以 `ANDROID_I_WANT_MY_TCG=yes` 启动 `Pixel_10`、bind-mount 部署 APK（无崩溃），但纯软件 TCG 解释执行 195 MB Debug multi-dex 触发 `com.android.systemui` / `system` 60s ANR 看门狗，无法完成实机录屏；需在带硬件虚拟化的本机 `Pixel_10` 模拟器部署并录屏验收。
