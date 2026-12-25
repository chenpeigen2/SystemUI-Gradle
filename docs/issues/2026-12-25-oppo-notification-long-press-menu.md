# 2026-12-25 通知长按对齐 OPPO ColorOS 浮层菜单方案

## 背景
从 `chenpeigen2/oppo`（`jadx-output/SystemUI`）提取 OPPO ColorOS 通知长按完整实现：
- `OplusNotificationPopupMenuImpl.java`：替换 AOSP 原生卡片内翻转 `NotificationGuts`，长按单条通知或折叠组通知时弹出独立浮层菜单；明确拦截规则（已弹出、折叠态隐藏子项、展开动画中、已展开的多子项组头、透明度 `< 1` 时忽略）。
- `OverlayMenuAnchorHelper.java`：菜单宽 `206dp`（`notification_popup_menu_width`），非分屏竖屏下当锚点卡片顶边 `top >= screenHeight / 2` 时弹在卡片**上方**，否则弹在卡片**下方**。
- `OverlayMenuPanelView.java`：全屏半透明遮罩背景，点击空白区或返回键收起。
- `NotificationPopupMenuOperation.java` & `NotificationPopupMenuOperationImpl.java`：核心操作项为 **静默通知 / 取消静默**（切换通道重要性 `IMPORTANCE_LOW ↔ IMPORTANCE_DEFAULT`）、**更多设置**（直达通道/应用通知设置页并收起通知栏）、**关闭通知**（红字危险项，关闭通道/应用通知，系统不可关闭应用自动隐藏）。

## 架构设计（遵循 `sysui_ext_*` 单图解耦）
- **契约层**（`:sysui_ext_features`）：`NotificationLongPressEx.kt`（`NotificationLongPressAction`、`NotificationLongPressMenuItem`、`NotificationLongPressMenuSpec`、`NotificationLongPressCheckRequest`、`NotificationLongPressEx`，`EMPTY` 保留原生 `NotificationGuts`）。
- **实现层**（`:sysui_ext_features_impl`）：`OplusNotificationLongPressExImpl.kt`（`@Inject constructor()`，纯 JVM 实现全部拦截规则、上下锚点判定与菜单项构建）。
- **单图绑定**（`SystemUI-application/ext-src`）：在 `ShadeExtAospBridgeModule.kt` 新增 `@Binds @SysUISingleton`。
- **非镜像 UI 宿主**（`SystemUI-core/ext-src`）：`NotificationLongPressMenuHost.kt`，使用 `PopupWindow` 挂载至通知所在窗口 token（无需额外悬浮窗权限），绘制 ColorOS `206dp` 宽毛玻璃浮层菜单 + `1dp` 高光边框 + 弹性进出场动画，对接真实 `INotificationManager` 与 `ActivityStarter`。
- **AOSP 镜像最小 Hook**：`ExpandableNotificationRowController.java` 的 `setLongPressListener` 新增 3 行行为型委托（带 `CONV_ADD BEGIN/END: notif-long-press-ext`）。

## 验证结果
- [x] `uv run python .agents/skills/systemui-oppo-ext-architecture/scripts/audit_ext_architecture.py --strict` → `errors=0 warnings=0 infos=0 mirror_files=6875 ext_files=31 strict=True result=PASS`
- [x] `./gradlew :sysui_ext_product:test :app:assembleDebug --no-daemon --console=plain --max-workers=4` → `BUILD SUCCESSFUL`（单元测试全绿，完整调试 APK 打包成功）
- [x] `uv run python tools/check_aconfig_jarjar_references.py --apk app/build/outputs/apk/debug/app-debug.apk` → `RESULT=PASS`（`VIOLATIONS: 0`，`hidden-target definitions in APK: 0`）
