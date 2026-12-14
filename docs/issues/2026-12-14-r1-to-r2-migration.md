# AOSP Android 17 r1 到 r2 SystemUI 迁移

## 背景

用户要求将本项目 `master` 中镜像的 AOSP SystemUI 从 `android-17.0.0_r1`
迁移到 `android-17.0.0_r2`，并按 AOSP 分支历史逐笔重放/对账，随后验证
Gradle 构建并修复由新基线引入的问题。本次不 push。

本次冻结的 AOSP 源码仓库为 `/Users/chenpeigen/code/base`：

- r1：`94b4c163b7dfe5ce3607f7bb8456f9573f7de57d`
- r2：`008444ab4b0b846a884dcbe6de97d8d5cd4e7451`
- r1..r2 触及 `packages/SystemUI` 的提交清单：`/tmp/sysui_sync/commits.txt`
- r1..r2 触及 `packages/SystemUI` 的文件变化：6225 files changed，
  `+402869 / -142882`

## 当前起点

迁移前项目状态：

- 分支：`master`
- 工作区：干净
- 当前 HEAD：`091c7899`
- 对 r2 的初始源码对齐：MISSING 923、MISPLACED 0、EXTRA 201、MODIFIED 2093
- 对 r2 的初始资源对齐：MISSING 91、EXTRA 32、MODIFIED 546
- 本机 SysUISdk 仍为旧生成布局，缺少 `optional/sysui-platform-bridge.jar`，
  因此不能作为当前 `master` 的构建基线

## 执行步骤

1. 安装并校验包含 optional bridge 的 SysUISdk r2 发布包，停止 Gradle daemon，
   在 r1 源码状态下验证 `help` 和主模块编译。
2. 修复并运行 r1..r2 SystemUI 历史提交的 blob 统计/预取，确认逐笔数据可用。
3. 按提交清单逐笔将 AOSP 文件变化映射到 Gradle 源码 owner；保留项目已有的
   CONV 标记，先完成文件集对齐，再按 ADR 0004 重标必要的授权改动。
4. 根据 r2 `Android.bp`、manifest、tunable/proto 和 pods 变化修复 Gradle 接线。
   非 SystemUI 依赖缺失时遵守 AGENTS.md 的 jar/AAR 规则，不创建 stub。
5. 运行源码对齐、Python 测试、Debug/Release Gradle 构建；如需设备验证再记录
   实际环境与结果。
6. 更新 `docs/CURRENT_STATE.md` 和 `docs/PLAN.md`，不 push。

## 错误数演变

迁移开始前尚未运行本轮构建。初始对齐数字见“当前起点”；后续每个阶段记录实际
命令、退出码和错误数，不把未运行的验证写成通过。

## 待解决问题

- 需要先确认本机能够安装正确的 SysUISdk r2 包。
- 逐笔重放涉及 7563 个提交，需先解决 partial clone 历史 blob 批量预取。
- r2 新增 `compat`、`tunable`、pods 和 feature flag 接线，具体缺口以对齐和构建
  输出为准。
- 本机没有用于重新生成 AOSP 非 SystemUI jar/AAR 的完整 `out/` 产物；若迁移后
  出现新的非源码依赖缺失，按规则 H 停止并向用户说明。

## 策略变更（2026-12-14）

用户确认改为直接反向适配到 r2：不再等待 partial clone 的历史 blob，也不再执行
逐笔内容重放。改用 AOSP r2 当前 checkout 的最终树作为唯一内容源，按项目现有
owner 映射一次性删除 EXTRA、补齐 MISSING、覆盖 MODIFIED。AOSP 提交 ledger
仍保留在 `/tmp/sysui_sync/` 供历史对账，但不作为本次文件写入来源。

策略变更前的逐笔尝试已清理，没有将其部分结果混入本次快照同步。

## r2 首次 Gradle 编译（2026-12-14）

命令：`./gradlew :SystemUI-core:compileDebugKotlin --console=plain`

- 退出码：1。
- 源码/资源文件集对齐仍为全 0；CONV 标记后的预期差异为 1 个源码文件和
  86 个 `res-product` 文件。
- `SystemUI-res`：`res-product/values/config.xml` 的 product 变体
  `config_enableLargeScreenScreencapture` 与 default 资源在 AGP/AAPT2 中重复，
  需要按 CONV_DEL 标记非 default 变体。
- `SystemUI-animation`：r2 新增源码引用 Compose runtime/snapshot、animationlib
  新资源和 API；当前 Gradle 模块仍缺对应 Compose 依赖/资源闭包。

## 当前 blocker（2026-12-14）

补齐 dimens API、Compose runtime 和 product bool 标记后，资源任务已不再报告
`config.xml` 重复资源。当前 `SystemUI-animation:compileDebugKotlin` 只剩 4 个
r2 aconfig 方法缺失：

- `animationLibraryOverrideDialogBackgroundOpacity()`
- `animationLibrarySharedContainer()`
- `animationLibrarySpringWobble()`
- `animationLibraryStableSpringPivot()`

现有 `libs/systemui-flags.jar` 为 r1 产物，不能通过创建 stub 或手写类解决。当前
本机没有可用于重新生成该 AOSP aconfig jar 的完整 `out/` 产物；需要提供 r2 对应
的 `com_android_systemui_flags_lib.jar`，或提供完整 AOSP `out/` 后运行现有
`tools/package_aconfig_jars.py`。按规则 H，在获得真实 artifact 前停止继续改编译绕过。
