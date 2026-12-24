# 2026-12-24 OPPO 风格组通知样式迁移（SysUI Ext 解耦架构）

## 背景
从 `D:\code\oppo\jadx-output\SystemUI` 提取 OPPO ColorOS 组通知核心样式与交互参数：
- `OplusNotificationGroupExtImpl.java`
- `OplusNotificationChildrenContainerOverlayExImpl.java`
- `oplus_notification_expand_group_header.xml`
- `oplus_notification_collapsed_expand_button_number.xml`
- `values/dimens.xml`

核心视觉特征：
1. **清爽的展开组头（Expanded Group Header）**：左侧 `20dp` `sans-serif-semibold` 应用/组标题（`paddingTop=12dp, paddingBottom=6dp, paddingStart/End=4dp`），右侧 `26dp x 26dp` 圆形收起按钮；展开时淡出默认 AOSP 组头 chrome。
2. **折叠态堆叠缩放（Stacked Peeking Cards）**：子通知按索引缩放 `scale = max(0.1f, 1.0f - index * 0.05f)`（第 2/3 条为 `0.95`/`0.90`），展开过程中随 `expandFraction` 平滑插值到 `1.0f`。
3. **紧凑间距**：`dividerHeight=8dp`、`childPadding=3dp`、`collapsedBottomPadding=10dp`、`collapsedTopPadding=10dp`、`expandHeaderPaddingTop=12dp`、`countPillHeight=14dp`、`countPillTextSize=11dp`。
4. **过渡动画**：展开组头透明度随进度渐变，并在 API 31+ 过渡期叠加 `RenderEffect` 模糊（静止态清零为 `null`）；计数胶囊随展开缩放。

## 架构设计（遵循 `systemui-oppo-ext-architecture`）
拒绝 OPPO 遗留的 `DependencyEx` / `sDependency` / `isOplusLogic()` / `Any?` 容器 / 平行 Dagger 子图，改用仓库现有单图 `sysui_ext_*` 框架：

- **契约层** (`:sysui_ext_features`)：
  - `sysui_ext_features/src/main/kotlin/org/aosp/sysui/ext/features/notification/NotificationGroupStyleEx.kt`
  - 纯强类型值对象 + `default` 保留 AOSP 原生行为 + `EMPTY` 单例。
- **实现层** (`:sysui_ext_features_impl`)：
  - `sysui_ext_features_impl/src/main/kotlin/org/aosp/sysui/ext/features/notification/impl/OplusNotificationGroupStyleExImpl.kt`
  - `@Inject constructor()`，无 `SystemProperties` 裸读。
- **单图 Dagger 绑定** (`SystemUI-application/ext-src`)：
  - 在既有 `ShadeExtAospBridgeModule.kt` 新增 1 条 `@Binds @SysUISingleton`，未改动 `ReferenceSysUIComponent.java`。
- **非镜像 UI 宿主** (`SystemUI-core/ext-src`)：
  - `SystemUI-core/ext-src/org/aosp/sysui/ext/notification/group/NotificationGroupStyleOverlayHost.kt`
  - 纯代码构建展开组头与矢量折线收起图标，**0 个 AOSP XML 资源改动**。
- **AOSP 镜像最小 Hook**（全部带 `CONV_ADD BEGIN/END: notif-group-style-ext` 标记）：
  - `ExpandableNotificationRowController.java`：构造器注入 `NotificationGroupStyleEx` 并调用 `mView.setNotificationGroupStyleEx(...)`。
  - `ExpandableNotificationRow.java`：向 `mChildrenContainer` 转发 `NotificationGroupStyleEx`。
  - `NotificationChildrenContainer.java`：5 处单行委托至 `mGroupStyleHost`（`initDimens`、`onMeasure`、`onLayout`、`setGroupHeader`、`applyState`、`setChildrenExpanded`）。

## 验证计划
1. `uv run python .agents/skills/systemui-oppo-ext-architecture/scripts/audit_ext_architecture.py --strict`
2. `./gradlew.bat :sysui_ext_product:test :app:assembleDebug --no-daemon --console=plain --max-workers=4`
3. Bind mount 部署至 Pixel 10 模拟器 (`-s emulator-5554`) 验证启动与组通知显示。
