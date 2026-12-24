# 防架构老化与 AOSP 升级手册（含“OPPO 若今天重做会怎样”推演）

## 1. 核心推演：如果 OPPO 今天在 AOSP 17 上重做解耦框架，会是什么样？

OPPO 现有框架的成型年代早于 Compose、Scene、pods 和协程 Flow 在 SystemUI 的全面普及。它当年用 `mExt` 织入 + `DependencyEx` 静态查找 + 平行 `OplusReferenceGlobalRootComponent` 大图解决的是“当时 AOSP 扩展缝不够多、View 又不受 Dagger 管”的现实问题。但延续到 AOSP 17，它自己成了老化源。

如果 OPPO 的架构团队今天基于 AOSP 17 重做这套框架，理性选择会是：

| 2018-2024 老 OPPO 机制 | 为什么会老化 | OPPO 若今天升级（也是本仓库已落地的方向） |
|---|---|---|
| `DependencyEx.sDependency.getDependency(Class)` / `Dependency.sDependency` 静态 Map | 隐藏依赖、无编译期 key 校验、全局可变静态、scope 外存活、单测改静态；OPPO 还混了手工 `new` 与 Dagger `Lazy` 造成影子单例 | **彻底废弃**。依赖全部通过 `@Inject constructor` 进入扩展对象；扩展需要什么 AOSP 服务自己声明，宿主构造器不背锅 |
| 平行完整 `OplusReferenceGlobalRootComponent` / `OplusReferenceSysUIComponent`（复制全部 Module） | 两套 Dagger 图（178 vs 225 Startables）都进 APK；每加一个构造器参数两边都要配；QPR 改 Module 列表两边手工对账；`ModuleEx` 桩只为让另一张图编译过 | **单一 Dagger 组合根**。在 AOSP 17 原生 `SysUIComponent`/`pods` 体系上只加一个聚焦的产品 `@Module`（1 行 CONV 条目），或独立子组件仅装该领域模块；AOSP `Reference` 模块列表永远跟随上游，不复制 |
| `*Ex` 放普通 class 桩基类（185/260 个），返回假值（如 `return cls`） | 桩与实现语义割裂（`OplusUtilsEx` 桩 `useMediaResumption=true` 而 Impl 返回 `false`），非 OPPO 变体静默走错分支 | Kotlin **`interface` + default 方法**表达原生中性默认行为 + `EMPTY` 实例；新增 default 方法向后兼容已有实现类，不需要改老实现 |
| 在 AOSP 方法体织入几十处 `mExt.xxx()`、`if (isOplusLogic())` | AOSP 升级改动 `apply()`/手势/动画内部顺序时，每处 Hook 都要人工判断上下文等价；早退 Hook 会跳过上游安全/稳定性补丁 | **订阅 AOSP 的 `StateFlow`/Interactor/公开回调**：扩展在自己的 `CoroutineScope` 里 `collect`，不在 AOSP 方法体里织入；只有无状态可观测 seam 时才挂一行事件通知 |
| `mExt` 无界变胖 + `OplusKeyguardDependencyEx`（2,249 行）/`OplusQuickSettingsEx`（14 个子 Ex）聚合 | 任何小需求都往同一总 Ex 加方法，接口成为合并冲突磁铁，改一个方法重编上千类 | **按宿主域切分小而内聚的接口**（一个 `XxxEx` 只服务一个领域/宿主，建议方法数 ≤ 25）；跨域协作通过注入另一个 `Ex` 接口或共享状态流完成，不建万能门面 |
| `BaseBinder.setBase(Any?)` / `makeEx()` / `instanceof Impl` | `Any?` 失去编译期类型检查，强转错误只在运行期炸；`instanceof` 破坏替换多态 | **`@AssistedInject` + `@Assisted` 强类型参数 + `@AssistedFactory`**：Dagger 构造其余依赖，类型系统全程保护，宿主只管实例的 `start()`/`close()` |
| `FeatureOption`（5,645 行静态类）+ `SystemProperties` 散落读取 | 所有团队往同一个类加静态方法；进程级缓存与测试覆盖困难；硬件特性判断与业务逻辑纠缠 | 强类型 `FeatureFlag<T>` + Dagger 注入的 `FeatureConfig`（运行时灰度用 AOSP `Flags`/`FeatureFlags`）；SKU 编译期差异用产品 Gradle 模块/配置，不往 AOSP 类里塞硬件 `if` |
| 270 个 XML 把标签换成 `<com.oplus...>` + Dagger `requireViewById` 强转 | AOSP 17 正在向 Compose/Scene 迁移（`NotificationsShadeOverlay`、`OverlayPanel` 等），大量传统 XML 层级本身在退场或改结构 | **Compose 组合包装器与插槽**：用 `@Composable (content: @Composable () -> Unit) -> Unit` 包裹内容或提供 Modifier/状态装饰，不改 AOSP 布局文件；经典 View 仅在受控边界通过自定义属性/渲染装饰叠加 |
| `onCall(String, Bundle)` 字符串命令总线（`KeyguardStyleService` 等） | 跨 ClassLoader/跨进程设计时用来规避接口身份问题很聪明，但字符串和 Bundle key 无编译期契约，命令膨胀后无法重构追踪 | **进程内一律用 Kotlin 接口与数据类**；只有真正跨进程/跨 APK 边界才用版本化 AIDL 或 AOSP `Plugin` SPI（`@ProvidesInterface(version=...)` + `@DependsOn`），若必须 Bundle 传输也要用生成的 schema 常量封装在边界适配器内 |

一句话总结演进方向：**保留“业务扩展逻辑住在扩展自己的对象里（有状态、有生命周期、有完整 DI）”这一 OPPO 最正确的灵魂；把承载它的手段从“静态查找 + 类体织入 + 平行大图 + XML 换类”升级为“构造器注入 + Flow 订阅 + 单图组合根 + AOSP 原生扩展点 + Compose 组合”。**

## 2. 十二条防老化红线（对应可执行门禁）

| # | 红线 | 本框架正确写法 | 审计规则 |
|---|---|---|---|
| R1 | 禁任何静态服务定位器（`DependencyEx`、`sDependency`、静态 `Map<Class, ...>` 查找） | `@Inject constructor` 参数/字段注入 | `EXT002` |
| R2 | 禁平行完整 Dagger SystemUI 图与 `ModuleEx` 桩 Module 复制 | 单图组合根安装产品模块（1 行模块条目）；纯 JVM 独立测试组件只装本特性小模块 | `EXT014`（及显式 `--product-component` 遗留图差集 `DAGGER101`） |
| R3 | 禁身份布尔开关 `isOplusLogic` / `usingSysUiCustom` | 行为返回值（`handled`/`Boolean` 是否消费）或接口 `default` 原生行为 | `EXT002` |
| R4 | AOSP 镜像代码不 `import` `Impl`、`com.oplus`，不直接 `new *ExImpl` | 只依赖 `features` 接口模块；实现绑定只出现在组合 Module | `EXT001`、`EXT004` |
| R5 | 禁 `Any?` 容器与 `instanceof`/`is *ExImpl` | 值类型数据类字段；窄 Host 接口；`@Assisted` 强类型参数；用接口能力查询替代判型 | `EXT008`、`EXT009` |
| R6 | 扩展契约保持小而内聚，不建万能聚合 `Dependency`/`Manager` Ex | 单域 `*Ex` 建议 ≤ 25 方法；超了按职责拆 `XxxAnimEx`/`XxxGestureEx` 等 | `EXT005` |
| R7 | 契约只暴露只读属性与方法，不暴露可变 `var` 字段 | 私有可变状态藏在 `Impl` 内部，对外暴露 `StateFlow` | `EXT012` |
| R8 | 有生命周期就有释放，终态关闭后不可复活、不再收事件 | `ExtLifecycle` (`AutoCloseable`) + `ExtLifecycleController.onClose` + `ExGroup`；测试断言关闭后 `Flow` 不再更新 | 单测模板覆盖 |
| R9 | `*ExImpl` 不进 `com.android.systemui.*` 包，不进镜像 `src/` 目录 | 包名 `org.aosp.sysui.ext.features.<domain>.impl`（或团队独立前缀），模块目录独立于镜像；AOSP 桥接代码放 `ext-src` 或获批独立目录 | `EXT011`、镜像 `EXTRA` 检查 |
| R10 | 非豁免 AOSP 改动全部有完整配对的 CONV 块，且 import 豁免规则一致使用 | `// CONV_ADD BEGIN: <tag>` … `// CONV_ADD END`；XML 三段 `<!-- -->`；先对齐干净再动标记 | `CONV001`、`CONV002`、`CONV003` |
| R11 | 不在 Dagger Module 里连续手工给 `Impl` 塞几十个 public 字段 | `Impl` 用 `@Inject constructor` 声明自己的依赖 | `EXT013`（≥8 字段同对象赋值告警） |
| R12 | 不把裸 `SystemProperties`/`Settings` 字符串读取散布在 `ExImpl` 各处 | 通过 `FeatureConfig`/`FeatureFlag` 注入读取，Android 属性读取集中在桥接适配器 | `EXT007` |

## 3. 迁移指南

### 3.1 把一段 OPPO 代码迁到本框架
假设从 OPPO 反编译或旧分支移植 `Foo` 功能：

1. **去掉 `DependencyEx` 查找**：全局搜 `DependencyEx.sDependency.getDependency(X.class)` / `createNewInstance(Y.class)`，把返回值对应的真实类型改成 `FooExImpl` 的 `@Inject constructor` 参数。如果参数超过 15 个且横跨多个领域，先拆成两三个子组件/协作者对象，再让 `FooExImpl` 注入它们。
2. **去掉 `OplusKeyguardDependencyEx` 这类聚合门面**：原代码里 `keyguardDepEx.getAController()`、`keyguardDepEx.getBController()` 逐项改成构造器直接注入 `AController`、`BController`（Dagger 自动传，宿主不知道它们）。
3. **接口化与中性默认**：把 `class FooEx` 里的 public 可变字段删掉；把方法收敛成 `interface FooEx`（保留 ≤25 个真正属于该宿主域的方法），每个方法给“与 AOSP 原逻辑一致”的 default 实现，并补 `companion object { @JvmField val EMPTY: FooEx = object : FooEx {} }`。
4. **消灭 `isOplusLogic()` 与早退**：
   - 原 AOSP 代码 `if (ex.isOplusLogic()) { 写死的 OPPO 分支 } else { AOSP 原代码 }` → 把 OPPO 分支整体搬进 `FooExImpl`，接口方法返回结果对象（含 `handled`），AOSP 侧写成 `val r = ex.handleSomething(...); if (!r.handled) { <AOSP 原代码> }`；
   - 原 AOSP 早退 `if (ex.isSpecial()) return` → 检查 AOSP 被跳过的部分是否有日志、状态记账、释放资源、安全校验；把这类必须保留的副作用留在 AOSP 原路径，或用 Flow 订阅异步处理而不是跳过同步主流程。
5. **换伴生 `BaseBinder`**：如果 `FooEx` 是每个 View/Entry 一个的伴生对象，改成 `@AssistedInject class FooExImpl @Assisted constructor(...) @Inject constructor(...)`，用 `@AssistedFactory` 创建，宿主销毁时 `close()`。
6. **换 `FeatureOption`**：把 `FeatureOption.isXxx()` 换成注入的 `FeatureConfig.get(XxxFlags.FOO)`，把键名与默认值声明在 `features` 模块的 `XxxFlags` 对象里。
7. **换布局**：不要直接复制 OPPO 改过的 `SystemUI-res` XML。优先用 Compose 包裹器/Modifier 或运行时组合；若确需 XML 资源，必须先征得用户同意，遵守规则 R 与 ADR 0004（镜像 res 1:1，改动打 `CONV_MOD`/`CONV_ADD` 并记录 issue）。

### 3.2 旧 `addon_*`（`addon_interface`/`addon_impl`/`addon_dagger`）与旧 `shade-layout-addon` WIP 的关系
本仓库在用户新框架落地时，工作区里已存在未提交的 `addon_*` 纯策略 DTO + `Optional` + `Any? container` 方案及其 `shade-layout-addon` CONV 插桩。
- **本次交付没有删除或改写那些文件**（避免破坏他人/进行中的工作），只在 `SystemUI-application` 通过 `ext-src` 挂载了独立非镜像扩展源码和 JVM 框架模块，互不干扰；
- 审计脚本已对它们如实报出：
  1. `SystemUI-core/src/com/android/systemui/shade/NotificationsQSContainerController.kt:88` 的 `// CONV_ADD BEGIN: shade-layout-addon` 后**缺少配对的 `CONV_ADD END`**（`:89` 声明后紧接 `:90` 闭合构造器），导致后续 `:328`、`:343` 被报嵌套 CONV；
  2. `ShadeLayoutAddon.kt:68`、`ShadeNotificationActionsAddon.kt:53` 的 `container: Any?` 无类型逃生舱（`EXT008` WARN）。
- 后续若要把旧 `ShadeLayoutAddon` 需求并入新框架，建议按“伴随/响应式 `Ex`”改造：用 `ShadeEx` 接口承载布局与清除按钮相关行为（`default` 返回保持 AOSP 原布局），在 `ShadeExImpl` 内用纯函数计算规格（可保留现有那套 `kotlin.test` 纯策略矩阵测试作为内部纯函数测试，但**外层契约不再是只返回 Spec 的被动计算器**），宿主侧通过单一绑定或 DI 装饰点接入，去掉 `Optional.map{...}.orElse` 散布和 `Any? container`。

## 4. AOSP QPR / 大版本升级操作纪律

1. **严守 ADR 0004 顺序铁律**：先同步 AOSP 源码/资源使 `check_source_alignment.py --strict` 的 `MISSING/MISPLACED/EXTRA` 与 `RES-*` 全为 0，再检查 CONV 块，绝不在文件漏/多/错位时打 CONV。
2. **对账 MODIFIED 与 CONV**：
   - 运行审计脚本 `uv run python .agents/skills/systemui-oppo-ext-architecture/scripts/audit_ext_architecture.py --strict`（先把新架构违规清零；历史 WIP 若已修复则应全绿）；
   - 对照 `check_source_alignment.py` 输出的 MODIFIED 清单与 issue 文档里的 CONV 台账，确认每个字节变化都有对应授权标记；
   - 特别核查**行为型 Hook 的上下文控制流**而非只确认 `CONV` 行还在：上游若在 `ex` 调用点之后新增了清理/安全判断，不能因为我们早退而漏执行。
3. **本框架不需对账的 Dagger 大头**：由于扩展契约走构造器注入/Flow，默认不需要改 `SysUIComponent.java`、`GlobalRootComponent.java`、`SystemUIInitializer.java`、`SystemUIApplicationImpl.java`。唯一常碰的 AOSP Dagger 文件是组合根模块列表里那一行 `MyFeatureModule.class`（检查上游是否改动了它所在的 `ReferenceSysUIComponent` 模块列表本身即可，不需要维护一份 200 行的平行清单）。
4. **串行构建验证（重要）**：
   - 升级期间关闭 Android Studio 自动构建/其他 Gradle 终端，确保同一时刻只有一个 Gradle 在写本仓库 `build/`；
   - 依次运行（Linux/CI 用项目惯用命令，Windows 本机可用绝对路径 `gradlew.bat`）：
     ```bash
     uv run python tools/check_source_alignment.py --strict --summary --aosp-root <AOSP_ROOT>
     ./gradlew :sysui_ext_product:test :sysui_ext_product:run --no-daemon
     uv run pytest .agents/skills/systemui-oppo-ext-architecture/scripts/test_audit_ext_architecture.py -q
     ./gradlew :SystemUI-application:compileDebugJavaWithJavac :app:assembleDebug --no-daemon
     uv run python .agents/skills/systemui-oppo-ext-architecture/scripts/verify_aosp_hello_runtime.py
     uv run python tools/check_aconfig_jarjar_references.py --apk app/build/outputs/apk/debug/app-debug.apk
     ```
   - `tools/` 下不要新增未经登记的脚本（避免 `tools-scripts-inventory-audit` 漂移）；审计/验证脚本统一放在本 Skill 的 `scripts/` 下，纯 Python 标准库实现。
5. **真机/模拟器验证边界**：只有代码编译与 JVM 验证不等于运行验证。未在设备上验证时在 issue 与主文档里明确写“未运行设备验证”；需要验证时遵守项目当前设备边界（只操作指定测试设备，不动他人的实体平板）。
