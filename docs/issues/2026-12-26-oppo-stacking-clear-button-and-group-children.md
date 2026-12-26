# 2026-12-26 修复删除按钮被遮挡、展开组子卡片未堆叠与底部无圆角问题（`def.png`）

## 问题现象（基于真机截图 `def.png`）
1. 底部删除按钮（`×`）消失。
2. 展开通知组（`媒体样式测试`）滚到底部时，底部出现未缩放/无圆角的扁平条，且组内子卡片未参与 OPPO 动态堆叠。

## 根因定位
1. **删除按钮被 `NotificationStackScrollLayout` 盖住**：`SceneWindowRootViewBinder.kt:191` 将 `sharedNotificationContainer`（含 NSSL）添加在 `SceneContainerView`（Compose）**之后**，因此 NSSL 始终绘制在 Compose 之上；当通知延伸至底部后，Compose 内的 `ClearAllButton` 被 NSSL 完全遮挡。
2. **`applyStackedLayout` 执行顺序早于 `getNotificationChildrenStates`**：`StackScrollAlgorithm.resetViewStates()` 中 `applyStackedLayout` 位于 `getNotificationChildrenStates()` 之前，导致展开组内子通知的 `ExpandableViewState` 被后者覆盖，且 `NotificationStackingHost` 未遍历展开组的 `attachedChildren`（对比 OPPO `DynamicStackAlgorithm.java:388,415` 对 `isChildInGroup()` 的绝对 Y 换算与逐子项堆叠）。
3. **原生 `FooterView` 与 `i == lastIdx` 导致底部出现无圆角宽条**：双栏下拉下原生 `FooterView` 未被隐藏，且 `i == lastIdx` 强制 `restartStack = true` 导致最后一张卡片保持满宽不缩放；同时 `extraBottomPaddingDp = 0` 使 `stackCutoff` 贴死手势条底部，缺少删除按钮下方留白。

## 修复方案
1. `ShadeNotificationActionsOverlayHost.kt`：在 `ClearAllButton` 中通过 `DisposableEffect` 将毛玻璃 `×` 胶囊按钮以原生 View 挂载至 `sharedNotificationContainer`（NSSL 同级之后，`translationZ = 24dp`），保证按钮永远悬浮在所有通知卡片之上且可点击；将 `extraBottomPaddingDp` 设为 `16`（使通知堆叠底线精准落在删除按钮下方一点点、手势条上方留出呼吸间距）。
2. `StackScrollAlgorithm.java`：将 `mStackingHost.applyStackedLayout(...)` 移至 `getNotificationChildrenStates(algorithmState)` **之后**。
3. `NotificationStackingHost.kt`：
   - 对展开组（`isSummaryWithChildren && isGroupExpanded`）保持父容器不缩放/不裁剪，转而遍历其 `attachedChildren` 按绝对 Y 执行动态堆叠与负 Z 轴收纳（完全对齐 OPPO `DynamicStackAlgorithm`）。
   - 堆叠激活时隐藏原生 `FooterView`，消除底部扁平无圆角条。
   - 移除 `i == lastIdx` 的 `restartStack` 强制项，使末尾卡片同样平滑缩放收纳。

## 验证结果
- [x] `uv run python .agents/skills/systemui-oppo-ext-architecture/scripts/audit_ext_architecture.py --strict` → `errors=0 warnings=0 infos=0 mirror_files=6875 ext_files=31 strict=True result=PASS`
- [x] `JAVA_HOME=/usr/lib/jvm/java-25-openjdk-amd64 ./gradlew :sysui_ext_product:test :SystemUI-core:compileDebugKotlin :app:assembleDebug --no-daemon --console=plain --max-workers=4` → `BUILD SUCCESSFUL`（JDK 25 全量通过）
- [x] `uv run python tools/check_aconfig_jarjar_references.py --apk app/build/outputs/apk/debug/app-debug.apk` → `RESULT=PASS`（`VIOLATIONS: 0`，`hidden-target definitions in APK: 0`）
