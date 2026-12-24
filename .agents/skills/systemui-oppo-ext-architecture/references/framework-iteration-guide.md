# SysUI Ext Framework 参考与迭代指南

> 事实源以仓库代码为准。本指南对应模块：`:sysui_ext_api`、`:sysui_ext_runtime`、`:sysui_ext_features`、`:sysui_ext_features_impl`、`:sysui_ext_product`，以及非镜像 `SystemUI-application/ext-src/`。

## 1. 框架 API 速查

### `ExtLifecycle`（`sysui_ext_api/.../ExtLifecycle.kt`）
- `interface ExtLifecycle : AutoCloseable`：`fun start()`、`override fun close()`（均为 Kotlin default 方法）。
- 状态模型：`INITIALIZED -> STARTED -> CLOSED`（由 `ExtLifecycleController` 实现）。`CLOSED` 是终态，**不允许重启**（防止僵尸扩展复用泄漏状态）；`close()` 幂等。
- 为什么简单：`CoreStartable` 进程级对象通常只调 `start()`；面板/插件/窗口级扩展在宿主销毁或插件 `onDestroy` 时调 `close()`。

### `ExtLifecycleController`（`sysui_ext_runtime/.../ExtLifecycleController.kt`）
- 属性：`val state: StateFlow<ExState>`（`INITIALIZED`/`STARTED`/`CLOSED`）、`val currentState: ExState`。
- 方法：`start()`、`close()`、`onClose(action: () -> Unit)`（按注册逆序 LIFO 执行；若已关闭立即执行）、`checkActive()`（非 `STARTED` 时抛 `IllegalStateException`）。
- 用法：组合持有 `private val lifecycle = ExtLifecycleController()`，在类中 `override fun start() = lifecycle.start()` / `override fun close() = lifecycle.close()`，并用 `lifecycle.onClose { ... }` 注册资源释放动作。

### `ExGroup`（`sysui_ext_runtime/.../ExGroup.kt`）
- 复合 `AutoCloseable` 容器：`add(AutoCloseable)`、`add(() -> Unit)`、`start()`（正序启动其中的 `ExtLifecycle`）、`close()`（逆序关闭全部，单个抛异常不影响其余清理，整体幂等）。
- 适合在一个 `*ExImpl` 里集中管理多个子扩展、Flow 订阅 Job 和监听器注销句柄。

### `FeatureFlag<T>` / `FeatureConfig` / `MapFeatureConfig`
- `FeatureFlag.boolean(name, default)`、`FeatureFlag.string(name, default)`、`FeatureFlag.int(name, default)`：内部持有 `type: Class<T>`，读取用 `type.cast(raw)`，**零未检查强转、零 `@Suppress`**。
- `FeatureConfig.get(flag)`：接口方法。`MapFeatureConfig(mapOf(...))` 是不可变 Map 实现；`MapFeatureConfig.fromStringReader { key -> ... }` 可把 Android `SystemProperties`/`Settings.Global` 字符串源在边界处适配成类型化读取（boolean 兼容 `"true"`/`"1"`）。
- `FeatureConfig` 通过 Dagger 注入，**没有静态全局变量**。

### `StartableFilter` / `DefaultStartableFilter` / `StartableFilterRules`
- `rules` 三要素：`conditionalStartables: Set<Class<*>>`（默认排除的 SKU 项）、`additionalAllowlist: Set<Class<*>>`（无条件放行覆盖）、`featureGates: Map<Class<*>, FeatureFlag<Boolean>>`。
- `filter(startables: Map<Class<*>, Provider<T>>, features: FeatureConfig): Map<Class<*>, Provider<T>>`：
  - 非条件项直接保留；条件项看 allowlist 或 gate；其余剔除；
  - 用 `TreeMap` 按 `Class.getName()` 排序；
  - **不调用被剔除项的 `Provider.get()`**（实测 `Provider` 构造计数为 0），保留 OPPO `getCustomSystemUIServices` 最有价值的“惰性裁剪、连依赖子图都不实例化”能力，但去掉了 `FeatureOption.isOplusAlertSlider()` 硬编码。

### `Ordered`
- `val order: Int`；配套 `Ordered.FIRST`/`DEFAULT`/`LAST` 与 `Ordered.sort(items)`。用于 `@IntoSet` 多实现的确定性业务排序，不把类名字典序当业务语义。

## 2. 关键代码范式（可直接复用）

### 2.1 契约（放 `sysui_ext_features` 的 domain 包，如 `...features.shade.ShadeStateEx.kt`）
```kotlin
package org.aosp.sysui.ext.features.shade

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.aosp.sysui.ext.api.ExtLifecycle

interface ShadeStateEx : ExtLifecycle {
    val summary: StateFlow<String>
    fun onPanelAction(action: String) {}

    companion object {
        @JvmField
        val EMPTY: ShadeStateEx = object : ShadeStateEx {
            override val summary: StateFlow<String> = MutableStateFlow("").asStateFlow()
        }
    }
}
```
规范：
- 接口只声明方法和只读 `val` 属性，不出现 `var` 可变字段；
- 默认方法返回原生行为；若方法用于“接管判断”，用**行为返回值**（例如 `GreetingResult(handled=false)` 或 `Boolean = false` 表示未处理，宿主继续走原生代码），**绝不**叫 `isOplusLogic()`；
- 宿主上下文不要塞 `Any?`。若纯 Flow 模式，宿主甚至不需要把对象传给扩展——扩展直接注入 AOSP 的 Interactor/StateFlow。

### 2.2 纯响应式实现（放 `sysui_ext_features_impl` 的 `...impl` 包）
```kotlin
package org.aosp.sysui.ext.features.shade.impl

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import org.aosp.sysui.ext.features.shade.ShadeStateEx
import org.aosp.sysui.ext.runtime.ExGroup
import org.aosp.sysui.ext.runtime.ExtLifecycleController
import javax.inject.Inject

class ShadeStateExImpl @Inject constructor(
    // 构造器注入 Dagger 已有的上游状态流/Interactor（示意端口，实际替换为真实 AOSP 类型或窄端口接口）
    private val upstreamExpanded: StateFlow<Boolean>,
    private val ioDispatcher: CoroutineDispatcher,
) : ShadeStateEx {
    private val lifecycle = ExtLifecycleController()
    private val group = ExGroup()
    private var scope: CoroutineScope? = null

    override val summary: StateFlow<String>
        get() = internalSummary ?: throw IllegalStateException("ShadeStateExImpl not started")

    private var internalSummary: StateFlow<String>? = null

    override fun start() {
        if (lifecycle.currentState.name == "STARTED") return
        lifecycle.start()
        val s = CoroutineScope(SupervisorJob() + ioDispatcher)
        scope = s
        group.add { s.cancel() }
        lifecycle.onClose { group.close() }
        internalSummary = upstreamExpanded.map { "expanded=$it" }
            .stateIn(s, SharingStarted.Eagerly, "expanded=false")
    }

    override fun close() {
        lifecycle.close()
        internalSummary = null
    }
}
```
> 注：本仓库示例 `HelloExImpl` 更简洁（`greeting` 在属性初始化器创建 `MutableStateFlow`，`start()` 里 `scope.launch { upstream.commands.collect { ... } }`），推荐照 `HelloExImpl.kt` 的写法。

### 2.3 绑定到单一 Dagger 组合根（放组合模块，AOSP 代码绝不 import 此处）
纯 JVM/非 AOSP 组合根参考 `sysui_ext_product/.../HelloFeatureModule.kt`；在 AOSP `SystemUI-application` 的 `ext-src` 中，作用域注解要用组件对应的 `@SysUISingleton`（参考 `SystemUI-application/ext-src/org/aosp/sysui/ext/bridge/HelloExAospBridgeModule.kt`）：
```kotlin
@Module
object ShadeExtModule {
    @Provides
    @SysUISingleton
    fun provideShadeStateEx(impl: ShadeStateExImpl): ShadeStateEx = impl
}
```
- `@AssistedInject` 伴随类（如 `PanelGreetingEx`）在类上用 `@AssistedInject constructor`，工厂接口标 `@AssistedFactory`；它所在的模块必须配 `id("com.google.devtools.ksp")` 和 `ksp(libs.dagger.compiler)`（本仓库 `sysui_ext_features_impl` 已配好）。

### 2.4 接入 AOSP `CoreStartable`（两种级别）

**验证级（当前已落地，不影响真机启动）**：
`ext-src` 中的 `HelloAospExtCheckComponent` 是独立 `@SysUISingleton` 组件，`startables(): Map<Class<*>, Provider<CoreStartable>>` 已证明 `@IntoMap @ClassKey` 能把 `CoreStartable` 正确装进与 AOSP `SysUIComponent.getStartables()` 同类型的 Map。

**生产级激活（需要用户确认后落地）**：
1. 在 `ReferenceSysUIComponent.java` 的 `@Subcomponent(modules = { ... })` 里加**一行**产品模块（带 CONV 块）：
   ```java
   // CONV_ADD BEGIN: <feature>-module
   org.aosp.sysui.ext.bridge.MyFeatureAospModule.class,
   // CONV_ADD END: <feature>-module
   ```
   （若把模块 import 写在文件头，`import` 按 ADR 0004 决策 4 豁免 CONV；包在 CONV 内也可，与仓库现有习惯一致。）
   或不用单独文件，把模块类放在 `SystemUI-application/ext-src/...` 并在 `build.gradle.kts` `dependencies` 中确保依赖模块为 `implementation`。
2. 模块中把 `CoreStartable` 绑入 Map（参照 `CoreStartable.kt` KDoc）：
   ```kotlin
   @Provides
   @IntoMap
   @ClassKey(MyFeatureCoreStartable::class)
   fun bindMyStartable(s: MyFeatureCoreStartable): CoreStartable = s
   ```
   若 `MyFeatureCoreStartable` 必须在 `CentralSurfaces`/`WMShell` 之后启动，再加：
   ```kotlin
   @Provides @IntoMap @Dependencies
   @ClassKey(MyFeatureCoreStartable::class)
   fun bindDeps(): Set<Class<out CoreStartable>> = setOf(CentralSurfaces::class.java)
   ```
3. `MyFeatureCoreStartable` 构造器 `@Inject` 注入 `MyFeatureEx`，`override fun start() = ex.start()`。
4. **禁止**为了这个机制去改 `SystemUIApplicationImpl.java`、`SystemUIInitializer.java`、`SysUIComponent.java` 加 `DependencyEx` 或 `createDependencyEx`。

### 2.5 在 AOSP `ExImpl` 中注入 AOSP 现成的协程对象
本仓库 `SystemUI-core/src/com/android/systemui/util/kotlin/SysUICoroutinesModule.kt` 提供的真实类型与 Qualifier：
- `@Background CoroutineContext`、`@Background CoroutineDispatcher`（`com.android.systemui.dagger.qualifiers.Background`）；
- `@UiBackground CoroutineDispatcher`（`...qualifiers.UiBackground`）；
- `@Application CoroutineScope`（`...qualifiers.Application`）；
- 还有 `@Main CoroutineDispatcher` 与 Executor 系（`GlobalConcurrencyModule.java`）。
若 `ExImpl` 模块是 `kotlin.jvm` 纯 JVM 模块（像当前 `sysui_ext_features_impl`），它**不能** import Android 的 `SystemUI-core` Qualifier —— 应像本仓库一样在 `features` 里定义自己的窄 Qualifier（如 `@HelloExDispatcher`）并在 AOSP 桥接模块（`HelloExAospBridgeModule` 中绑定 `@HelloExDispatcher CoroutineDispatcher`）注入，保持纯 JVM 内核可单测、无 Android 依赖。若扩展需要直接引用 AOSP 接口类型，则新建 `com.android.library` 类型扩展模块并依赖 `:SystemUI-core`（同样不形成环，因为 `SystemUI-core` 只依赖契约层，不依赖实现层）。

## 3. 新增一个特性的标准步骤（迭代清单）

1. 先写 `docs/issues/YYYY-MM-DD-<feature>.md`（背景、边界、行为矩阵、验证计划）。
2. 在 `sysui_ext_features/src/main/kotlin/org/aosp/sysui/ext/features/<domain>/` 新建 `XxxEx.kt`（接口 + default 行为 + `EMPTY` + 所需端口与 Flag）。
3. 在 `sysui_ext_features_impl/src/main/kotlin/org/aosp/sysui/ext/features/<domain>/impl/` 新建 `XxxExImpl.kt`（`@Inject constructor`）。如有 `@AssistedInject` 无需额外配 KSP（本模块已开 KSP）。
4. 在 `sysui_ext_product` 编写针对 `XxxExImpl` 的纯 JVM 单测（协程测试用注入 `Dispatchers.Unconfined` 同步断言或 `runBlocking { withTimeout(...) { flow.first { ... } } }`），并在产品组合 Module 加 `@Provides`/`@Binds`。
5. 需要 AOSP `CoreStartable` 接入时，在 `SystemUI-application/ext-src/` 写桥接 `*CoreStartable` 与 `@SysUISingleton` 绑定模块；确认是否加入生产 `ReferenceSysUIComponent`（默认不加，避免测试代码改变真机启动）。
6. 运行第 4 节验证命令与审计脚本；新增文件和改动按仓库规则记录构建结果。
7. 当某 domain 扩展代码膨胀到独立团队/资源集时，再按相同包名拆成 `:feature_<domain>_api` / `:feature_<domain>_impl`（`com.android.library` 或 `kotlin.jvm`），更新 `settings.gradle.kts` 即可，架构原则不变。
