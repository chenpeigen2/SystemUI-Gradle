# OPPO SystemUI 解耦机制全景与 SysUI Ext 可复用框架（AOSP 17 QPR2）

> **日期**：2026-12-24  
> **生命周期**：Maintained knowledge（架构知识库与迭代参考；动态构建状态仍唯一见 `docs/CURRENT_STATE.md`）  
> **分析对象**：`D:\code\oppo\jadx-output\SystemUI`（APK `package="com.android.systemui"`，`versionName="17.99.02.1020"`，`versionCode=179902`，`compileSdkVersion="37"`）  
> **对照基线**：AOSP 官方 `platform/frameworks/base` 的 `android17-release` / `android16-release` 分支（Gitiles `?format=TEXT` 拉取）与本仓库纯净 AOSP 17 QPR2 源码  
> **配套 Skill**：`.agents/skills/systemui-oppo-ext-architecture/`（参考型 Skill，含 3 份专题参考手册、审计脚本、运行期验证脚本）  
> **配套落地框架**：`sysui_ext_api`、`sysui_ext_runtime`、`sysui_ext_features`、`sysui_ext_features_impl`、`sysui_ext_product` 五个正式迭代 Gradle 模块，以及非镜像源码根 `SystemUI-application/ext-src/`

---

## 0. 阅读结论（一页速览）

1. **OPPO 不是“不改 AOSP”，而是“表层顺着 AOSP 官方扩展缝，底层大量改 AOSP 源码”**。
   - 表层是干净的：`Manifest appComponentFactory` → `OplusSystemUIAppComponentFactory`（仅 18 行）→ `OplusSystemUIInitializerImpl`（19 行）→ `DaggerOplusReferenceGlobalRootComponent` 平行 Dagger 根组件。这些扩展点（`SystemUIAppComponentFactoryBase.createSystemUIInitializer`、`SystemUIInitializer.getGlobalRootComponentBuilder` / `prepareSysUIComponentBuilder`、`GlobalRootComponent`/`SysUIComponent` 继承与协变 Builder）**本来就是 AOSP 官方设计给产品变体用的**。
   - 底层侵入很深：`com/android/systemui` 的 7,044 个主类文件（剔除内部类/synthetic 后）中有 **1,224 个（17.4%）**含 Oplus/`DependencyEx`/`Ex` 标记，**530 个（7.5%）**直接 `import com.oplus.*`；有 270 个布局 XML 直接把内部 View 标签换成 `<com.oplus...>`。
2. **OPPO 的好灵魂值得吸收**：业务逻辑住在扩展自己的 `*ExImpl` 对象里（有状态、有依赖、有生命周期、能持有协程/动画/子控制器），宿主类不需要知道 20 个协作者；默认绑定保持 AOSP 原行为（`CurrentTilesInteractorEx` 的 `interface + default + EMPTY` 是全库最佳范例）；SKU 启动项在 `Provider.get()` 之前过滤以省去整个依赖子图实例化。
3. **OPPO 的老机制不能照搬**（用户已明确要求）：
   - 禁用 `DependencyEx`（以及与它同代的静态 `Dependency.sDependency` 服务定位器）：它是全局可变静态 Map，混装手工 `new` 与 Dagger `Lazy`，导致影子单例、隐藏依赖、初始化时序耦合与运行期 `IllegalArgumentException`；
   - 禁用 OPPO 的平行双份完整 Dagger SystemUI 大图（`OplusReferenceGlobalRootComponent` 复制上百个 Module）：QPR 升级时两套 Module 列表与两套默认桩必然漂移，且两套生成图都进 APK；
   - 同样不回到此前仓库 `addon_*` 那种“被动 `Spec` DTO + `Optional<Addon>` + `Any? container`”纯策略方案：它表达不了有状态扩展对象、协程订阅和生命周期，最终把 `if` 分支又推回 AOSP 方法体，`Any?` 还会诱导 `as` 强转。
4. **如果 OPPO 今天在 AOSP 17（Compose/Scene、pods、StateFlow、Dagger 2.59 KSP）时代重做这套框架，会升级为**：
   **响应式扩展对象（命令/Flow 输入 + `StateFlow` 输出 + `AutoCloseable` 生命周期）+ `@Inject` 构造器自治依赖 + `@AssistedInject` 类型化伴随对象 + AOSP 原生 Multibinding/`ExtensionController`/`CoreStartable` + 单 Dagger 组合根绑定 + Compose 组合包裹（替代 XML 换类）**。大量以前要在 AOSP 方法体里插 `mExt.xxx()` 的需求，变成扩展对象自己在 `CoroutineScope` 里订阅上游 `StateFlow`——**零 AOSP 源码改动**。
5. **本仓库已把这套现代化框架完整落地**（包名 `org.aosp.sysui.ext.*`，零 `com.oplus` SDK 依赖、零服务定位器），并附带可直接运行的 Hello World 与 12 个单元测试：
   - 桌面 JVM 冒烟 `main` 实跑通过（6 项检查全过，见第 7 节真实输出）；12 个 JUnit 测试 0 failure / 0 error；审计脚本 18 个自身单测全过；
   - 在 AOSP `SystemUI-application` 真实 KSP Dagger 下，`ext-src` 桥接代码曾完整通过 `kspDebugKotlin` + `compileDebugKotlin` + `compileDebugJavaWithJavac`（`BUILD SUCCESSFUL`），生成的 `DaggerHelloAospExtCheckComponent` 经运行期断言验证能从真实 `Map<Class<?>, Provider<CoreStartable>>` 实例化 Startable 并驱动 `HelloEx` 单例 `StateFlow`（第 7 节附实测输出与重命名后外部构建争用的如实说明）；
   - 未改动 `ReferenceSysUIComponent.java`、`SystemUIApplicationImpl.java`、Manifest 或 `SystemUI-res` 的任何字节，示例不会真机自启动，AOSP 镜像 `EXTRA` 保持 0。

---

## 1. 取证方法与边界声明

1. **DLP 透明加密通道**：本机文件落盘后被 DLP 加密，部分进程（`read` 工具、bash `cat/head`、`git diff` 管道）读到 `%TSD-Header-###%` 密文。本次对 OPPO 反编译树和本仓库文件的读取/哈希/校验均使用 Python `open().read()` 或 `uv run python`；使用 `rg` 前实测其输出为明文。已用 `git hash-object`、`git cat-file` 验证 Python 子进程调用 `git` 读写对象库为明文一致。
2. **JADX 与 R8 折损**：
   - 全部反编译产物是 `.java`（Kotlin 已被转成 Java，共 44,186 个文件，含大量 `Foo$1.java`、`$$ExternalSyntheticLambda0`）；
   - Dagger `@Module`/`@Provides`/`@Binds`/`@Component`/`@IntoMap` 为 CLASS retention，在 DEX 中被剥离，本文对绑定关系的结论均以 `Dagger*` 生成类、`DelegateFactory.setDelegate`、`SwitchingProvider` case、`*_Factory` 调用点交叉验证；涉及注解名称时均标注“由 Dagger 生成物结构还原”；
   - `OplusSystemUIApplicationEx.getCustomSystemUIServices` 原 Java 反编译失败（`Method not decompiled`），但 JADX 注释保留了完整 bytecode，本文按其跳转指令逐分支等价还原；
   - OPPO 也修改了部分 `com.android.wm.shell` 源码（`StageCoordinatorExt` 等），而本仓库 `WindowManager-Shell` 是按规则作为二进制 JAR/AAR 引入（`AGENTS.md` §1.5 tier②、§3.1），所以 OPPO 对 WM Shell 内部的织入手法不能直接照搬到本仓库。
3. **对照仓库规则**：本文与配套框架严格对齐 `AGENTS.md`（规则 P/S/C/F/R/B/H/D/I、CONV ADR 0004、Python 工具规范、`uv run`、无 `@Suppress` 绕过）以及用户关于禁用 `DependencyEx` 与旧 Dagger 静态定位、后续统一基于该框架迭代的明确决策。

---

## 2. AOSP 17 原生扩展缝 vs OPPO 私有改动

### 2.1 AOSP 官方给的“正版接口”（OPPO 与我们都应直接用）

| AOSP 机制 | AOSP 官方证据 | 本仓库 QPR2 对应位置 | OPPO 用法与评价 |
|---|---|---|---|
| `AppComponentFactory` + `SystemUIAppComponentFactoryBase` | `SystemUIAppComponentFactoryBase.kt`：`protected abstract fun createSystemUIInitializer(context)`；`final instantiate*` 统一走 `instantiate*Compat` 与 `ContextComponentResolver` 四张 Map；Provider 通过反射 `inject` | `SystemUI-core/src/com/android/systemui/SystemUIAppComponentFactoryBase.kt:46,61` | OPPO `OplusSystemUIAppComponentFactory` 只重写这一个方法（`OplusSystemUIAppComponentFactory.java:13-17`），**标准用法，零字节码插桩** |
| `SystemUIInitializer` | 抽象 `getGlobalRootComponentBuilder()`、默认 identity `prepareSysUIComponentBuilder` | `SystemUI-core/src/com/android/systemui/SystemUIInitializer.java:44,58,64-67` | OPPO `OplusSystemUIInitializerImpl.java:16-18` 只换 Root Builder，未重写 `prepare...` |
| `GlobalRootComponent` / `SysUIComponent` 继承缝 | AOSP 注释明确要求扩展基类并复制 included modules，基类不加 `@Component` 防止膨胀 | `SystemUI-core/src/com/android/systemui/dagger/GlobalRootComponent.java:32-38,61,66`；`SysUIComponent.java:71-91` | OPPO 按此建 `OplusReference*`；但把整套 Module 列表复制成平行大图（老办法，我们不学这点） |
| `application.SystemUIApplication` 拆分 | AOSP 17 官方注释：“Split into interface and implementation so that SysUI initialization can be in a separate build target from SysUI services...” | `SystemUI-core/src/com/android/systemui/application/impl/SystemUIApplicationImpl.java:123-150` 走 `mContextAvailableCallback.onContextAvailable(this)` | 纯净 AOSP 本身就能通过换 Factory 接管 DI，**根本不需要 OPPO 那套 Application 改写** |
| `CoreStartable` 体系 | `pods/src/api/CoreStartable.kt` KDoc 给出 `@Binds @IntoMap @ClassKey` 与 `@Dependencies` 写法；拓扑排序、`InitController` 后置任务、`config_systemUIVendorServiceComponent` | `SystemUI-core/pods/src/api/CoreStartable.kt`；`SystemUIApplicationImpl.java:303-314` | OPPO 保留了整套 Map 启动并扩到 225 项，但另外加塞了 `DependencyEx` 初始化和字符串过滤 |
| `ExtensionController` | AOSP 原生 `.withPlugin(Cls).withDefault(...)` 机制（如 `VolumeDialog`） | `ExtensionController` 源码模块内 | OPPO `VolumeDialogComponent` 挂 `OplusVolumeDialogImpl` 作为默认插件，**是 OPPO 最干净的系统级替代** |
| `PluginManager` / `SystemUIPlugin` | `@ProvidesInterface(action, version)`、`@DependsOn`、`@Requirements`、`PluginProtector`、`PluginDependency` | `:SystemUI-plugin`、`:SystemUI-plugin-core`、`:SystemUI-plugin-processor`（仓库已源码化） | OPPO 外部 Seedling 插件走了这套官方管线，但自己另造了 `OPlusPluginClassLoader` 与平行依赖桥 |

### 2.2 OPPO 私有直改（在纯净仓库中根本不需要照抄的部分）

1. **`SysUIComponent.java:81` 加 `DependencyEx createDependencyEx()`；`SystemUIInitializer.java:510` 调 `createDependencyEx().start()`**：只是为了给静态 `DependencyEx.sDependency` 上电。
2. **改写 `SystemUIApplicationImpl`**：
   - 构造器 `new OplusSystemUIApplicationEx()`、`speedupSystemUIIfNeeded`（提线程优先级到 `-19` 后延时恢复 `-10`）、`WorkDispatch.init()`（`:75-79`）；
   - `onCreate` 穿插 `onCreateStep1`（Binder 池扩到 31、`IOplusUIFirstManager` UX 优先级 `-32768`）/`onCreateStep2`/`onCreateStep3`（FlashBack 初始化与手势无响应广播）/`onCreateStep5`（受 `FeatureOption.mPreventStartServices` 控制在 Application 里提前启动系统服务，Service 再兜底，靠 `mServicesStarted` AtomicBoolean 幂等）；
   - `onConfigurationChanged` 提优先级 `-20`、调主题重置与 `mSystemUIApplicationEx` 前后回调（`:128-150`）；
   - `startSystemUserServicesIfNeeded` 把 `getStartables()` 交给 `getCustomSystemUIServices` 过滤（`:382`）；
   - `attachBaseContext` 只调 `super`（`:110-112`），Dagger 初始化推迟到 `onCreate`（若 ContentProvider 更早通过回调触发初始化，则靠 `SystemUIAppComponentFactoryBase` 静态缓存幂等返回）。本仓库纯净 QPR2 是在 `attachBaseContext`/回调阶段更早初始化，保持原样更好。
3. **改写 `SystemUIService`**：`onBind` 返回 OPPO `OplusSystemUiManagerEx.getBinder()`（Messenger Binder），`onCreate` 调 `initComponentAfterStartingServices()`，`CentralSurfacesImpl.start()` 里调 `initComponentBeforeStartingServices()`。这导致 OPPO 全局组件初始化与 AOSP 特定 Startable 的执行时机死绑。

---

## 3. OPPO 核心解耦机制解剖（保留好思想，认清老代价）

### 3.1 成对 `*ModuleEx` / `*ModuleExImpl` 与 `Ex` 接口（OPPO 最佳设计内核）

OPPO 把扩展契约放在 `com.android.systemui` 包（或 `com.android.keyguard`）里，让 AOSP 类只依赖契约类型；实现放 `com.oplus.systemui.*`。260 个 `*Ex.java` 中：

| `Ex` 形态 | 数量/例子 | 质量评价 |
|---|---|---|
| 普通 class 空桩基类 | 185 个普通 class（约 173 个桩/基类特征），如 `OplusUtilsEx` | 命名约定俗成但类型上是类，子类字段初始化会产生“影子实例”；部分桩默认返回假值（`DependencyEx.getDependency` 直接 `return cls`） |
| `abstract class` 基类 | 27 个，如 `ReceiveLauncherNotifyEx`、`OplusClockEx` | 同上，适合少量模板方法场景，不宜泛滥 |
| `interface`（含 default） | 48 个，代表 `CurrentTilesInteractorEx` | **质量最高**：default 保持 AOSP 原行为，`Companion.EMPTY` 单例消除 null，新增 default 方法不破坏已有实现类 |

**全库最佳正面范例 `CurrentTilesInteractorEx`**：
- `CurrentTilesInteractorEx.java:10-44`：6 个 `default` 方法全部给中性行为（`filterTileSpec=false`、`interceptPrependDefault=false`、`isNeedTileCollection=true`、`keepNotInstalledTileSpecs=true`、`mapperTileSpecs=null`、`storeTileSpecs={}`），`Companion.EMPTY` 在 `:16-20`；
- 成对绑定：`QSPipelineModuleEx.java:14-16` 提供 `EMPTY`（给 AOSP Reference 图），`QSPipelineModuleExImpl.java:15-16` 返回注入的 `CurrentTilesInteractorExImpl`（给 OPPO 图）；
- `CurrentTilesInteractorExImpl.java:85-156`：构造器注入策略 `Map`（filter/mapper 按 spec 查表）+ `ProcessWrapper` + `SecureSettings`；磁贴列表存独立私有 Settings 键 `oplus_sysui_qs_tiles`，**与 AOSP 原生 `sysui_qs_tiles` 完全隔离**，切换/回退互不污染。

**同样被证实的绑定机制**：`CentralSurfacesModuleEx.java:16` 返回 `new OplusCentralSurfacesEx()` vs `CentralSurfacesModuleExImpl.java:19` 返回 `OplusCentralSurfacesExImpl`；`DaggerOplusReferenceGlobalRootComponent.java:20933` 用 `CentralSurfacesModuleExImpl` 生成 Provider 并注入 `CentralSurfacesImpl`（`OplusCentralSurfacesEx` 字段在 `CentralSurfacesImpl.java:280`，`getExt()` 在 `:1537`）。

### 3.2 有状态扩展对象的价值（为什么纯 Spec/Policy 计算器不够）

OPPO 真正让复杂 ColorOS 交互落地的是 `Ex` 对象本身可以**持有状态、注入 30+ 个依赖、起协程、管理子控制器和 View 树**：
- `NotificationPanelViewControllerExImp.java` 达 2,340 行，构造注入几十个 `Lazy`/Interactor/Manager（`DaggerOplus...:18431` 实例化），处理锁屏底部区域、OneShot 动画、沉浸式背景、画报滑动、胶囊、共享通知容器等完整业务状态机；
- `OplusNotificationShadeWindowControllerExImpl.java`（825 行，`:75` 继承基类）内部订阅 `WakefulnessLifecycle`、协程 Flow、监听 `KeyguardState`，维护 `mPowerBlock`、mAodRootView 等窗口状态（`CentralSurfacesImpl` 里通过 `notificationShadeWindowControllerImpl.mExt.get()` 调 `setSoftInputMode`/`updatePrivateFlags`/`attach`，`CentralSurfacesImpl.java:2234-2255`）。

这也是为什么只返回 `ShadeLayoutPolicy`/`Spec` 数据类的被动方案不适合做通用框架：**复杂交互需要的是能接管行为、维护状态与生命周期的对象，而不是由 AOSP 宿主逐个字段 `if` 后应用它的参数表**。本框架保留“扩展对象是主角”这一核心，但用干净的 DI 与生命周期替代 OPPO 的挂载方式。

### 3.3 `DependencyEx` / `OplusDependencyImpl` 服务定位器（禁用原因详解）

工作原理：
- `DependencyEx.java` 暴露全局静态 `public static DependencyEx sDependency`（`:8`），`start()` 调 `setInstance(this)`（`:43`）；
- `OplusDependencyImpl`（`:104` 继承）在 `start()`（`:216-933`）往 `ArrayMap mProviders` 里塞约 66 个工厂回调：
  - 一类回调内部直接 `new OplusClockExImpl(context)`、`new OplusVolumeUIExImpl(context)`（`:236-258` 等 switch 分支，共 12 种手工 new 对象）；
  - 另一类回调从 `@Inject` 进 `OplusDependencyImpl` 的 `dagger.Lazy` 字段取值（`DaggerOplus...:9984-10051` 共 60+ 行 `OplusDependencyImpl_MembersInjector.inject...` 字段注入）；
- 读取时 `getDependency(Class)`（`:936-940`）先查 `ConcurrentHashMap mDependencies`，miss 再 `createDependency` 并 `putIfAbsent` 缓存；`createNewInstance(Class)`（`:202-204`）走 `createDependency` 不读缓存（用于每次新建的状态伴生对象）。未注册的 key 在 `createDependency`（`:186-199`）抛 `IllegalArgumentException("Unsupported dependency ...")`。

它为什么注定老化（本框架与 Skill 一票否决它的原因）：
1. **两套单例语义打架**：手工 `new` 的对象不受 Dagger scope 管；Dagger `Lazy` 对象又经 `mDependencies` 二次缓存，一旦生命周期不同（如按 display/按 user/测试重建图）就会出现 `DependencyEx` 缓存里的旧实例与 Dagger 当前实例不是同一个；
2. **依赖隐身**：`ViewState.java:67` 字段初始化直接 `DependencyEx.sDependency.getDependency(RowAnimatorExt.class)`——读类签名根本看不出 `ViewState` 依赖它，也无法从 Dagger 图上静态校验依赖环；
3. **时序雷区**：`DependencyEx.sDependency` 只有在 `SystemUIInitializer.init` 尾部（`:510`）才赋值；任何在 Provider 初始化更早阶段、或单测未跑完整 `Initializer` 时触达的 `DependencyEx` 调用就是 NPE 或抛错；
4. **没有编译期保护**：少在 `start()` 的 66 个 `put` 里写一行，代码能编译、能过 CR，直到用户点到某功能才崩；
5. **可测试性极差**：单测要么跑完整巨型 SystemUI 图，要么反射改全局静态，测试间互相污染。

### 3.4 `mExt` 织入与 `BaseBinder`/`makeEx()` 挂载（为什么我们要用 `@AssistedInject` 与 Flow 取代）

- `mExt` 字段织入：AOSP 类持有 `mExt` 字段并在几十处方法里调 `mExt.xxx()`。极端如 `NotificationPanelViewController.java`（4,230 行）：`mExt` 在触摸拦截、拖动、fling、收起动画、`onExpandFraction` 更新里出现上百次（`:525-547,600,673,1062,1071,1134,1346-1395,2405-2496,3568`），还直接 `import` 了 `NotificationPanelViewControllerExImp`（`:196`）并做 `instanceof`（`:2328,2463,2757,3061,3117`）。后果：上游改一行手势判定顺序就可能改变 OPPO 行为，merge 冲突无法机械解决。
- `BaseBinder` 伴生对象：对 `final class NotificationEntry`（不可继承）和 `ViewState`，OPPO 加 `mNotificationEntryEx`/`mViewStateEx` 字段与 `makeEx()` 方法，内部用 `DependencyEx.createNewInstance` 创建后再强转为具体 `OplusListEntryExImpl` 调 `bind$1(this)`（`PipelineEntry.java:82-89`、`NotificationEntry.java:376-384`、`ViewState.java:511-517`）。这让 `final` 模型被迫公开内部引用给外部扩展，且 `ExpandableViewState` 继承 `ViewState` 时子类构造器再次调 `makeEx()` 覆盖基类字段，初始化顺序与类型转换极易出问题。
- 现代替代：
  - 能订阅状态的，扩展直接 `@Inject` 上游 `StateFlow`/`Interactor` 自己 `collect`（AOSP 类零改动）；
  - 确需按宿主实例绑定上下文的（每个面板一个 `Ex`），用 Dagger **`@AssistedInject` + `@Assisted` 强类型参数**和 `@AssistedFactory` 创建，宿主只管 `start()`/`close()`，无任何 `Any?` 和类型强转。

### 3.5 `FeatureOption` 与 `getCustomSystemUIServices`（取精华、去硬编码）

- `FeatureOption.java` 5,645 行，混用 `OplusFeatureConfigManager.hasFeature`、`PackageManager.hasSystemFeature`、`SystemProperties.get*`、`Settings`、反射和大量静态缓存布尔值；被 `com/oplus` 下数百文件直接引用，是全局状态热点。
- `getCustomSystemUIServices` 字节码真值表（`OplusSystemUIApplicationEx.java:45-136`）：
  - 从资源读三个配置：`config_customMadeSystemUIService`（条件名单，当前为 `OpThreekeyUI`）、`config_additionalSystemUIServiceComponents`（额外无条件白名单，当前空）、`config_threeKeySystemUIService`（目标类名 `OpThreekeyUI`）；
  - 对每个 Map entry：不在条件名单 → 保留；在条件名单且在额外白名单 → 保留；否则当且仅当 `FeatureOption.isOplusAlertSlider()` 为 true 且类名等于 `config_threeKeySystemUIService` 时保留；其余剔除；
  - 过滤发生在 `startServicesIfNeeded` 遍历 Map 调 `Provider.get()` **之前**（`SystemUIApplicationImpl.java:382,514`），所以未通过过滤的 `OpThreekeyUI` **连 Dagger 实例化和依赖注入都不会发生**，也不会进 `mServices` 数组收 `onBootCompleted` 或注册 dump。
- 本框架保留了“先过滤后 `Provider.get()`”的精髓，抽象为纯 JVM `StartableFilter`/`DefaultStartableFilter`（类键 + `FeatureFlag` + allowlist），去掉硬编码硬件方法，且用强类型键不依赖字符串 `Class.forName` 匹配。同时补了 OPPO `CoreStartable` Map 键治理教训：
  - OPPO Map 里 `OplusPowerUI.class`（`:32233`）等新 key 与原类名 key 并存或替换关系模糊，`StatusBarSignalPolicy.class`（`:32144`）与 `OplusStatusBarSignalPolicy.class`（`:32234`）**两个键同时存在于 Map 里**；
  - 因此我们在组合根模块里替换已有 Startable 时明确规定：**若要替换 AOSP 某 Startable，就在对应模块用同一个业务接口/明确的替换策略处理，新增独立后台功能才用新 `@ClassKey`，绝不让两个职责相同的服务同名换皮并存启动**（自定义并行服务在文档/issue 中显式登记）。

### 3.6 布局资源、R 命名空间与“包分得开却仍编译期绑死”的根因

OPPO 保留原布局文件名与根容器入口，把内部子 View 换成 `com.oplus.*`：
- `super_notification_shade.xml:2` 仍是 `NotificationShadeWindowView`，但 `:43` 塞进 `<com.oplus.systemui.separate.OplusPanelViewPager>`；
- `status_bar_expanded.xml` 内嵌 `CustomOplusKeyguardStyleClock`、`OplusImmersiveBgContainer`、`OplusClearAllButton`、`OplusCloseAllButton`，由 `ShadeViewProviderModuleExImpl` 用 `requireViewById` 提供给 Dagger；
- `status_bar.xml` 内嵌 `CapsulePluginContainer`、`StatClock`；`qs_panel.xml:2` 根直接换成 `OplusQSContainerImpl`；`navigation_bar.xml:2` 换成 `OplusNavigationBarView`；`media_carousel.xml:16` 保持 `R.id.media_carousel` 但换成平行 `OplusMediaCarouselView extends LinearLayout`，把初始化交给 `MediaCarouselControllerEx.initView(viewGroup)`（`MediaCarouselController.java:341,350`）。

**为什么 OPPO 包名分得那么清楚，却删不掉 `com.oplus`**：
1. 所有源码（包括 `com.oplus.*` 和 `com.android.systemui.*`）在同一个 Soong 模块编译单元里合并编译，`com.oplus.systemui.*` 里的类直接 `import com.android.systemui.R`（而不是自己独立的 `R`），`com/oplus/systemui/R$styleable.java` 也只是转发引用 `com.android.systemui.R.attr`；
2. 所以包边界只是目录约定，不是编译边界：AOSP `com.android.systemui` 的 public/protected 类对 OPPO 包完全可见，反过来 AOSP 类也能直接 import `com.oplus` 实现类；
3. 证据是构建源码根合并留下的痕迹：存在 `package src.com.oplus.systemui.keyboardshortcuts...`（把相对目录 `src/` 误拼进 package）和 `package oplusos.systemui...`（漏 `com.`）的文件。

**对比本框架的优势**：我们用真实 **Gradle 模块边界**守住单向依赖——`:SystemUI-core` 只 `implementation` 契约层时，它在 classpath 上根本看不到 `*ExImpl` 模块，想写 `import ...Impl` 都编译不过；这比任何口头约定都强。

### 3.7 业务域耦合四梯队（对照总结）

1. **最深（改骨架/状态机，每版必手工合并）**：Shade 面板与窗口控制流、Keyguard `KeyguardViewMediator`（构造 `:2174` 加 `OplusKeyguardViewMediatorEx` 与 `IOplusKeyguardAppearAnimController`，`KeyguardModule.java:58` 同步改签名）、`CentralSurfacesImpl`（import 20+ 个 `com.oplus` 类与 `FeatureOption`）。
2. **硬继承/硬强转（结构倒置）**：QS（`qs_panel.xml` 换根 + `QSImpl.java:258,282,515` 强转 + `OplusQSImpl extends QSImpl`）、NavigationBar（`NavigationBarView.java:94` 父类被改为 `OplusBaseNavigationBarView`，布局又声明其子类 `OplusNavigationBarView`）、通知 Stack/Row（`OplusSpringOverScroller`、81 个非生成 `statusbar/notification` 文件直接 import `com.oplus.*`、算法与分区 Ex）。
3. **平行接口替代（较易维护，但对内部字段/ID 有暗契约）**：Volume（接口替代但 Module 给几十个 public 字段赋值）、Media（保留 `media_carousel` id 但换内部 View 类型 + `initView` 移交）、Biometrics（`AuthController` 内嵌 `OplusAuthControllerEx`）。
4. **基本独立**：PowerUI（`OplusPowerUI` 独立 `CoreStartable`）、Recents（字符串反射 + `LauncherNotifyEx`）、Assist。

---

## 4. 插件化、跨包加载与模块通信：哪些是真插件，哪些不是

为了避免在迁移时误把配置或内置类当成插件框架，这里给出 OPPO 的五种真实形态（完整证据与行号见 Skill 参考手册 `references/oppo-architecture-atlas.md`）：

1. **形态 A：经 AOSP `PluginManager` 的真外部 APK 插件**。
   - 量产非 debuggable 构建只允许白名单包名（宿主 `com.android.systemui` 与 `com.oplus.systemui.plugins`）。外部代表是 Seedling 插件（包 `com.oplus.systemui.plugins`），接口 `SeedlingPlugin`（`action="com.android.systemui.action.OPLUS_PLUGIN_SEEDLING"`）在 `SeedlingPluginManager.java:1285` 注册监听。
   - OPPO 为它定制了 `OPlusPluginClassLoader`（`OPlusPluginClassLoader.java:16-41`）：少数宿主公共包前缀先走宿主加载器，其余**插件自己优先加载、找不到再回退宿主**；并由 `OplusPluginDependencyProvider` 配合 `@DependsOn` 校验白名单依赖（`RemoteViewsWrapper`、`UserProxy`、`TaskStackChangeController` 等）。外部插件想拉 Activity、保持锁屏显示等高权限动作时，通过 Host 请求宿主代执行，权限收敛在 SystemUI 侧——这个“权限留在宿主、能力按接口白名单暴露”的思想很现代。
2. **形态 B：编译进 SystemUI 本 APK 的模块借 `PluginManager` 生命周期契约跑**。
   - `OplusSeparateQSPluginImpl`（实现接口非 Service 子类）在自身 `onCreate` 创建独立 Dagger `SeparateQSComponent` 子图、管理自己的 `startables`（`OplusSeparateQSPluginImpl.java:67,71`），断开时释放——用插件生命周期边界隔离一个大子模块的 DI 图，思路值得借鉴，但进程内模块用 Dagger 子组件或普通模块就够，不必借 `<service>` 标签绕一圈。
3. **形态 C：绕过 `PluginManager` 的 `createPackageContext(pkg, 3)` + 反射自研插件加载**（锁屏 UI-Engine `com.oplus.uiengine`、AOD 引擎、锁屏时钟样式库 `com.oplus.keyguard.clock.base`）。
   - 多套并行加载框架（AOSP PluginManager、`DependencyEx`、三套 `createPackageContext` 自研加载）是 OPPO 扩展机制碎片化的典型表现：安全白名单、崩溃禁用、卸载回退、ClassLoader 规则各写一套，维护难度倍增。
   - 锁屏时钟体系里的跨 ClassLoader 技巧值得了解：用 Bootstrap 类加载器天然唯一的 JDK `java.util.function` 接口（`Function`/`IntFunction`/`BiFunction`/`BiPredicate`）做底层传输，规避同名接口跨 ClassLoader 的 `ClassCastException`，外加 `Bundle.deepCopy()`、最多缓存 20 条的待发送命令队列、`onKeyguardPluginUnavailable` 空实现兜底。但上层协议退化成 `onCall(String, Bundle)` 字符串命令总线后，缺乏编译期 schema 约束，长期同样老化。**结论：进程内绝不用字符串 Bundle 总线代替类型安全接口；只有跨进程/跨 APK 真边界才用版本化 AIDL 或 AOSP `@ProvidesInterface` 插件协议。**
4. **形态 D：跨进程 Android 标准组件协作**（Binder/AIDL `Messenger`、`ContentProvider`、标准 `TileService` + `DeathRecipient`、受 `com.oplus.permission.safe.*` 保护的导出 Provider）。这是跨进程的正道，无需类加载器桥。
5. **形态 E：纯配置/资源/内置 SDK（不是代码插件）**。
   - `br_plugins/810_v1.config` 是“反向插件”：SystemUI 把自己的 `SystemUiBackupPlugin`/`SystemUiRestorePlugin` 按备份 SDK 协议暴露给外部备份 App（`SystemUiBRPluginService`，action `com.oplus.br.service`），`targetPackage` 就是 `com.android.systemui`；
   - `META-INF/services` 只有 gRPC 与协程 4 个文件，与 SystemUI 插件发现无关；
   - `.upk` 是场景模板资源包（无外部 DEX 加载证据），FlashBack 本体是静态打包的 Kotlin SDK。

补充“伪 Hook”鉴别：全仓 `InvocationHandler` 动态代理集中在独立进程 `com.oplus.tingle:tingle` 的系统 Binder 代理（`WindowManagerProxy` 等），`mirror` 包仅 8 个隐藏 API 反射镜像类；主 SystemUI 业务解耦的主干道是**源码修改 + Dagger 编译期注入**，不是无侵入字节码 Hook。

---

## 5. 架构老化根因总结：为什么“为了解耦而加的层”最后反而更难升级？

1. **每次为了省事绕过构造器/DI，就往静态 Map 或上帝基类里塞东西**：短期少改一个构造器，长期所有依赖都隐式藏在 `sDependency` 与 `mExt` 背后，依赖图从一张有向无环图变成谁都能拉谁的网状全局状态。
2. **扩展点数量随业务数 O(N) 散点增长，而不是锚点 O(1) 固定**：每加一个特性就在 AOSP 类里新增字段、构造参数和若干 `if` 调用点；特性加到几百个时，`MODIFIED` 文件清单数千行，升级等于重写系统。
3. **抽象方向被反向穿透**：AOSP 包里的类 import 了 `com.oplus` 的 `Impl`、`instanceof` 具体实现、引用 `Impl` 的 `public static` 常量当日志 TAG，甚至把 AOSP 基类的 superclass 改成扩展类——“抽象层依赖实现细节”，导致实现包一刻都不能与 AOSP 分开。
4. **契约缺乏中性默认与不可变约束**：桩返回假值、`var` public 字段、基类默认 `new` 子对象与子类 `lazy` 重写 getter 产生影子实例。
5. **机制林立、命名漂移**：`Ex`/`Ext`/`Imp`/`ExImp`/`Exlmpl` 混用；Dagger、`DependencyEx`、原生 `PluginManager`、三套 `createPackageContext`、反射 `PathClassLoader` 并存；包路径洗白与历史 package 拼写事故进一步模糊归属。
6. **没有机械可执行的门禁与改动账本**：纯靠 Review 自觉守不住 10 万级文件规模。

**破局核心（O(1) 锚点原则）**：让 AOSP 镜像中的改动数量与业务扩展数量**解耦**——尽量 0 改动（Flow 订阅、AOSP 原生 Multibinding、`ExtensionController`、`CoreStartable` Map）；确需侵入时只保留极少量固定装配点（组合根一行 Module、个别 DI 装配行），所有扩展复杂度外置到受 Gradle 模块隔离的独立源码模块中。

---

## 6. 已落地的可复用框架：SysUI Ext Framework（OPPO 现代化演进版）

### 6.1 设计总原则

本框架把 OPPO 解耦思想中真正有价值的内核抽出来，做成不依赖任何 OPPO 私有类（无 `FeatureOption`、无 `OplusFeatureConfigManager`、无 `LogUtil`、无 `com.oplus.*`）的可复用实现，可直接用于本仓库和任何 AOSP 17 SystemUI：

- **单一 Dagger 图组合根**：不再复制 `ReferenceSysUIComponent` 的两百个 Module 建第二张平行大图。产品功能通过一个产品 Dagger Module 绑定 `XxxEx` → `XxxExImpl`，AOSP/宿主类只持有接口契约；
- **构造器注入自治依赖**：扩展需要多少协作者就在自己的 `@Inject constructor` 里声明多少，宿主类构造器永远只多一个接口（甚至零新增参数——Flow 模式下扩展直接订阅已有 AOSP 服务）；
- **命令输入 + `StateFlow` 输出**：兼容 Compose（`collectAsState`）与传统 View（Flow 收集到回调）；
- **显式有限生命周期**：`ExtLifecycle` 继承 `AutoCloseable`，`INITIALIZED -> STARTED -> CLOSED` 线性推进，`close()` 幂等且为终态（关闭后不可重启、拒绝新命令、协程全部取消）；
- **类型安全贯穿始终**：零 `Any?` 宿主容器、零未检查 `as` 强转（`FeatureConfig` 用 `Class.cast`）、零 `isOplusLogic` 身份开关、零静态服务定位器。

### 6.2 模块拓扑与单向依赖图

```text
                     ┌────────────────────────────────────────┐
                     │ :sysui_ext_api                         │
                     │  ExtLifecycle / FeatureFlag<T>          │
                     │  FeatureConfig / StartableFilter        │
                     │  StartableFilterRules / Ordered         │
                     └───────────────┬────────────────────────┘
                                     │ api(project(":sysui_ext_api"))
             ┌───────────────────────┴─────────────────────────┐
             ▼                                                 ▼
┌────────────────────────────┐                ┌─────────────────────────────────┐
│ :sysui_ext_runtime         │                │ :sysui_ext_features (契约)       │
│  ExtLifecycleController    │◄───────────────│  org.aosp.sysui.ext.features.*   │
│  ExGroup                   │  impl 依赖它做  │  XxxEx 接口 / default / EMPTY    │
│  MapFeatureConfig          │  生命周期工具   │  领域端口接口 / FeatureFlag 常量  │
│  DefaultStartableFilter    │                └───────────────┬─────────────────┘
└─────────────┬──────────────┘                                │
              │                                               │ implementation
              └───────────────────────┬───────────────────────┘
                                      ▼
                     ┌────────────────────────────────────────┐
                     │ :sysui_ext_features_impl (实现)         │
                     │  HelloExImpl (@Inject) / PanelGreetingEx│
                     │  HelloFormatter / InMemoryGreetingBus   │
                     │  【自带 KSP Dagger，生成 Factory】      │
                     └───────────────────┬────────────────────┘
                                         │ implementation
                                         ▼
                     ┌────────────────────────────────────────┐
                     │ :sysui_ext_product (组合根/测试/冒烟)    │
                     │  HelloFeatureModule (@Binds Ex->Impl)   │
                     │  ProductFeatureComponent / HelloHost    │
                     │  HelloWorldMain (可执行冒烟) + JUnit 12  │
                     └────────────────────────────────────────┘

 AOSP 侧非镜像桥接（挂载在 :SystemUI-application 内，非 AOSP 镜像目录）：
   SystemUI-application/ext-src/org/aosp/sysui/ext/bridge/
     ├─ HelloWorldCoreStartable.kt   (实现真实 AOSP CoreStartable，注入 HelloEx)
     ├─ HelloExAospBridgeModule.kt   (@SysUISingleton 绑定 HelloEx -> HelloExImpl，
     │                                 @IntoMap @ClassKey 注册 CoreStartable)
     └─ HelloAospExtCheckComponent.kt (独立 @SysUISingleton 验证组件，不进生产启动图)
```

**硬边界保证**：
- `sysui_ext_features` 只 `api(project(":sysui_ext_api"))`，完全不知道 `Impl`；
- `SystemUI-core` 等 AOSP 镜像模块没有被加上对 `features_impl` 或 `product` 的依赖（本次甚至没有改 `SystemUI-core/build.gradle.kts`），所以从 Gradle classpath 层面杜绝了 AOSP 代码引用实现类；
- 若未来扩展需要引用 AOSP Interactor 接口类型，有两种零环做法：
  1. 在 `features` 定义窄端口接口（只含需要的 `StateFlow`/方法），在桥接模块用 `fun interface` 适配器把 AOSP Interactor 包一层传给 `Impl`（纯 JVM 可测，推荐）；
  2. 为该 domain 建一个 `com.android.library` 扩展实现模块 `implementation(project(":SystemUI-core"))`，由组合根依赖它（依赖方向是单向的：`:SystemUI-core` 只依赖 `:sysui_ext_api`/契约模块，绝不依赖实现模块，因此 Gradle 依赖图无环）。

### 6.3 各模块源码清单与关键实现说明

| 模块 | 文件 | 作用 |
|---|---|---|
| `sysui_ext_api` | `sysui_ext_api/src/main/kotlin/org/aosp/sysui/ext/api/ExtLifecycle.kt` | `ExtLifecycle : AutoCloseable`（`start()`/`close()` 默认方法） |
| | `.../api/FeatureConfig.kt` | `FeatureFlag<T>`（`boolean`/`string`/`int` 工厂，`Class<T>` 类型化）与 `FeatureConfig` |
| | `.../api/StartableFilter.kt` | `StartableFilter`（非泛型 SAM 之外的普通接口方法，支持泛型 `<T>`）、`StartableFilterRules` |
| | `.../api/Ordered.kt` | `Ordered`（`order: Int`）与 `Ordered.sort`（含 `FIRST`/`DEFAULT`/`LAST` 常量） |
| `sysui_ext_runtime` | `.../runtime/ExtLifecycleController.kt` | 线程安全状态机 + `StateFlow<ExState>`（`ExState` 枚举）+ LIFO `onClose` 钩子 + `checkActive()` |
| | `.../runtime/ExGroup.kt` | 复合 `AutoCloseable` 生命周期容器（正序 `start`、逆序 `close`、单个异常隔离） |
| | `.../runtime/MapFeatureConfig.kt` | `MapFeatureConfig`（不可变 Map + `Class.cast`）与 `fromStringReader`（适配 Android Settings/Props） |
| | `.../runtime/DefaultStartableFilter.kt` | `StartableFilter` 默认实现（与 OPPO 字节码真值表等价，`TreeMap` 按类名稳定排序） |
| `sysui_ext_features` | `sysui_ext_features/src/main/kotlin/org/aosp/sysui/ext/features/hello/HelloEx.kt` | 参考契约 `HelloEx`（`val greeting: StateFlow<String>`、`submit(command)`、default 与 `EMPTY`）、`GreetingBus` 端口、`@HelloExDispatcher` Qualifier、`HelloFlags` |
| `sysui_ext_features_impl` | `.../hello/impl/HelloExImpl.kt` | `@Inject` 注入 `HelloFormatter`、`FeatureConfig`、`GreetingBus`、协程 Dispatcher；`start()` 启动协程订阅上游 Flow，`close()` 释放 |
| | `.../hello/impl/HelloFormatter.kt` | `@Inject` 纯函数格式化协作者 |
| | `.../hello/impl/InMemoryGreetingBus.kt` | 实现 `GreetingBus` 端口的 `MutableSharedFlow`（buffer 64 + `DROP_OLDEST`） |
| | `.../hello/impl/PanelGreetingEx.kt` | **`@AssistedInject` 伴随扩展**：`@Assisted val hostTag: String` + `@Inject` 协作者，实现 `ExtLifecycle`（关闭后拒绝执行），附 `@AssistedFactory.Factory` |
| `sysui_ext_product` | `.../product/HelloHost.kt` | 模拟宿主类：`@Inject constructor(private val helloEx: HelloEx)`，构造器只收一个接口 |
| | `.../product/HelloFeatureModule.kt` | 组合根 Module：`@Binds` `HelloEx`→`HelloExImpl`、`GreetingBus`→`InMemoryGreetingBus`、`FeatureConfig`（开 `SHOUT`）、`@HelloExDispatcher`、`StartableFilter` 与 Map |
| | `.../product/ProductFeatureComponent.kt` | `@Singleton` 组合根组件（供 JVM 测试、运行验证与后续迭代使用） |
| | `.../product/HelloWorldMain.kt` | 可执行冒烟入口（`./gradlew :sysui_ext_product:run`），内含 6 组 `check` 断言 |
| | `.../product/FeatureTaskStartables.kt` | `BaseFeatureStartable` 与 `SkuFeatureStartable`（记录实例化计数，用于证明被过滤 Startable 从不实例化） |

### 6.4 Gradle 配置改动（仅两个非源码镜像文件）

1. `settings.gradle.kts`（末尾追加，原有模块与未提交的 `addon_*` include 全部保留）：
   ```kotlin
   include(":sysui_ext_api")
   include(":sysui_ext_runtime")
   include(":sysui_ext_features")
   include(":sysui_ext_features_impl")
   include(":sysui_ext_product")
   ```
2. `SystemUI-application/build.gradle.kts`：
   - 在 `sourceSets` 的 `getByName("main")` 内保留原 `java.srcDirs("src")` / `kotlin.srcDirs("src")` 不动，新增 Gradle 9.5 非弃用写法：
     `java.directories.add("ext-src")`、`kotlin.directories.add("ext-src")`；
   - `dependencies` 增加 `implementation(project(":sysui_ext_api"))`、`:sysui_ext_runtime`、`:sysui_ext_features`、`:sysui_ext_features_impl` 与 `libs.kotlinx.coroutines.core`。

为什么这样能兼容规则 C 且 `EXTRA=0`：
- `tools/check_source_alignment.py` 在 `run_source_check`（`:245-246`）中按每个 `Mapping` 的 `project_src_root` 枚举项目文件（如 `SystemUI-application/src`、`SystemUI-core/src` 等），不会扫描 `SystemUI-application/ext-src`；
- ADR 0004 决策 4 明确规定 Gradle 文件（`*.gradle.kts`/`settings.gradle.kts`）修改豁免 CONV 标记；
- 所有自写扩展源码都放在 AOSP 镜像目录以外（`sysui_ext_*` 顶级模块目录或 `ext-src`），不存在规则 C 的“多了的文件”混进 AOSP 镜像路径的问题。

### 6.5 在本框架基础上继续迭代的标准姿势

后续所有新特性（通知栏、锁屏、QS、音量、动画策略等）按统一五步演进：

1. **在 `:sysui_ext_features` 里定义契约**：`org.aosp.sysui.ext.features.<domain>/XxxEx.kt`，用 `interface` + `default` 原生行为 + `EMPTY`；状态输出用 `StateFlow`，动作输入用普通方法或参数数据类，不放 `Any?`、不放可变 `var` 字段、不放 `isOplusLogic`。
2. **在 `:sysui_ext_features_impl` 里写实现**：`org.aosp.sysui.ext.features.<domain>.impl/XxxExImpl.kt`，用 `@Inject constructor` 拉齐自己的协作者；订阅上游 Flow 用 `ExtLifecycleController` + `ExGroup` 管理生命周期（参考 `HelloExImpl`）；每个面板/View 一个实例的用 `@AssistedInject`（参考 `PanelGreetingEx`，模块 KSP 已配好）。
3. **绑定写进组合根 Module**：在 AOSP 组合根（或 `sysui_ext_product` 的 JVM 组合 Module）写 `@Provides`/`@Binds` 绑定接口到实现，作用域写在 Module 方法上（不要硬焊在类上，方便测试和多实例）。
4. **优先零 AOSP 改动，次选 DI 装配点一行包装，最后才用最小 CONV 行为钩子**：
   - 零改动方式：Flow 订阅、`@IntoSet`（如 `NotifFilter`/`NotifPromoter`/`NotifSectioner` + `Ordered`）、AOSP `ExtensionController.withDefault`、`CoreStartable` `@IntoMap @ClassKey`；
   - 必须触碰 AOSP 类时优先在对应 `@Provides` 方法返回处用 `CONV_MOD` 包一层 Decorator（业务类方法体不动）；
   - 若只能往宿主加钩子，构造器最多加一个 `XxxEx` 参数，且行为默认方法保持原路径（如 `if (!ex.onCustomEvent(...)) { 原逻辑 }`）。
5. **验证再提交**：写纯 JVM 单测 → 跑模块测试与冒烟 → 跑审计脚本 → 检查没有并发 Gradle 写同一仓库后再跑 AOSP 侧编译。

> **AOSP 协程 Dagger 注入口径（已核对本仓库源码）**：在 AOSP 桥接层（如 `HelloExAospBridgeModule`）可以把 AOSP `SysUICoroutinesModule`（`SystemUI-core/src/com/android/systemui/util/kotlin/SysUICoroutinesModule.kt`）提供的协程对象桥给扩展注入，真实可用的绑定包括 `@Background CoroutineContext`、`@Background CoroutineDispatcher`、`@UiBackground CoroutineDispatcher`、`@Application CoroutineScope`（Qualifier 在 `com.android.systemui.dagger.qualifiers` 包）。纯 JVM 模块看不到 AOSP Qualifier 时，照 `@HelloExDispatcher` 自定义窄 Qualifier 并在桥接模块适配即可。

---

## 7. Hello World 运行与构建验证实录（如实记录）

### 7.1 已通过的验证（均在最终落地模块或对应代码上实测）

**(A) 桌面 JVM 冒烟入口 `HelloWorldMain` 直接运行通过（退出码 0）**

执行方式：在 `:sysui_ext_product:run` Gradle 任务成功后，也使用编译产出的 class 目录在 `java` 下独立运行复核（退出码 0）：

```text
=== SysUI Ext Hello World (modernized OPPO pattern, zero DependencyEx) ===
[1] Native default (HelloEx.EMPTY) : Hello World
[2] Command via @Inject HelloEx   : HELLO, SYSTEMUI! (OPPO-MODERNIZED EX) #1
[3] Upstream Flow subscription   : HELLO, COMPOSE! (OPPO-MODERNIZED EX) #2
[4] Assisted per-host companion   : panel instances isolated, closed cleanly
[5] Lazy SKU startable filter     : flag=false instantiated=0; flag=true instantiated=1
[6] Lifecycle close() verified    : greeting frozen, post-close command rejected
ALL HELLO WORLD CHECKS PASSED
```

这 6 行覆盖了框架的全部核心承诺：
- `[1]` 不装 Dagger 时 `HelloEx.EMPTY` 给出原生 `"Hello World"`（中性默认）；
- `[2]` Dagger 绑定 `HelloEx`→`HelloExImpl` 后，同一宿主调用 `submit` 由扩展接管输出，且 `FeatureConfig` 的 `SHOUT` 标志生效（输出大写）；
- `[3]` 外部模拟上游 Flow（`GreetingBus.emit("Compose")`）直接驱动 `ExImpl` 内部协程订阅更新 `StateFlow`（序号递增到 `#2`），宿主类没有改任何方法体逻辑；
- `[4]` `@AssistedInject` 的 `PanelGreetingEx` 创建出各自独立、绑定不同宿主参数的两个实例，关闭正常；
- `[5]` `SkuFeatureStartable` 在 feature flag=false 时**从未被实例化**（计数 0），flag=true 时实例化一次，验证 OPPO `getCustomSystemUIServices` 惰性裁剪能力被完整保留；
- `[6]` `close()` 后 `StateFlow` 冻结且 `submit` 抛 `IllegalStateException`，生命周期终态干净。

**(B) 单元测试通过**

命令：
`./gradlew :sysui_ext_product:run :sysui_ext_product:test --no-daemon -Dorg.gradle.parallel=false --max-workers=2 --console=plain`（作为串行链首任务，退出码 0 并进入下一环）

结果（`sysui_ext_product/build/test-results/test/TEST-org.aosp.sysui.ext.product.HelloExFrameworkTest.xml`）：
- `tests=12`、`failures=0`、`errors=0`；
- 覆盖项：默认 `EMPTY` 行为、Dagger 单例身份与宿主只依赖接口、未 start 拒绝提交与 close 后终态禁止重启、注入 `FeatureConfig` 开关控制输出（无身份开关）、上游 Flow 订阅在 close 后取消订阅不再响应、多实例序列状态隔离、生命周期钩子 LIFO 顺序与关闭后立即执行、`ExGroup` 异常隔离与逆序关闭、强类型 Flag 与字符串源转换、StartableFilter 全部真值分支与惰性 `Provider.get()` 不调用、`@AssistedInject` 工厂实例隔离、`Ordered` 排序。

**(C) 审计脚本自测通过**

命令：`uv run pytest .agents/skills/systemui-oppo-ext-architecture/scripts/test_audit_ext_architecture.py -q` → **18 passed**。

**(D) AOSP SystemUI 侧 Dagger 与编译验证记录**

1. 在模块/包重命名**之前**（当时包名为初版命名，桥接结构、`HelloEx`→`HelloExImpl` 绑定与 `CoreStartable` Map 完全相同）已两次完整通过 `:SystemUI-application` 的真实 KSP Dagger + Kotlin + Java 编译链：
   - 命令 `./gradlew.bat :SystemUI-application:compileDebugKotlin :SystemUI-application:compileDebugJavaWithJavac` → `BUILD SUCCESSFUL in 1m 2s`（137 tasks，含 `SystemUI-core` 编译链全绿）；
   - 严格串行复核 `./gradlew.bat ... --no-daemon -Dorg.gradle.parallel=false --max-workers=1` → `BUILD SUCCESSFUL in 10m 1s`（137 tasks 全过，包括 `SystemUI-core:compileDebugJavaWithJavac`、`bundleLibCompileToJarDebug`、`SystemUI-application:kspDebugKotlin`、`compileDebugKotlin`、`compileDebugJavaWithJavac`）。
   - 当时的 `DaggerHelloAospExtCheckComponent.java` 生成物明确包含 `HelloExImpl` 构造注入及 `singletonMap(HelloWorldCoreStartable.class, ...)` 类型的 `Map<Class<?>, Provider<CoreStartable>>`；
   - 对该次生成字节码做了真实运行期断言（直接 `java` 加载编译产物运行验证类），输出：
     ```text
     MAP_SIZE=1
     AFTER_START=Hello World
     AFTER_BOOT_COMPLETED=Hello, BootCompletedUser! (OPPO-modernized Ex) #1
     SAME_SINGLETON_STATE=true
     DUMP=HelloWorldCoreStartable: greeting=Hello, BootCompletedUser! (OPPO-modernized Ex) #1
     AOSP_DAGGER_CORESTARTABLE_RUNTIME_OK
     ```
     这证明了生成的 AOSP `CoreStartable` Map 实例与 `helloEx()` 是同一个 `@SysUISingleton` 对象，`onBootCompleted` 能驱动其 `StateFlow`，`dump` 也正常。
2. **包/模块重命名后的最后一次 AOSP 侧增量构建未完成（如实说明）**：
   - 按用户要求把模块重命名为正式迭代名称后，AOSP `ext-src` 三个桥接文件的 import 已同步更新为新包；
   - 在运行 `gradlew.bat` 复核时，多次遭遇本机**另一个并发 Gradle 构建（非本脚本启动的 9.4.1/IDE 或残留守护进程）同时清理/重编 `SystemUI-core/build`**：典型现象是打包 `bundleLibCompileToJarDebug` 时报某个 `.class` 路径不存在，而命令结束后该 `.class` 确实不在磁盘上；以及跳过上游任务导致 KSP 读不到尚未生成的上游类；
   - 为避免在并发写目录的情况下反复触发 10 分钟级全量重编影响用户，已执行 `gradlew.bat --stop` 清理本 9.5.0 Wrapper 守护进程并停止重试。因此：**重命名后的纯 JVM 编译/运行/12 单测已全部通过；重命名后的 AOSP `:SystemUI-application` KSP 复编尚未完整跑完**。
   - 一键复跑（请确认没有 Android Studio/其他 Gradle 正在构建本仓库后再执行）：
     ```bash
     ./gradlew.bat :SystemUI-application:compileDebugJavaWithJavac --no-daemon
     uv run python .agents/skills/systemui-oppo-ext-architecture/scripts/verify_aosp_hello_runtime.py
     ```
     `verify_aosp_hello_runtime.py` 脚本已更新为最新模块与包路径，复编通过后直接执行即可验证真实 AOSP 编译图的运行期行为。
3. **未做整 APK 打包与设备运行验证（如实说明）**：本次未运行 `:app:assembleDebug`，未在模拟器或实体设备上安装运行 SystemUI；`HelloWorldCoreStartable` 刻意未挂进生产 `ReferenceSysUIComponent`，因此即使日常构建安装 APK，该示例也不会随系统启动。

---

## 8. 审计工具与真实仓库扫描结果

### 8.1 工具位置与运行方式

- 架构与 CONV 红线审计：`.agents/skills/systemui-oppo-ext-architecture/scripts/audit_ext_architecture.py`
  - 纯标准库 Python（兼容 3.11+），从 `tools/check_source_alignment.py` 文本中正则提取 `SOURCE_MAPPINGS`（不执行外部脚本、不硬编码镜像目录列表），逐文件用自写的保行号注释剥离器与字符串字面量掩码器消除注释和字符串误报；
  - 支持 `--strict`、`--format json`、`--paths`、`--config` 及命令行白名单参数；
  - 规则涵盖 CONV 配对/XML 注释格式（`CONV001`/`CONV003`）、镜像外扩展引用无 CONV（`CONV002`）、AOSP 引用 `Impl`/`com.oplus`（`EXT001`）、`DependencyEx`/`createDependencyEx`/`sDependency`/`isOplusLogic`（`EXT002`）、Gradle 依赖倒置（`EXT004`）、上帝接口与可变字段（`EXT005`/`EXT012`）、`Any?` 容器与强转判型（`EXT008`/`EXT009`）、包洗白（`EXT011`）、字段装配风暴（`EXT013`）、平行 SystemUI 子图提醒（`EXT014`），并保留了显式 `--product-component` 参数供临时审计遗留平行图的 Module 差集（`DAGGER101`）。
- AOSP 编译图运行期验证脚本：`.agents/skills/systemui-oppo-ext-architecture/scripts/verify_aosp_hello_runtime.py`（自身不启动 Gradle，避免并发写 `build/`）。

### 8.2 在本仓库真实工作区的扫描结果（重要发现）

运行 `audit_ext_architecture.py`：
- **本次新增的 5 个 `sysui_ext_*` 模块、`SystemUI-application/ext-src/` 文件：0 ERROR、0 WARN**；
- 工具顺带抓到了工作区里此前未提交的 `shade-layout-addon` WIP 中的真实问题（**本次未改动这些文件**，交由作者决定修复时机）：
  1. **`CONV_ADD` 未闭合（`CONV001` ERROR，3 条）**：`SystemUI-core/src/com/android/systemui/shade/NotificationsQSContainerController.kt:88` 的 `// CONV_ADD BEGIN: shade-layout-addon` 包住构造参数（`:89`）后，下一行 `:90` 直接是 `) : ViewController...` 关闭构造器，**漏写了对应的 `// CONV_ADD END`**，导致后面的 `:328`、`:343` 两个 CONV 块被报嵌套。修复方式很明确：在 `:89` 参数行之后、`:90` 闭合括号之前补上 `// CONV_ADD END`；
  2. **无类型 `Any?` 容器（`EXT008` WARN，2 条）**：`addon_interface/.../ShadeLayoutAddon.kt:68` 与 `ShadeNotificationActionsAddon.kt:53` 的 `container: Any?`。

---

## 9. AOSP QPR / 大版本升级手册

1. **先对齐、后打标（ADR 0004 铁律）**：
   先通过 `tools/sync_aosp_qpr.py` / 对齐脚本把 AOSP 源码与资源同步到 `MISSING/MISPLACED/EXTRA` 和 `RES-*` 全 0，再处理 CONV 标记；绝不在有漏/多/错位文件时动 AOSP 源码。
2. **本框架天然降低升级面**：
   - 扩展逻辑、Flow 订阅、协程取消和状态都在独立模块里，上游 AOSP 方法体重写只要不改变它依赖的上游接口/Flow 语义，扩展代码几乎不动；
   - 不需同步维护 200 行的平行 `ProductSysUIComponent` Module 列表；
   - 少数 AOSP 装配点改动（如组合根一行 Module、`@Provides` 返回处一行 Decorator）都有严格 CONV 块，可用审计脚本检查配对，并与 `check_source_alignment.py` 的 MODIFIED 清单逐条对账。
3. **对 Hook 做“语义级”复核而非只看标记行是否保留**：
   若上游在 Hook 调用之后新增了安全、记账或资源释放逻辑，重点检查扩展是否早退跳过了它；能在上游方法返回之后用 Flow 后置响应的，绝不放在上游方法之前早退。
4. **串行构建验证清单（执行前关闭其他 Gradle/IDE 构建）**：
   ```bash
   uv run python tools/check_source_alignment.py --strict --summary --aosp-root <AOSP_ROOT>
   ./gradlew :sysui_ext_product:test :sysui_ext_product:run --no-daemon
   uv run pytest .agents/skills/systemui-oppo-ext-architecture/scripts/test_audit_ext_architecture.py -q
   uv run python .agents/skills/systemui-oppo-ext-architecture/scripts/audit_ext_architecture.py
   ./gradlew :SystemUI-application:compileDebugJavaWithJavac :app:assembleDebug --no-daemon
   uv run python .agents/skills/systemui-oppo-ext-architecture/scripts/verify_aosp_hello_runtime.py
   uv run python tools/check_aconfig_jarjar_references.py --apk app/build/outputs/apk/debug/app-debug.apk
   ```

---

## 10. 建议的 ADR 草案（待用户拍板后再正式入库，本次不擅自改 `AGENTS.md` 与 ADR 索引）

> 以下仅为决策提案草稿。若用户认可，可另存为 `docs/adr/0009-sysui-ext-extension-framework.md` 并更新 ADR 索引。

- **标题**：系统级定制统一采用 SysUI Ext Framework（现代响应式 `Ex` + 单 Dagger 组合根），禁用服务定位器与平行 Dagger 大图
- **状态**：提议中（Proposed）
- **背景**：旧 `DependencyEx` 与 `Dependency.sDependency` 静态查找、OPPO 平行双 Dagger 图、方法体散点 `mExt` 织入以及早期纯 `Spec`/`Optional` 被动策略方案均存在长期维护与 QPR 升级困难；本仓库已落地 `sysui_ext_*` 五个模块与非镜像 `ext-src` 源码根作为正式迭代载体。
- **决策**：
  1. 新增 SystemUI 定制优先采用本框架五种模块/非镜像目录结构；扩展契约用 `interface` + default 原生行为 + `EMPTY` + `StateFlow` 状态输出，生命周期用 `ExtLifecycle`（`AutoCloseable`）；
  2. 禁用 `DependencyEx`、任何形式的静态 `sDependency` 服务定位器和换皮 `Map<Class, Provider>` 全局查找；禁用平行复制完整 SystemUI `SysUIComponent` 的 Dagger 大图；
  3. 禁用 `Any?` 容器与 `isOplusLogic` 身份分支；每宿主实例扩展用 `@AssistedInject` 强类型参数；后台启动项通过 `@IntoMap @ClassKey` `CoreStartable` 接入；SKU 差异用 `StartableFilter` 在实例化前过滤；
  4. 自写扩展源码一律放非镜像模块目录或 `ext-src`，不进 `SystemUI-*/src` 镜像路径；必须触碰 AOSP 类时按 ADR 0004 打完整 CONV 标记；
  5. 合并门禁接入 `audit_ext_architecture.py`（最终目标全仓 `--strict` 零告警），构建纪律要求同一时刻只有一个 Gradle 写本仓库。
- **权衡**：需要为每个复杂特性设计窄接口契约（初期比随手写 `mExt` 多花一点设计时间）；换来的是 AOSP 镜像改动面大幅缩小、依赖关系编译期可见、单测可在纯 JVM 秒级完成。

---

## 11. 本次交付文件清单与保护用户工作的声明

- **框架代码（全新独立目录，未改任何 AOSP 镜像 `.kt`/`.java`/XML）**：
  `sysui_ext_api/`、`sysui_ext_runtime/`、`sysui_ext_features/`、`sysui_ext_features_impl/`、`sysui_ext_product/`（含各自 `build.gradle.kts`、源码与测试）；
- **AOSP 侧非镜像桥接源码（全新目录）**：
  `SystemUI-application/ext-src/org/aosp/sysui/ext/bridge/{HelloWorldCoreStartable.kt, HelloExAospBridgeModule.kt, HelloAospExtCheckComponent.kt}`；
- **改动的现有文件（仅 3 处非源码镜像文件，追加式或精准字符串修改）**：
  - `settings.gradle.kts`：末尾追加 5 个新模块 include（保留现有所有 include，包括未提交的 `addon_*`）；
  - `SystemUI-application/build.gradle.kts`：保留原 `src` 行不动，追加 `ext-src` `directories.add` 与新模块 `implementation` 依赖；
  - `docs/README.md`：Maintained knowledge 下追加本文与 Skill 索引一行；
- **文档与 Skill**：
  - 本文 `docs/architecture/2026-12-24-oppo-sysui-decoupling-and-ext-framework.md`；
  - `.agents/skills/systemui-oppo-ext-architecture/`（`SKILL.md`、`references/` 3 份手册、`scripts/audit_ext_architecture.py` 及单测、`scripts/verify_aosp_hello_runtime.py`、`assets/architecture-audit.example.json`）。
- **未触碰的进行中的工作**：工作区原有的 `addon_*` 模块、`ReferenceSysUIComponent.java`（保留其原有 `AddonDaggerModule` 改动且不含 `sysui_ext`）、`SystemUIApplicationImpl.java`、`AndroidManifest.xml` 及其他未提交改动均未回滚、未覆盖。提交时按用户“提交 commit 全部”的指示将当前工作区全部内容一并入库。
