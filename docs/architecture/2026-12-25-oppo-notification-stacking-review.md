# OPPO ColorOS 通知堆叠（Notification Stacking）方案深度 Review

> 源码依据：`chenpeigen2/oppo` 仓库 `jadx-output/SystemUI`（已浅克隆至 `/tmp/oppo-ref` 分析）。
> 目标：把 OPPO 真实的通知底部堆叠 / 锁屏堆叠算法与渲染管线完整挖透，再以本仓库 `sysui_ext_*` 单图解耦框架干净移植（**拒绝搬运** `DependencyEx` / `sDependency` 等老化机制）。

---

## 一、核心分层架构（4 层流水线）

OPPO 的通知堆叠并非简单改几个 XML，而是绕开 AOSP 原生 `NotificationShelf` 图标托盘，在 `StackScrollAlgorithm` 布局阶段与 `NotificationShelf` 渲染阶段插入了一套 **“尺子（Ruler）→ 算法（Algorithm）→ 视觉变换器（Transformer）→ 背景遮罩（Background）”** 四层管线：

```
StackScrollAlgorithm.resetViewStates()
  └─ OplusStackedNotificationExImpl.updateStackedNotification(visibleChildren, ambientState, ...)
       ├─ 1. 清理所有 Row（含组子项）的旧堆叠态 clearNotificationStackedState()
       ├─ 2. 按当前状态二选一尺子 getCurrentStackRuler():
       │     ├─ 锁屏态 → KeyguardNotificationStackedRuler  → StaticStackAlgorithm（静态固定 2 层探头）
       │     └─ 通知栏态 → ShadeNotificationStackedRuler   → DynamicStackAlgorithm（滚动阻尼动态堆叠）
       └─ 3. updateShelfStateForStackedNotification()：把原生 NotificationShelf 隐藏（INVISIBLE）
             并用 shelfPosition(ambientState) 作为底部堆叠边界 bottomBorder

NotificationShelf.updateAppearance()
  └─ OplusShelfExImpl.updateAppearanceJustClipChildren()
       └─ OplusStackedNotificationExImpl.updateAppearanceForStackedNotification()
            └─ NotificationStackedProgressTransformer.apply(view, stackedProgress)
                 └─ StackedProgressSpringAnimator（COUISpringForce: response=0.3f, bounce=0.0f）
                      └─ 驱动两段式遮罩色插值 → NotificationBackgroundView.setStackedNotificationMaskColor(color)
```

---

## 二、通知栏动态堆叠算法（`DynamicStackAlgorithm` — 对应截图底部叠卡效果）

这是用户在通知中心（Shade）里上下滚动时，底部通知（如截图中“直聘”及其下方 2 张卡片）逐渐缩小、叠压、变暗、淡出的核心数学模型：

### 2.1 精确资源参数（源自 `DynamicStackDimensCache.java` + `res/values/dimens.xml`）

| 参数名 | OPPO 实测值 | 作用 |
|---|---|---|
| `stacked_notification_min_window_height` | `480dp` | 屏幕高度大于 480dp 才开启堆叠（横屏小窗自动关闭） |
| `notification_divider_height` | `8dp` | 卡片间标准间距 |
| `stacked_notification_shade_notification_translation_damping_height` | `40dp` | **位移阻尼区高度**：卡片底边进入 `bottomBorder - 40dp` 后开始减速堆叠 |
| `stacked_notification_shade_notification_scale_damping_base_height` | `30dp` | **缩放阻尼区基高**：卡片底边进入 `bottomBorder - 30dp` 后开始缩放 |
| `stacked_notification_fade_out_range` | `12dp` | 堆叠最底层的淡出过渡区间 |
| `stacked_notification_shade_large_notification` | `134dp` | 大通知判定阈值（如展开的 BigText / BigPicture） |
| `stacked_notification_shade_large_notification_limited_height` | `98dp` | 大通知参与堆叠时的折算高度上限（防止超高卡片撑爆底部堆叠区） |

### 2.2 精确数学公式（源自 `DynamicStackAlgorithm.java`）

设某张卡片的布局顶部为 `y`，参与堆叠的卡片高度为 `h = stackViewHeight(viewState)`（Shade 中若 `height > 134dp` 则截断为 `98dp`），底部堆叠线为 `bottomBorder`（即 `shelfPosition`）：

1. **位移阻尼公式（`computeDampedTranslationY`）**：
   - 触发阈值：`dampingStartY = bottomBorder - (40dp + h)`（若为重启堆叠项 `z=true` 则为 `bottomBorder - h`）
   - 若 `y <= dampingStartY`：原位不动，返回 `y`
   - 若 `y > dampingStartY`：
     $$t_y = \text{clamp}\!\left(\frac{y - \text{dampingStartY}}{40\text{dp} + h},\; 0,\; 1\right)$$
     $$y_{\text{damped}} = \text{lerp}(\text{dampingStartY},\; \text{bottomBorder} - h,\; t_y)$$
   - 效果：卡片滑入底部 40dp 区域后速度平滑衰减，自然停靠贴合 `bottomBorder - h`，形成层层叠压！

2. **缩放阻尼公式（`computeDampedStackLayout`）**：
   - 触发阈值：`scaleStartY = bottomBorder - (30dp + h)`
   - 若 `y <= scaleStartY`：`scaleFraction = 0`，`scale = 1.0f`
   - 若 `y > scaleStartY`：
     $$t_s = \text{clamp}\!\left(\frac{y - \text{scaleStartY}}{(30\text{dp} + h) \times 1.5},\; 0,\; 1\right)$$
     $$\text{scale} = \text{lerp}(1.0\text{f},\; 0.8\text{f},\; t_s)$$
     （锁屏态起始缩放为 `0.95f → 0.8f`）
   - 通过 `NotificationStackedRuler.requestStackedScale(viewState, scale)` 应用缩放，使底层卡片从 `1.0 → 0.8` 渐进收窄，露出经典的“卡牌纵深”轮廓！

3. **堆叠遮蔽进度（`updateStackedProgress`）**：
   - 计算当前卡片被前一张卡片遮盖的比例 `stackedProgress ∈ [0f, 1f]`：
     $$\text{progress} = \text{clamp}\!\left(\frac{\text{prevBottom} - y_{\text{curr}}}{\text{effectiveHeight}},\; 0,\; 1\right)$$
   - 存入 `ExpandableViewState`（组通知同步传播给所有子项 `updateStackedStateForChildren`）。

4. **大通知 / 展开组 / SectionHeader 重启堆叠规则（`shouldRestartStack`）**：
   - 遇到最后一项、大通知（`height > 134dp`）、`SectionHeaderView` 或已展开的组通知时，重置阻尼基准，避免大卡片和普通卡片错位穿模。

---

## 三、锁屏静态堆叠算法（`StaticStackAlgorithm`）

锁屏态（无需滚动时）最多展示顶部完整卡片 + 下方 **2 张静态探头叠卡**（超过 2 张则 `hidden = true`）：

- **资源参数**：
  - `first_keyguard_notification_visible_height = 29dp`（第 1 张叠卡露出的底边高度）
  - `second_keyguard_notification_visible_height = 26dp`（第 2 张叠卡露出的底边高度）
- **缩放与遮罩**：
  - 第 1 张叠卡：`scale = 0.90f`，`stackedProgress = 0.5f`，露出 `29dp`
  - 第 2 张叠卡：`scale = 0.80f`，`stackedProgress = 1.0f`，露出 `26dp`
  - 居中对齐公式：`y = bottomEdge - scaledH - (h - scaledH) * 0.5f`（因为 View 默认以中心点缩放，需补偿 `(h - scaledH) / 2` 使底边精确对齐 `bottomEdge`）。

---

## 四、遮罩渐变与弹簧动画（`NotificationStackedProgressTransformer`）

OPPO 叠在下面的卡片不仅会缩小，还会**按遮蔽进度平滑压暗/提亮**以拉开前后层次：

- **遮罩色（源自 `res/values/colors.xml` & `values-night/colors.xml`）**：
  - 浅色模式：`half = #0A000000`（`progress = 0.5`），`full = #14000000`（`progress = 1.0`）
  - 深色模式：`half = #0AFFFFFF`（`progress = 0.5`），`full = #14FFFFFF`（`progress = 1.0`）
- **两段式插值曲线**：
  - `progress ∈ [0.0, 0.5]`：使用 `PathInterpolator(0f, 1f, 0.5f, 1f)` 快速进入半遮罩色 `0 → half`
  - `progress ∈ (0.5, 1.0]`：线性过渡 `half → full`
- **物理弹簧驱动（`StackedProgressSpringAnimator`）**：
  - 使用 `SpringForce(response = 0.3f, bounce = 0.0f)`（临界阻尼，无回弹过冲）平滑驱动 `stackedProgress`，通过 `NotificationBackgroundView.setStackedNotificationMaskColor(color)` 叠加绘制在卡片表面。

---

## 五、本仓库移植方案（严格遵循 `sysui_ext_*` 单图解耦，不搬 OPPO 老化坑）

### 需要剔除的 OPPO 老化模式
- ❌ 不搬 `DependencyEx.sDependency.getDependency(...)` 静态服务定位器；
- ❌ 不搬 `OplusExpandableViewStateEx` 全量代理包装与平行 Dagger 子图；
- ❌ 不搬 `OplusCustomRow`（流体云/泛在服务专属逻辑）。

### 干净落地到 `sysui_ext_*` 的模块设计
1. **契约层**（`:sysui_ext_features`）：新增 `NotificationStackingEx` 接口 + `NotificationStackingSpec`（含全部 OPPO 实测参数：480dp / 40dp / 30dp / 12dp / 134dp / 98dp / 0.8f / 29dp / 26dp / 遮罩色）+ 纯函数计算结果 `StackedCardTransform(yTranslation, scale, alpha, stackedProgress, maskColor, hidden)`。
2. **实现层**（`:sysui_ext_features_impl`）：`OplusNotificationStackingExImpl`（`@Inject constructor()`），纯 JVM 实现 OPPO `DynamicStackAlgorithm` + `StaticStackAlgorithm` + 两段式遮罩色插值（100% 可跑纯 JVM 单元测试！）。
3. **非镜像宿主**（`SystemUI-core/ext-src`）：`NotificationStackingHost.kt`，在 `StackScrollAlgorithm` 中遍历 `visibleChildren` 应用位移阻尼、缩放、透明度和遮罩色，并隐藏原生 `NotificationShelf`。
4. **AOSP 最小 Hook**（全量 `CONV_ADD`）：
   - `StackScrollAlgorithm.java`：`resetViewStates()` 末尾 1 行委托 `mStackingHost.applyStackedLayout(...)`；
   - `NotificationShelf.java`：堆叠开启时隐藏原生图标托盘（`INVISIBLE`）；
   - `NotificationBackgroundView.java` + `NotificationCardSurfaceHost.kt`：叠加绘制 `stackedNotificationMaskColor` 遮罩层。
