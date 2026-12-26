# 2026-12-25 通知堆叠底部无缝对齐 OPPO（消除底部硬裁剪与层级修正）

## 问题现象（基于真机截图 `abc.png`）
1. 底部卡片（`相机 · 消息 46`）在删除按钮（`×`）上方很远的位置被圆角矩形硬裁剪，且未出现 OPPO 风格的无缝堆叠层次。
2. 底部通知未延伸到删除按钮下方一点点的真实底部边界。

## 根因定位
1. **Compose 视口被 `extraBottomPaddingDp` 截短**：`NotificationsShadeOverlay.kt` 将 `stackBottomPadding` 叠加了 `extraBottomPaddingDp = 32 + 44 + 12 = 88dp`，导致 `stackBounds.bottom`（`ambientState.stackCutoff`）落在 `×` 按钮上方 ~90dp 处。
2. **NSSL `mRoundedClipPath` 底部硬裁剪**：`NotificationStackScrollLayout.setClippingShape()` 用 `stackBounds.bottom` + `28dp` 圆角构造 `mRoundedClipPath` 并在 `drawChild` 执行 `canvas.clipPath`，把穿过边界的卡片直接斜切。
3. **原生 `NotificationShelf` 仍在每帧裁剪卡片**：`StackScrollAlgorithm.resetViewStates()` 仍调用 `updateShelfState()`，且 `NotificationShelf.updateAppearance()` 在每帧调用 `view.setClipBottomAmount(...)`。
4. **SceneContainer `bottomBorderPx` 取值错误**：`NotificationStackingHost` 读的是 `ambientState.layoutMaxHeight` 并再减 `76dp`，未使用 SceneContainer 的 `ambientState.stackCutoff`。
5. **堆叠卡片 Z 轴被夹紧到 `>= 0f`**：`state.zTranslation = (state.zTranslation - zDrop).coerceAtLeast(0f)` 导致基础 Z=0 的卡片减完仍是 0，下层卡片反而画在上层卡片前面，无法呈现“向后收纳”的堆叠纵深。

## 修复方案
1. `ShadeNotificationActionsOverlayHost.kt` + `NotificationsShadeOverlay.kt`：`extraBottomPaddingDp` 改为 `0`（使 `stackBounds.bottom` 延伸至 `×` 按钮下方一点点，仅留 `contentPaddingBottom`），并在 `scrollableContent` 末尾增加可滚动 `Spacer`，保证滚到底部时最后一条通知仍可滑到 `×` 按钮上方查看。
2. `NotificationStackScrollLayout.java` + `NotificationShelf.java` + `StackScrollAlgorithm.java`：堆叠开启时，`mRoundedClipPath` 保留顶部裁剪、放开底部至 `getHeight()` 且 `bottomRadius = 0f`；跳过原生 `NotificationShelf` 的 `updateState` / `updateAppearance` 裁剪并将卡片 `clipBottomAmount` 清零。
3. `NotificationStackingHost.kt` + `OplusNotificationStackingExImpl.kt`：SceneContainer 下直接使用 `ambientState.stackCutoff` 作为 `bottomBorderPx`；移除 `zTranslation` 的 `.coerceAtLeast(0f)`，按堆叠深度递减负 Z 值；补充中心缩放枢轴 Y 补偿与双层露底平滑淡出区间。

## 验证结果
- [x] `uv run python .agents/skills/systemui-oppo-ext-architecture/scripts/audit_ext_architecture.py --strict` → `errors=0 warnings=0 infos=0 mirror_files=6875 ext_files=31 strict=True result=PASS`
- [x] `./gradlew :sysui_ext_product:test :SystemUI-core:compileDebugKotlin :app:assembleDebug --no-daemon --console=plain --max-workers=4` → `BUILD SUCCESSFUL`（单元测试全绿，完整调试 APK 打包成功）
- [x] `uv run python tools/check_aconfig_jarjar_references.py --apk app/build/outputs/apk/debug/app-debug.apk` → `RESULT=PASS`（`VIOLATIONS: 0`，`hidden-target definitions in APK: 0`）
