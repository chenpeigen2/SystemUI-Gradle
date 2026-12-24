---
name: systemui-oppo-ext-architecture
description: >-
  Reference guide and reusable framework playbook for iterative SystemUI extension development on
  AOSP 17 QPR2 in this repository (D:\code\SystemUI-Gradle-AOSP17-QPR2). Use when designing, implementing,
  migrating, or reviewing decoupled SystemUI features with the repo's SysUI Ext Framework
  (modules sysui_ext_api, sysui_ext_runtime, sysui_ext_features, sysui_ext_features_impl, sysui_ext_product),
  reactive @Inject *Ex objects exposing StateFlow, @AssistedInject companion extensions, CoreStartable
  @IntoMap integration, StartableFilter SKU gating, FeatureConfig flags, non-mirror ext-src sources,
  CONV markup, or when evaluating/porting OPPO SystemUI (ColorOS/Oplus) architecture while avoiding
  OPPO aging patterns (DependencyEx / sDependency static service locators, parallel full Dagger graphs,
  isOplusLogic() switches, god Ex classes, Any? host containers, instanceof *ExImpl, package laundering).
  Also use when verifying or auditing those extension boundaries with the bundled Python scripts.
---

# SysUI Ext Framework — 架构参考与迭代手册（AOSP 17 QPR2）

本 Skill 是**参考型手册**：仓库内已经存在一套落地并通过测试的可复用扩展框架（SysUI Ext Framework），后续 SystemUI 功能迭代直接基于它演进。
**不要**把本框架理解成重新发明另一套机制，也不要把 OPPO 老化的旧机制搬回来。

## 0. 铁律（先读，违背即返工）

1. **遵守 `AGENTS.md` 与 ADR**：
   - 规则 P：禁止为编译造 Java/Kotlin stub 或 stub 资源；规则 C/B：AOSP 镜像 `src`/`pods`/`res` 与 `Android.bp` 语义保持对齐；
   - ADR 0004：AOSP 源码非豁免改动必须打 `CONV_ADD`/`CONV_MOD`/`CONV_DEL` + `BEGIN`/`END` 块（XML 用三段独立 `<!-- -->` 注释）；Gradle 文件与自写非镜像文件豁免 CONV；
   - 新建非镜像源码文件属于 ADR 0004 决策 5 的“特定路径新文件”，落地前确认路径不与 AOSP 镜像混淆并在 `docs/issues/YYYY-MM-DD-*.md` 记录。
2. **禁用以下机制（写代码与评审时一票否决）**：
   - `DependencyEx`、`createDependencyEx`、`Dependency.sDependency` / `sDependency` 静态服务定位器，或任何换皮版 `get(Class)` 全局查找容器；
   - **平行双份完整 Dagger SystemUI 子图**（复制上百个 `modules` 列表，QPR 升级时必然漂移）；
   - `isOplusLogic()` / `usingSysUiCustom()` 这类“身份布尔开关”导致 AOSP 业务方法体 `if` 双轨；
   - `mExt` 满天飞的方法体织入、`instanceof *ExImpl` / `is *ExImpl` 硬判型、AOSP 类父类倒置为扩展类（如 `NavigationBarView extends OplusBase...`）；
   - 契约里的 `Any? container` / `BaseBinder.setBase(Any?)` 无类型容器，及 `request.container as Xxx` 强转；
   - 把 `*ExImpl` 业务实现放进 `com.android.systemui` 包路径（“包洗白”），或在 AOSP 镜像文件里 `import` 任何 `Impl` 类。
3. **单一 Dagger 组合根**：扩展实现用 `@Inject constructor` 注入它自己的协作者；产品组合 Module（如 `HelloFeatureModule`）负责把 `*Ex` 接口绑到 `*ExImpl`，AOSP/宿主类只 `import` 接口契约。
4. **同一工作区严禁并发跑多个 Gradle 构建**：本机曾出现外部/后台 Gradle 与当前构建同时清理/写入 `SystemUI-core/build`，导致 `javac` 报上百个 Kotlin 类“找不到符号”或 jar 打包时 `.class` 文件消失。构建前确认没有另一个 Gradle/IDE 构建正在写本仓库；超时的后台 Gradle 用 `./gradlew.bat --stop` 清理本版本守护进程（不要误杀其他版本的 IDE 进程）。
5. **Python 一律经 `uv run` 执行**（用户规则）。本机 DLP 透明加密下读取外部 JADX 反编译树（`D:\code\oppo\jadx-output\SystemUI`）时，`read`/`cat`/`git diff` 管道可能看到 `%TSD-Header-###%` 密文；改用 Python `open().read()` 或先验证明文输出的 `rg`，不要把密文误判为“无代码”。

## 1. 已落地模块地图（事实源，以代码为准）

| Gradle 模块 | 根包 / 源码路径 | 角色 | 允许依赖 |
|---|---|---|---|
| `:sysui_ext_api` | `org.aosp.sysui.ext.api` (`sysui_ext_api/`) | 纯契约：`ExtLifecycle` (`AutoCloseable`, `start()`/`close()`)、`FeatureFlag<T>`/`FeatureConfig`、`StartableFilter`/`StartableFilterRules`、`Ordered` | `jsr330` |
| `:sysui_ext_runtime` | `org.aosp.sysui.ext.runtime` (`sysui_ext_runtime/`) | 运行时实现：`ExtLifecycleController`（含 `StateFlow` 状态与 LIFO `onClose` 钩子）、`ExGroup`、`MapFeatureConfig`、`DefaultStartableFilter` | `sysui_ext_api`、coroutines-core |
| `:sysui_ext_features` | `org.aosp.sysui.ext.features.<domain>`（当前 `hello`） | **扩展契约层**：各特性的 `*Ex` 接口（`default` 方法保持原生行为 + `EMPTY` 实例）及端口/Flag 定义 | `sysui_ext_api`、coroutines-core |
| `:sysui_ext_features_impl` | `org.aosp.sysui.ext.features.<domain>.impl` | **扩展实现层**：`*ExImpl`（`@Inject constructor` 注入依赖、订阅 Flow、持状态）、伴随扩展 `@AssistedInject`（如 `PanelGreetingEx`）。**本模块跑 KSP Dagger** 以生成 `_Factory`/`_Factory_Impl` | `features`、`runtime`、`compileOnly(libs.dagger)` + `ksp(libs.dagger.compiler)` |
| `:sysui_ext_product` | `org.aosp.sysui.ext.product` | **产品组合根、宿主参考、单测与可运行冒烟入口**：`HelloFeatureModule`（`@Binds` 绑接口到 Impl、绑 `FeatureConfig`）、`ProductFeatureComponent`、`HelloHost`、`HelloWorldMain.kt` | 上述模块 + Dagger + `ksp(libs.dagger.compiler)` |

AOSP SystemUI 侧的桥接代码位于**非镜像源码根** `SystemUI-application/ext-src/`（已在 `SystemUI-application/build.gradle.kts` 用 `java.directories.add("ext-src")` / `kotlin.directories.add("ext-src")` 挂载）：
- 当前放有 `HelloWorldCoreStartable`（实现真实 AOSP `CoreStartable`）、`HelloExAospBridgeModule`、`HelloAospExtCheckComponent`。
- **刻意未挂入** `ReferenceSysUIComponent` 和 `AndroidManifest.xml`：避免 Hello World 示例在真机启动时运行，也不触碰任何 AOSP 镜像 `.kt/.java` 文件或 XML 资源，镜像 `EXTRA` 为 0。
- `check_source_alignment.py` 只遍历各映射的 `project_src_root`（如 `SystemUI-application/src`），因此 `ext-src/` 内的自写源码不会被算作 `EXTRA`。自写扩展源码**禁止**放进 `SystemUI-*/src` 等镜像目录。

## 2. 四种推荐迭代模式（选型顺序从上到下）

### 模式 A（首选，0 行 AOSP 改动）：纯响应式 `@Inject` `Ex` 订阅 Flow
适用于监听锁屏/通知栏/QS 状态变化后执行副作用、维护自身状态、提供 `StateFlow` 给 Compose/View 观察的功能。
- `*Ex` 接口定义 `val state: StateFlow<...>` + 命令方法 + `default` 原生行为 + `EMPTY`；
- `*ExImpl` 在 `@Inject constructor` 里注入 AOSP Interactor/Repository（或端口接口）与 `CoroutineDispatcher`；在 `start()` 里用 `CoroutineScope(SupervisorJob() + dispatcher)` 启动 `collect`；
- `close()` 通过 `ExtLifecycleController` / `ExGroup` 取消所有协程与监听器；
- 用 `CoreStartable`（`@Inject constructor(private val ex: MyEx) : CoreStartable`，在 `start()` 调 `ex.start()`）驱动启动。

### 模式 B：伴随型每宿主 `*Ex` 对象（替代 OPPO `mExt`/`BaseBinder`/`makeEx()`）
每个宿主实例一个扩展实例（如每个面板、每个 Row）时，**不要**用单例 `Ex` 持有多个 View，也**不要**用 `Any?`：
- 用 Dagger **`@AssistedInject`**（参考 `sysui_ext_features_impl/.../PanelGreetingEx.kt`）：`@Assisted` 只放强类型宿主参数或窄宿主能力接口，其余依赖照常 `@Inject`；
- 宿主侧注入其 `Factory`（例如 `@Inject constructor(private val exFactory: PanelGreetingEx.Factory)`），在宿主创建时 `ex = exFactory.create(hostHandle)` 并 `ex.start()`，在销毁回调（如 `onDetachedFromWindow`/模块 `close`）里 `ex.close()`；
- 注意：含 `@AssistedInject` 的模块**必须自己跑 KSP Dagger**，否则不会生成 `*_Factory_Impl`，下游 `compileJava` 会报找不到符号（这是本仓库实测踩过的坑）。

### 模式 C：AOSP 原生扩展缝（能用就用，连 DI 替换都省掉）
- 通知 pipeline：AOSP 原生可插拔 `NotifFilter` / `NotifPromoter` / `NotifSectioner`（`@IntoSet` multibinding）；
- 接口默认实现切换（如 `VolumeDialog`）：AOSP 原生 `ExtensionController`（`.withPlugin(...).withDefault(...)`，OPPO `OplusVolumeDialogImpl` 最干净的案例）；
- 后台/开机功能：`CoreStartable` `@Binds @IntoMap @ClassKey`，有前置启动顺序时用 `@Provides @IntoMap @Dependencies @ClassKey`（参照 `SystemUI-core/pods/src/api/CoreStartable.kt` KDoc）；自定义集合扩展用 `@IntoSet` + `Ordered` 显式排序，不用类名字典序当业务顺序；
- 外部跨 APK 插件：只用 AOSP 原生 `PluginManager` + `@ProvidesInterface(action=..., version=...)` + `@DependsOn`（本仓库 `:SystemUI-plugin*` 模块已具备）。不要用字符串 `onCall(String, Bundle)` 替代进程内类型安全接口。

### 模式 D（确需触碰 AOSP 业务类时的最小侵入）
当宿主是具体 `final` 类且没有现成接口/Flow/扩展点可挂：
1. 优先**改 DI 装配点的一行**而非业务方法体：在对应 `@Provides` 方法返回处用 `// CONV_MOD BEGIN: ...` 注释原返回行并 `return` 包装后的 Decorator 实例（原代码注释保留）；
2. 若只能构造器/字段挂钩，AOSP 类构造器**最多新增 1 个参数**（`XxxEx` 接口，绝不 import `Impl`），并在 AOSP 方法体里只做**行为型委托**：`if (!ex.onCustomFling(...)) { <AOSP 原逻辑> }`（接口 `default` 返回 `false`，语义是“未接管”，而不是 `isOplusLogic()`）；
3. 所有非豁免改动包在完整 `// CONV_ADD BEGIN: <feature-id>` … `// CONV_ADD END` 内，**每个 BEGIN 必须紧配对应 END**，先跑通 `check_source_alignment.py` 再对账 MODIFIED。
> Dagger 2.59 实测警告：本仓库 `SystemUI-application/build.gradle.kts` 设置了 `dagger.useBindingGraphFix=ENABLED` 和 `strictMultibindingValidation=enabled`。实测父模块绑 `T` + 子模块再绑 `T` 会直接报 `[Dagger/DuplicateBindings]`（不能靠父子组件覆盖绑定）；重复 `@Provides` 也会编译失败。因此本框架坚持单图组合根 + 唯一绑定。

## 3. SKU 差异化与配置（替代 `FeatureOption` 与 `getCustomSystemUIServices` 硬编码）

- 开关值通过 `@Inject` 的 `FeatureConfig` 按 `FeatureFlag<T>` 强类型读取（如 `features.get(HelloFlags.SHOUT)`）；Android 侧 `Settings.Global`/`SystemProperties` 在边界处用 `MapFeatureConfig.fromStringReader { ... }` 转成 `FeatureConfig` 注入，避免 `ExImpl` 到处裸调 `SystemProperties`。
- SKU 差异化启动项用 `DefaultStartableFilter` + `StartableFilterRules` 在调用 `Provider.get()` **之前**过滤 `Map<Class<*>, Provider<T>>`：不在条件集合的始终保留；在条件集合的按 `additionalAllowlist` 或 `featureGates` 放行；被剔除项连 Dagger 实例化都不发生。默认实现按 `Class.getName()` 稳定排序。

## 4. Hello World 验证与审计命令（直接照跑）

先确保没有其他 Gradle 构建正在运行。Python 用 `uv run python`。

```bash
# 1) 纯 JVM 冒烟 main（输出 6 项检查并断言，全过打印 ALL HELLO WORLD CHECKS PASSED）
./gradlew :sysui_ext_product:run --no-daemon

# 2) 纯 JVM 单元测试（12 个用例：Dagger 作用域、Flow 响应式与取消、终态 close、@AssistedInject 隔离、
#    FeatureConfig、StartableFilter 惰性过滤、Ordered 等）
./gradlew :sysui_ext_product:test --no-daemon

# 3) 审计脚本自身单测（当前 18 个用例）
uv run pytest .agents/skills/systemui-oppo-ext-architecture/scripts/test_audit_ext_architecture.py -q

# 4) 架构与 CONV 红线扫描（默认扫描全部镜像 src/pods 根、扩展模块和 ext-src）
uv run python .agents/skills/systemui-oppo-ext-architecture/scripts/audit_ext_architecture.py
uv run python .agents/skills/systemui-oppo-ext-architecture/scripts/audit_ext_architecture.py --strict

# 5) 完整验证 AOSP 侧 KSP Dagger 与 CoreStartable Map（在无其他构建争用时跑）
./gradlew :SystemUI-application:compileDebugJavaWithJavac
uv run python .agents/skills/systemui-oppo-ext-architecture/scripts/verify_aosp_hello_runtime.py
```

`verify_aosp_hello_runtime.py` 不会调用 Gradle（避免并发写 `build/`），它直接加载最近一次 `:SystemUI-application` 编出的 `DaggerHelloAospExtCheckComponent` 字节码，从真实 `Map<Class<?>, Provider<CoreStartable>>` 取出 `HelloWorldCoreStartable` 执行 `start()`/`onBootCompleted()`/`dump()`，验证与 `helloEx()` 共享同一个单例状态并输出 `AOSP_DAGGER_CORESTARTABLE_RUNTIME_OK`。

## 5. 审计规则速查

| Rule | 级别 | 含义 |
|---|---|---|
| `CONV001` / `CONV003` | ERROR | `CONV_*` 未闭合、嵌套、类型不匹配；XML 里使用非 `<!-- -->` 注释写法 |
| `CONV002` | ERROR | AOSP 镜像非 `import` 代码在 CONV 块外引用扩展包（默认含 `org.aosp.sysui.ext`） |
| `EXT001` | ERROR | AOSP 镜像 import `com.oplus*`、import `Impl` 包或直接 `new`/`*.class` 引用 `*ExImpl` |
| `EXT002` | ERROR | `DependencyEx` / `createDependencyEx`（镜像内）、新增 `sDependency`、或新代码中的 `isOplusLogic`/`usingSysUiCustom` |
| `EXT004` | ERROR | Gradle 依赖方向倒置（镜像模块依赖 impl/dagger 模块；接口模块依赖 SystemUI/impl 模块） |
| `EXT005` / `EXT012` | WARN | `*Ex` 接口方法数超过 `max_ex_methods`（默认 25）；契约暴露可变 `var` 字段 |
| `EXT008` / `EXT009` | WARN / ERROR | 契约出现 `: Any` / `: Any?` 无类型字段参数；Impl 内 `.container as` 强转 |
| `EXT011` / `EXT010` | ERROR / WARN | `*ExImpl` 放在 `com.android.systemui.*` 包或镜像目录；实现类后缀命名不规范（`Imp`/`ExImp`） |
| `EXT013` / `EXT007` | WARN | Dagger Module 里连续手工给同一对象赋值大量字段（≥8）；Impl 内裸读 `SystemProperties` |
| `EXT014` / `DAGGER101` | WARN / ERROR | 非镜像 `ext-src` 新增平行完整 SystemUI 子图（`EXT014` 提醒改单图组合根）；仅当显式传 `--product-component` 审计遗留平行图时做 `ReferenceSysUIComponent` Module 差集检查（`DAGGER101`） |

配置文件模板见 `assets/architecture-audit.example.json`（`--config` 传入）。

## 6. 参考资料索引（按需阅读）

- `references/framework-iteration-guide.md`：五个落地模块的 API 细节、代码模板（Flow 扩展、`@AssistedInject`、接入 AOSP `@SysUISingleton` 与 `CoreStartable`、激活补丁、Android Qualifier 协程注入）。
- `references/oppo-architecture-atlas.md`：OPPO SystemUI 解耦机制全景证据（数据、路径行号、正面/反面案例、插件五形态、四梯队耦合画像）以及为什么 `DependencyEx`/平行大图会老化。
- `references/anti-aging-and-qpr-upgrade.md`：“如果 OPPO 今天在 AOSP 17 时代重做解耦框架会怎样”的推演、12 条防老化红线、把旧 OPPO `Ex`/`DependencyEx` 代码或旧 `addon_*` 迁移到新框架的步骤、QPR 升级与 CONV 对账流程。
