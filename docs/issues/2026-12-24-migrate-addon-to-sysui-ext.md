# 迁移 `addon_interface` / `addon_impl` / `addon_dagger` 到 SysUI Ext Framework

- 日期：2026-12-24
- 范围：删除旧 `:addon_interface`、`:addon_impl`、`:addon_dagger` 模块，并将 Dual/Split 全屏 Shade 布局策略与 OPPO 风格通知操作栏逻辑完整迁入 `sysui_ext_*` 架构体系（`systemui-oppo-ext-architecture` Skill 规范）。
- 目标：遵循单一 Dagger 组合根、构造器直注 `*Ex` 接口、无 `Any? container`、无 `Optional` / `@BindsOptionalOf`、无 `com.android.systemui.*` 包洗白、完整配对 `CONV_*` 块。

## 迁移映射

| 旧模块 / 类型 | 新模块 / 类型 |
|---|---|
| `:addon_interface` / `com.android.systemui.addon.shade.ShadeLayoutAddon` | `:sysui_ext_features` / `org.aosp.sysui.ext.features.shade.ShadeLayoutEx`（`ExtLifecycle` + default + `EMPTY`） |
| `:addon_interface` / `com.android.systemui.addon.shade.ShadeNotificationActionsAddon` | `:sysui_ext_features` / `org.aosp.sysui.ext.features.shade.ShadeNotificationActionsEx`（`ExtLifecycle` + default + `EMPTY`） |
| `ShadeLayoutRequest.container: Any?` / `ShadeNotificationActionsRequest.container: Any?` | 已移除（杜绝无类型逃生舱，`EXT008`） |
| `:addon_impl` / `com.android.systemui.addon.shade.impl.FullscreenShadeLayoutAddon` | `:sysui_ext_features_impl` / `org.aosp.sysui.ext.features.shade.impl.ShadeLayoutExImpl` |
| `:addon_impl` / `com.android.systemui.addon.shade.impl.FullscreenShadeNotificationActionsAddon` | `:sysui_ext_features_impl` / `org.aosp.sysui.ext.features.shade.impl.ShadeNotificationActionsExImpl` |
| `:addon_dagger` / `com.android.systemui.addon.shade.dagger.AddonDaggerModule` | `SystemUI-application/ext-src/org/aosp/sysui/ext/bridge/ShadeExtAospBridgeModule.kt` |
| `ShadeModule.kt` `@BindsOptionalOf` | 已移除（单一组合根直接绑定 `*Ex`） |
| `SystemUI-core` `Optional<ShadeLayoutAddon>` / `Optional<ShadeNotificationActionsAddon>` | 直接 `@Inject` `ShadeLayoutEx` / `ShadeNotificationActionsEx` |
| `addon_impl/src/test/...` | `:sysui_ext_product/src/test/kotlin/org/aosp/sysui/ext/product/ShadeExFrameworkTest.kt` |

## 额外修复

- 修复 `SystemUI-core/src/com/android/systemui/shade/NotificationsQSContainerController.kt` 中构造器参数处缺失配对 `// CONV_ADD END` 的问题（`CONV001`）。
- 删除 `SystemUI-core` 中已不再需要的 `import java.util.Optional`（`NotificationsShadeOverlay.kt`、`QuickSettingsShadeOverlay.kt`、`NotificationsQSContainerController.kt`、`NotificationListViewBinder.kt`、`SharedNotificationContainerViewModel.kt`）。
- `ReferenceSysUIComponent.java` 仅保留一行 `ShadeExtAospBridgeModule.class`（`CONV_ADD` 标记）。
- 将 `NotificationsShadeOverlay.kt` 中的按钮 UI（`ClearAllPillButton` / `NotificationSettingsButton`）、点击逻辑及 3 个额外依赖（`FooterViewModel.Factory`、`ActivityStarter`、`ActiveNotificationsInteractor`）全部抽离到非镜像目录 `SystemUI-core/ext-src/org/aosp/sysui/ext/shade/ui/ShadeNotificationActionsOverlayHost.kt`；`NotificationsShadeOverlay.kt` 相对纯净 AOSP（`e55c6fb2~1`）改动由 `+242/-2` 瘦身至 `+61/-2`（构造器仅新增 2 个扩展参数）。

## 验证结果

- `uv run python .agents/skills/systemui-oppo-ext-architecture/scripts/audit_ext_architecture.py --strict`：`SUMMARY errors=0 warnings=0 infos=0 mirror_files=6875 ext_files=25 strict=True result=PASS`（exit 0）。
- 全仓源码与 Gradle 文件扫描（`addon_interface` / `addon_impl` / `addon_dagger` / `com.android.systemui.addon` / `AddonDaggerModule` / `ShadeLayoutAddon` / `ShadeNotificationActionsAddon`）：`HITS: 0`。
- `.\gradlew.bat :sysui_ext_product:test :sysui_ext_product:run :SystemUI-application:compileDebugJavaWithJavac --no-daemon --console=plain`：`BUILD SUCCESSFUL in 9m 57s`（exit 0，142 actionable tasks）。
- Pixel 10 模拟器（`emulator-5554`）部署验证：待随后 `:app:assembleDebug` + bind mount 验证后补充。
