# OPPO SystemUI 解耦架构证据图谱与老化档案（参考）

> 取证对象：`D:\code\oppo\jadx-output\SystemUI`（APK `package=com.android.systemui`，`versionName=17.99.02.1020`，`compileSdkVersion=37`，`versionCode=179902`）。
> AOSP 官方对照：`android.googlesource.com/platform/frameworks/base` 的 `android17-release` / `android16-release` 分支，以及本仓库 QPR2 源码。
> 读取通道：本机 DLP 透明加密下，`read`/`cat` 对反编译文件常返回 `%TSD-Header-###%` 密文；本档案数据均由 Python `open` 与已验证明文的 `rg` 获取。
> 反编译边界：JADX 输出 `.java` 共 44,186 个文件（大量 `Foo$1.java`、`$$ExternalSyntheticLambda` 独立文件）；Dagger 的 `@Module`/`@Provides`/`@Binds`/`@Component` 为 CLASS retention，DEX 中不可见，故绑定关系以生成的 `*_Factory`、`Dagger*` 组件的 `DelegateFactory.setDelegate`/`SwitchingProvider`/`new XxxImpl` 行号实证；少数复杂方法体（如 `getCustomSystemUIServices`）按 JADX 保留的 bytecode 注释逐分支还原。

## 1. 量化画像（注意分母）

| 指标 | 数值 | 说明 |
|---|---:|---|
| `sources/com/android/systemui` 全部 `.java` 文件 | 17,420 | 含匿名内部类与 R8 synthetic 文件 |
| 其中主类文件（文件名不含 `$`，排除 `R`） | **7,044** | 衡量 AOSP 主类被改渗透率的分母 |
| 7,044 主类中含 `Oplus`（忽略大小写）/`DependencyEx`/`Ex`/`Ext` 标识符 | **1,224（17.4%）** | 530 个（7.5%）直接 `import com.oplus.*` |
| `com/android/keyguard` 主类（124 个）含扩展标记 | **42（33.9%）** | |
| `com/android/wm/shell` 主类（1,539 个）含扩展标记 | **224（14.6%）** | WM Shell 也被侵入 |
| AOSP 包内 `*Ex.java`（`com/android` 下） | **260** | 242 在 `com.android.systemui`，18 在 `com.android.keyguard`；另有 `*ExKt` 共约 305 个 `*Ex`/`*ExKt` |
| 260 个 `*Ex.java` 的声明形态 | interface **48**、abstract class **27**、普通 class **185** | 普通类里约 173 个是默认返回桩/基类，但也有误放进去的真实现与聚合器 |
| `AOSP` 主类调用 `DependencyEx.sDependency` | **160 个主类** | `getDependency` 131 个文件、`createNewInstance` 38 个文件（有重叠）；全树（含内部类文件）调用更多 |
| Dagger CoreStartable Map 条目 | AOSP Reference **178** vs Oplus **225** | `DaggerReferenceGlobalRootComponent` vs `DaggerOplusReferenceGlobalRootComponent` |
| `OplusDependencyImpl` 手工注册 provider | **约 66 项**（`mProviders.put`） | 另有二级注册 `OplusNotificationDependencyEx.startOplus(mProviders)` |
| 布局 XML 直接写 `<com.oplus...>` 标签 | **270 个**（layout XML 总数约 1,197） | `status_bar.xml`、`qs_panel.xml`、`super_notification_shade.xml` 等原入口布局内部被换类 |
| `FeatureOption.java` | **5,645 行** | `com.oplusos.systemui.common.feature` 下共 16 个主 `*FeatureOption` 类 |
| `com/oplus` 目录 `.java` 文件数 | **10,328** | `com.oplus.systemui` 占 7,923 |

为什么“import `com.oplus` 只有 3.34%（非 Dagger 生成类 582/17,420）”会严重低估侵入度：
1. 242 个 `*Ex` 放在 `com.android.systemui` 包内，AOSP 类同包或父包引用不算 `import com.oplus`；
2. 一个核心类（如 `NotificationPanelViewController.java`）内部被插入上百行 `mExt`/`DependencyEx` 调用，按文件数只算 1 个；
3. 270 个 XML 直接换掉 View 类名，根本不体现在 Java import 里。

## 2. AOSP 原生就有的官方扩展缝 vs OPPO 私有改动（必须分清）

### 2.1 AOSP 官方扩展缝（OPPO 直接沿用，且本仓库纯净 QPR2 已具备）
1. **AppComponentFactory 抽象缝**：AOSP `SystemUIAppComponentFactoryBase`（本仓库 `SystemUI-core/src/com/android/systemui/SystemUIAppComponentFactoryBase.kt:46,61`）：
   - `final instantiate*` 调非 final `instantiate*Compat`；Activity/Service/Receiver 查 `ContextComponentResolver` 四张 Creator Map，查不到再反射无参构造；Provider 走 `ApplicationContextInitializer`/`ContentProviderContextInitializer` 回调并在 `attachInfo` 阶段通过反射调用 `SysUIComponent.inject(providerClass)` 方法；Application 走 `mContextAvailableCallback`。
   - `protected abstract fun createSystemUIInitializer(context: Context): SystemUIInitializer` 留给厂商实现。
2. **SystemUIInitializer 模板缝**：AOSP `SystemUIInitializer`（本仓库 `SystemUI-core/src/com/android/systemui/SystemUIInitializer.java:44-136`）：
   - `protected abstract GlobalRootComponent.Builder getGlobalRootComponentBuilder()`（`:58`）与默认 identity 的 `prepareSysUIComponentBuilder(builder)`（`:64`）；
   - AOSP 默认实现 `SystemUIInitializerImpl`（本仓库 `SystemUI-application/src/com/android/systemui/SystemUIInitializerImpl.kt:26-29`）仅返回 `DaggerReferenceGlobalRootComponent.builder()`。
3. **GlobalRootComponent / SysUIComponent 变体缝**：
   - AOSP `GlobalRootComponent.java:32-38` Javadoc 明示：基类不加 `@Component`（避免代码膨胀），参考 `ReferenceGlobalRootComponent`；
   - AOSP `SysUIComponent.java:71-77` Javadoc 原文：**“Do not use this directly. Instead, extend it for your own variant's implementation. You will need to copy the included modules.”**
   - Java 协变 Builder 返回类型产生 `/* synthetic */` 桥接方法是 Java 类型系统正常产物（如 OPPO `OplusReferenceGlobalRootComponent.java:42`、`OplusReferenceSysUIComponent.java:28-135`）。
4. **Application 构建目标拆分与 CoreStartable 拓扑启动**：
   - `application.SystemUIApplication` 抽象类是 AOSP 17 官方拆分（官方注释：“Split into interface and implementation so that SysUI initialization can be in a separate build target...”），本仓库 `SystemUIApplicationImpl.java:150` 用原生 `mContextAvailableCallback.onContextAvailable(this)`；
   - `CoreStartable`（`SystemUI-core/pods/src/api/CoreStartable.kt`）`@Binds @IntoMap @ClassKey` + `@Dependencies` + `getStartableDependencies()` 拓扑排序 + `InitController.addPostInitTask` + `config_systemUIVendorServiceComponent` 字符串资源缝（无参反射 vendor 类）都是 AOSP 原生机制。
5. **AOSP 原生插件机制**：`@ProvidesInterface(action=..., version=...)`、`@DependsOn`、`@Requirements`、`@Requires`、`@ProtectedReturn`（`PluginProtector` 代理兜底）、`PluginManager` + `queryIntentServices` + 包权限 `com.android.systemui.permission.PLUGIN`。
   - 反直觉点：Manifest 里 `<service android:name="...OplusSeparateQSPluginImpl">` 只是借 `<service>` 标签给 PackageManager 做 intent-filter 索引广告；实现类 `implements OplusSeparateQSPlugin` 而非继承 `android.app.Service`（`OplusSeparateQSPluginImpl.java:63`，Manifest `resources/AndroidManifest.xml:999-1006`）。不能对它 `bindService`！

### 2.2 OPPO 私有直改与加塞（不是 AOSP 原生）
- `SysUIComponent.java:81` 增加 `DependencyEx createDependencyEx()`；`SystemUIInitializer.java:510` 在 `Dependency.setInstance` 后立即 `this.mSysUIComponent.createDependencyEx().start()`。
- `SystemUIApplicationImpl`（OPPO 版 `sources/com/android/systemui/application/impl/SystemUIApplicationImpl.java`）：
  - 构造器 `new OplusSystemUIApplicationEx()`、`speedupSystemUIIfNeeded`、`WorkDispatch.init()`（`:75-79`）；
  - `onCreate` 里 `OplusSystemUIApplicationUtils.onCreateStep1/2/3/5` 穿插（`:155,159,250,259`），其中 `onCreateStep5` 在 Application 提前调 `startSystemUserServicesIfNeeded()`，Service 再幂等兜底；
  - `onConfigurationChanged` 强提线程优先级 `-20`/`-10`（`:129-148`）；
  - `startSystemUserServicesIfNeeded`（`:374-385`）用 `mSystemUIApplicationEx.getCustomSystemUIServices(...)` 过滤 `getStartables()`；
  - `attachBaseContext` 只有 `super`（`:110-112`），把 DI 触发推迟到 `onCreate`（Provider 若更早触发回调则靠 `systemUIInitializer` 静态缓存只建一次，`SystemUIAppComponentFactoryBase.java:82-90`）。
- `SystemUIService`（OPPO 版）：`onBind` 返回 `OplusSystemUiManagerEx.getBinder()` 的 Messenger Binder（`:74-76`），`onCreate` 调 `initComponentAfterStartingServices()`（`:82`），`CentralSurfacesImpl.start()` 里调 `initComponentBeforeStartingServices()`（`CentralSurfacesImpl.java:1970`）——把全局初始化绑死在核心 AOSP Startable 的启动点。

## 3. OPPO 各解耦机制拆解

### 3.1 入口与双 Dagger 图（平行图）
- Manifest `resources/AndroidManifest.xml:404`：`android:appComponentFactory="com.oplus.systemui.OplusSystemUIAppComponentFactory"`，Application `android:name` 仍是 `.application.impl.SystemUIApplicationImpl`（`:392`）。
- `OplusSystemUIAppComponentFactory.java:11-17` 只有 18 行：init `FeatureOption`、`ObserverDispatcher`，返回 `OplusSystemUIInitializerImpl`；`OplusSystemUIInitializerImpl.java:16-18` 返回 `new DaggerOplusReferenceGlobalRootComponent.Builder()`（仅重写 `getGlobalRootComponentBuilder`，未重写 `prepareSysUIComponentBuilder`）。
- 两套生成图同时打进 APK：
  - AOSP `DaggerReferenceGlobalRootComponent`（178 Startables）也编译进了 APK，唯一使用者是 `SystemUIInitializerImpl.java:16`，而 `SystemUIInitializerImpl` 在 OPPO 包里没有被实例化——它作为编译期对照/回退保留；
  - OPPO `DaggerOplusReferenceGlobalRootComponent`（225 Startables）被 Manifest 链路选用。
- 代价：任何 AOSP 镜像类构造器加 `Ex` 参数，`Reference` 图也必须提供默认 `ModuleEx` 桩绑定才能编译；`ModuleEx` 与 `ModuleExImpl` 分别列在两个并列子组件的 `modules` 列表里，**不是父子组件覆盖**（实测本仓库 Dagger 2.59 + `useBindingGraphFix=ENABLED` 下父子同 key 会报 `[Dagger/DuplicateBindings]`）。

### 3.2 成对 `*ModuleEx` / `*ModuleExImpl` 与接口 `Ex`（OPPO 最值得肯定的部分）
**正面标杆：`CurrentTilesInteractorEx`（案例 9A）**
- 接口：`sources/com/android/systemui/qs/pipeline/domain/interactor/CurrentTilesInteractorEx.java:10`：
  - `default` 方法全部给中性原行为（`filterTileSpec` 返 `false` `:23`、`interceptPrependDefault` 返 `false` `:27`、`isNeedTileCollection` 返 `true` `:31`、`keepNotInstalledTileSpecs` 返 `true` `:35`、`mapperTileSpecs` 返 `null` `:39`、`storeTileSpecs` 空实现 `:43`）；
  - `Companion.EMPTY` 单例（`:16-20`，实现于 `CurrentTilesInteractorEx$Companion$EMPTY$1.java:9`）。
- 默认 Module：`QSPipelineModuleEx.java:14-16` 提供 `CurrentTilesInteractorEx.Companion.getEMPTY()`（被 `DaggerReferenceGlobalRootComponent.java:16171` 调用）。
- 实现 Module：`com/oplus/systemui/qs/pipeline/dagger/QSPipelineModuleExImpl.java:15-16` 把 `CurrentTilesInteractorExImpl` 向上转型返回（被 `DaggerOplusReferenceGlobalRootComponent.java:20283` 调用）。
- Impl：`CurrentTilesInteractorExImpl.java:85-90` 构造注入 `Map<String, Provider> filters, Map<String, Provider> mappers`（策略 Map）+ `ProcessWrapper` + `SecureSettings`；私有 Settings 键 `OPLUS_SETTING = "oplus_sysui_qs_tiles"`（`:35,150-156`）**不污染 AOSP `sysui_qs_tiles`**，回退互不覆盖。
- 其他成对例子：`CentralSurfacesModuleEx.java:16-17`（默认 `new OplusCentralSurfacesEx()`） vs `CentralSurfacesModuleExImpl.java:19`（返回注入的 `OplusCentralSurfacesExImpl`），Oplus Dagger 证据 `DaggerOplus...:20933` 与 `DelegateFactory.setDelegate` `:30084`（Keyguard）/`:20933` 等。

### 3.3 `Ex` 的五种真实形态
1. **纯空桩类**（只为默认 Dagger 图编译过）：`DependencyEx.java`（49 行，`getDependency` 甚至 `return cls` 原样返回 Class 对象，`:46-48`）、`OplusUtilsEx.java`（18 行，`isOplusLogic()=false`、`useMediaResumption()=true`）。
2. **`interface + default` + `EMPTY`**（质量最高，如 `CurrentTilesInteractorEx`）。260 个 `*Ex` 里 interface 只占 48 个，占比偏低。
3. **非抽象基类 + 默认 `new` 子 Ex + 子类 `by lazy` 重写 getter**（`OplusKeyguardDependencyEx.java` 2,249 行、`OplusQuickSettingsEx.java` 483 行挂 14 个子 `lazy` 子 Ex）：产生“影子默认实例”风险——基类字段初始化已经 `new` 了默认子 Ex，若代码读到基类字段而非被重写的 getter，就拿到另一套实例导致状态不同步。
4. **纯接口 `I*` + `@Binds`（DelegateFactory）**：`ISysUiCustom`、`IKeyguardStyleClockController` 等。
5. **直接把 OPPO 实现类/辅助类塞进 `com.android.systemui` 包路径**（包洗白）：如 `sources/com/android/systemui/animation/OplusActivityTransitionAnimatorExImpl.java`、`theme/ThemeOverlayControllerExImpl.java`、`application/impl/OplusSystemUIApplicationEx.java`、`OplusSystemUIApplicationUtils.java`。
- 命名失控：后缀混用 `Ex`/`Ext`、`Impl`/`Imp`/`ExImp`/`ExImpl`，甚至拼写事故 `NavigationBarGestureUpExlmpl`（小写 L）；包名残留历史错误 `src.com.oplus.systemui.keyboardshortcuts...`（`sources/src/` 下 3 个文件）和 `oplusos.systemui...`（漏 `com.`）。
- `by lazy` 大量使用：至少 58 个文件、259 处 `LazyKt__LazyJVMKt.lazy`。
- `*ExKt` 顶层函数 facade（如 `SensorPrivacyToggleTile.java:79` 调 `OplusQuickSettingsExKt.postQSRunnableUnlockDevice(...)`）：看似不 import `com.oplus`，实则静态耦合了 OPPO 工具方法。

### 3.4 `DependencyEx` 静态服务定位器（本框架明确禁用，理解原理只为读懂 OPPO 代码）
- 基类 `sources/com/android/systemui/DependencyEx.java`：`public static DependencyEx sDependency`（`:8`），`start()` 调 `setInstance(this)`（`:42-44`），提供 `getDependency(Class)` 与 `createNewInstance(Class)`。
- 实现 `com/oplus/systemui/OplusDependencyImpl.java`：
  - 持有 `ConcurrentHashMap mDependencies` 缓存与 `ArrayMap mProviders`（`:117,159`）；
  - `start()`（`:216-933`）手工 `put` 约 66 个 key；一部分 value 用内部类匿名 `new XxxExImpl(context)` 直接 new（`:236-258` 等），另一部分通过 `OplusDependencyImpl_MembersInjector` 把 Dagger `Lazy` 字段注入进 `OplusDependencyImpl` 再从 `mProviders` 返回（`DaggerOplus...:9389-9391` 构造、`:9984-10051` 成员注入）——**Dagger `Lazy` 与手工 `new` 混在同一个 Map 里**，这就是它必须自己再用 `ConcurrentHashMap` 做第二层缓存的原因，也正是“影子单例与 Dagger 单例不一致”的根源；
  - `getDependency(Class)`（`:936-940`）懒创建 + `putIfAbsent` 缓存；未注册时抛 `IllegalArgumentException("Unsupported dependency ...")`（`:186-199`），运行期才炸，无编译期检查。
- 好处（它为什么存在）：非 Dagger 管理的 View、数据模型内部、不想改构造器签名时，一行静态代码就能拉取依赖。
- 致命老化点：全局可变静态状态、隐藏依赖（构造签名看不到真实依赖 20 个 Ex）、初始化时序依赖（`SystemUIInitializer:510` 之前访问风险）、生命周期不受 scope 回收、单测必须改全局静态、key 注册靠人肉同步 Map。

### 3.5 `mExt` 织入与 `BaseBinder`/`makeEx()` 伴生状态
- 构造器注入一个 `mExt`：典型 `NotificationPanelViewController`（`mExt` 字段 `:276`，构造签名 `:1555` 极长，`:1667` 赋值，文件内 `mExt.` 调用遍布触摸、展开、动画、fling，如 `:525,600,673,748,1062,1346,2405,3094`），基类 `NotificationPanelViewControllerEx.java` 432 行默认返回入参或 false。
- 非 Dagger View 懒创建 + bind：`ScrimView.getExt()`（`ScrimView.java:106-113`）`DependencyEx.sDependency.createNewInstance(ScrimViewEx.class)` 后 `bindScrimView(this)`；`StatusBarIconView` 用内部 `Supplier`（`:109-118`）持有 `OplusStatusBarIconViewEx mStub`。
- 不可继承模型挂伴生对象 `BaseBinder`：
  - 接口 `com/oplusos/systemui/common/BaseBinder.java:7-15`（`getBase`/`setBase(Object)`/`bind$1`）；
  - `PipelineEntry.java:16,82-90`（`makeEx()` 调 `DependencyEx.createNewInstance` 再强转 `OplusListEntryExImpl` 调 `bind$1(this)`）、`NotificationEntry.java:63,141,376-384`（AOSP 上游 `NotificationEntry` 是 `final class`，本仓库也是 `final`，OPPO 不能继承就挂 `mNotificationEntryEx`）、`ViewState.java:66-67,511-518`、`ExpandableViewState.java:44,63-65,115-122`（`beforeApplyToView` 插在 `super.applyToView` 前）。
- `instanceof Impl` 与直接引用 Impl 常量：`KeyguardViewMediator.java:169` import `OplusKeyguardViewMediatorExImpl`、`:455` `instanceof`；`NotificationPanelViewController.java:196` import Impl，`:525` `isOplusLogic()`，`:2328,2463,2757,3061,3117` 多处 `instanceof NotificationPanelViewControllerExImp`；`NotificationShadeWindowControllerImpl.java:246,419,678` 连日志 TAG 都引用 `OplusNotificationShadeWindowControllerExImpl.SHADE_TOP_UI_TAG`。

### 3.6 子系统平行替代与继承倒置（四种形态对比）
- **平行接口替代（干净面）**：`VolumeDialog` 原生是 `@ProvidesInterface` 插件接口（`com/android/systemui/plugins/VolumeDialog.java:10`）；`VolumeDialogComponent` 用 AOSP `ExtensionController` `.withPlugin(VolumeDialog.class).withDefault(...)` 挂默认实现（`:69-79`）；`OplusVolumeDialogImpl.java:98` 独立 1,571 行实现接口而不继承 AOSP Dialog 类。
  - 硬伤：给 `VolumeDialogComponent` 构造器加了第 9 参（`:58`），且 `VolumeModuleExImpl.java:135-223` 在 `provideVolumeDialog` 里连续几十行给 `OplusVolumeDialogImpl` 的 public 字段直接赋值（`mHandler`/`mRows`/`mContext`/`mController`...）。
- **继承替代**：`OplusVolumeUI extends VolumeUI`（`OplusVolumeUI.java:17`）。
- **接口平行实现 + XML 换根 + Dagger `requireViewById` 桥**：
  - QS：`qs_panel.xml:2` 根换成 `OplusQSContainerImpl`（`:31` 直接 `extends FrameLayout` 实现 `IQSContainerImpl`，不继承 `QSContainerImpl`）；`QSComponentModuleExImpl.java:71-81` `view.requireViewById(R.id.quick_settings_container)` 强转返回。
  - 但 AOSP `QSImpl.java` 被改得直接 import 并强转 Oplus 类（`QSImpl.java:258,263,282,515` `((OplusQSContainerImpl) ...)`、`((OplusQSCustomizerController) ...)`），另有 `OplusQSImpl extends QSImpl`（`OplusQSImpl.java:67`）——形成“XML ↔ `QSImpl` 强转 ↔ `QSComponentModuleExImpl` ↔ Oplus Controller”四角循环耦合。
- **父类倒置（耦合最深之一）**：AOSP `NavigationBarView.java:94` 被改成 `extends OplusBaseNavigationBarView`（`OplusBaseNavigationBarView.java:9` 继承 `FrameLayout`），然后布局 `navigation_bar.xml:2` 又声明子类 `OplusNavigationBarView`（`:48 extends NavigationBarView`）！删掉 Oplus 模块，AOSP `NavigationBarView` 连编译都过不去。

### 3.7 业务域四梯队（升级 AOSP 痛苦度排序）
1. **第一梯队（改骨架最深，每次 QPR/大版本手工三路合并）**：Shade 面板与窗口控制流（`NotificationPanelViewController`/`ShadeControllerImpl`/`NotificationShadeWindowControllerImpl`/`NotificationShadeWindowViewController`）、Keyguard 中枢（`KeyguardViewMediator`/`KeyguardModule.java:58` `@Provides` 签名被加 `OplusKeyguardViewMediatorEx`/`IOplusKeyguardAppearAnimController`/`WindowManagerOcclusionManager` 等参数、`KeyguardSecurityContainerController`）、`CentralSurfacesImpl`（直接 import 20+ `com.oplus` 类与 `FeatureOption`，字段 `mCentralSurfacesEx` 等）。
2. **第二梯队（硬继承/硬强转 + 布局根换类）**：QS 经典容器（`qs` 97/588 主类含扩展标记）、NavigationBar（`navigationbar` 34/62 主类 = 54.8%，含父类倒置）、通知 Stack/Row（`NotificationStackScrollLayout` 换 `android.widget.OplusSpringOverScroller`（`:41,335,2473`），算法 `OplusStackScrollAlgorithmEx`/`OplusStackStateAnimatorEx` 通过 `DependencyEx` 注入（`:982,1020`），Controller 里 `isOplusCustomRow`/`getHasOplusLogic()` 分支（`NotificationStackScrollLayoutController.java:224,237`），`OplusDispatchDrawHook` 接口内嵌（`:303,666,1798,3773`），`NotifCoordinatorsImpl` 构造尾部插入 `NotificationSortEx.modifyOrderedSection` 和 `OplusNotifCoordinatorsEx.init`（`:74,77`）+ `OplusReferenceCoordinatorsModule` 子组件替换协调器工厂）。
3. **第三梯队（平行替换/插件接口替换，AOSP 本体改动相对少，但靠字段/ID 硬契约咬合）**：Volume（`volume` 主类含扩展标记约 15/234 = 6.4%，靠 Map 换实例 + `VolumeDialog` 接口实现 + `oplus_volume_dialog*.xml`，但 public 字段装配脆弱）、Media（`media_carousel.xml` 保留 `media_carousel_scroller` 与 `R.id.media_carousel` id，但把 `media_carousel` 内部换成平行 `LinearLayout` 子类 `OplusMediaCarouselView`，AOSP `MediaCarouselController.java:341` 调 `mediaCarouselControllerEx.initView(viewGroup)` 把初始化权移交 `Ex`，`mExt` 注入进 `MediaControlPanel`/`MediaViewController`）、Biometrics（`AuthController` 内嵌 `OplusAuthControllerEx`）。
4. **第四梯队（基本平行独立，最干净）**：PowerUI（`OplusPowerUI implements CoreStartable` 不继承 `PowerUI`，用 Dagger Map 注册）、Recents（`RecentsModule.java:13-24` 字符串类名反射 `config_recentsComponent` + `LauncherNotifyEx`/`SecondaryHomeServiceEx` 与 Launcher 通信）、Assist（`AssistManagerImpl extends AssistManagerEx` 小切口）。

### 3.8 `CoreStartable` Map 键治理问题与 SKU 过滤还原
- Oplus Map 225 项按类名排序；`OplusDependencyImpl` 键注册与类名过滤各自维护。
- Map 键反例（实测 `DaggerOplusReferenceGlobalRootComponent` 的 `mapBuilderNewMapBuilder.put` 列表）：
  - `OplusPowerUI.class`（`:32233`）、`OplusVolumeUI.class`（`:32236`）、`OplusToastUI.class`（`:32235`）、`OplusUsbUI.class`（`:32238`）、`OplusStorageNotification.class`（`:32202`）用的是**自己新类名做 key**，不是替换原 `PowerUI.class`/`VolumeUI.class` 键；
  - `StatusBarSignalPolicy.class`（`:32144`）与 `OplusStatusBarSignalPolicy.class`（`:32234`）**两个 key 同时出现在 Map 中**（全 Map 226 次 put、226 个唯一 key）——说明靠 Class 当 key 手工替换极易出现“两个同职能服务并存启动或漏禁 AOSP 原服务”的治理事故。
- `getCustomSystemUIServices` 字节码等价还原（`OplusSystemUIApplicationEx.java:45-136` 注释还原）：
  - 读 `R.array.config_customMadeSystemUIService`（`0x7f03005d`，当前只有 `com.oplus.systemui.opthreekey.dagger.OpThreekeyUI`）、`config_additionalSystemUIServiceComponents`（`0x7f030056`，当前为空数组）、`config_threeKeySystemUIService`（`0x7f13045f`，同 `OpThreekeyUI` 全名）；
  - 规则：`!inCustom` → 保留；`inCustom && inAdditional` → 保留；否则仅当 `FeatureOption.isOplusAlertSlider()` 为 true 且类名 == `config_threeKeySystemUIService` 时保留；否则剔除；
  - 剔除发生在 `startServicesIfNeeded` 遍历 `Provider.get()` 之前（`SystemUIApplicationImpl.java:382,514`），所以被剔除的 `OpThreekeyUI` **既不会实例化也不会 `start()`**，连 Dagger 依赖图都不建。这个“先过滤后实例化”的思想是好的，本框架 `DefaultStartableFilter` 保留了它。

### 3.9 插件、跨包加载、通信与“伪 Hook”辨析（避免误判）
1. **五大加载/协作形态**（不能把所有叫 Plugin 的东西都当成外部 DEX 插件）：
   - **A. 真·外部 APK 代码插件（经 AOSP `PluginManager`）**：非 debuggable 量产构建白名单极窄，`PluginActionManager` 只放行 `com.android.systemui` 与白名单包（`config_pluginAllowlist`），OPPO 场景实际收敛到独立包 **`com.oplus.systemui.plugins`**（`PluginInstance.java:48,216`）。代表：`SeedlingPlugin`（`@ProvidesInterface(action="com.android.systemui.action.OPLUS_PLUGIN_SEEDLING", version=1)`、`@DependsOn(SysUiStateController.class)`，`SeedlingPlugin.java:21-24`；`SeedlingPluginManager.java:1285` `addPluginListener(this, SeedlingPlugin.class, false)`）。
     - `OPlusPluginClassLoader`（`sources/com/android/systemui/shared/plugins/OPlusPluginClassLoader.java:16-41`）：`mPackages`（`com.android.systemui.common`、`log`、`plugin` 前缀）由宿主 `mBase` 加载；其余类**先由插件自己 `super.loadClass` 加载，找不到再回退 `mBase`**（与 AOSP `ClassLoaderFilter` 策略不同，`PluginInstance.java:215-228`）。宿主包名 `com.android.systemui` 直接返回宿主 ClassLoader（`:209-210`）——这就是包名含 `com.oplus.systemui.plugins` 前缀但编译进本 APK 的 `OplusSeparateQSPluginImpl` 走宿主 ClassLoader 的原因。
   - **B. APK 内模块借 AOSP `PluginManager` 管线解耦**：如 `OplusSeparateQSPluginImpl` 在自身 `onCreate`/`onDestroy` 内组装独立的 Dagger `SeparateQSComponent` 子图（`OplusSeparateQSPluginImpl.java:67`）并自持 `startables`（`:71`），销毁时释放子组件，不污染主单例图。但注意它不在 `PluginProtector.sFactories` 方法级保护名单里，异常主要靠进程级 `UncaughtExceptionPreHandlerManager`/`PluginExceptionHandler` 兜底。
   - **C. 绕过 `PluginManager` 的跨包代码加载（OPPO 自研另一套）**：`context.createPackageContext(pkg, 3)`（`CONTEXT_INCLUDE_CODE|CONTEXT_IGNORE_SECURITY`）拿目标包 ClassLoader + 反射 `getConstructor(Context,Context).newInstance`：
     - 锁屏 UI-Engine `com.oplus.uiengine`（`KeyguardPluginManager.java:36-37,155-217`，返回 `OplusKeyguardCtrl` 基类）与画报 `PictorialPluginManager`；
     - AOD 引擎（`AODPluginManager.java`，目标 `com.oplus.aod` / 主类 `com.oplus.aodimpl.AodManager`）；
     - 锁屏时钟样式插件库 `keyguardPluginLibrary_release`（外部包 `com.oplus.keyguard.clock.base`，入口类 `com.oplus.keyguard.KeyguardStylePluginProvider`，`KeyguardPlugin.java:194-278`）。
   - **D. 跨进程协作（AIDL/Binder/Messenger/ContentProvider/标准 `TileService`）**：不共享 ClassLoader，如 `SystemUiBRPluginService`（`com.oplus.br.service`）、`KeyguardStyleService`（AIDL `onCall(String, Bundle)`）、`TileStateController`（标准 `TileService` + Binder `DeathRecipient`）、`SeedlingCardProvider`（桥接外部插件 Context 内的 Provider）、副屏 `ISubSystemUiControl`/`ISecondarySystemUiProxy` 等 Binder 代理接口。
   - **E. 纯配置/资源包/内置 SDK（不加载外部代码）**：
     - `FeatureOption` / `*FeatureOption` / `SystemProperties` / Manifest `<meta-data>` 只是开关；
     - `assets/br_plugins/810/810_v1.config` 是**“反向插件”**（`targetPackage:["com.android.systemui"]`、`useParentClass:true`，`pluginClass` 是 SystemUI 自己的 `SystemUiBackupPlugin`/`SystemUiRestorePlugin`；通过 `SystemUiBRPluginService` 导出给外部备份 App 调用，权限 `oplus.permission.OPLUS_COMPONENT_SAFE`），不是 SystemUI 加载外部 APK；
     - `META-INF/services` 只有 gRPC 与 kotlinx.coroutines 共 4 个文件，与 SystemUI 服务发现无关；
     - `.upk` 文件（`DND.upk`、`MediaControl.upk`、`Flashback_*.upk` 等在 `assets/` 内）是场景模板/资源包（无独立 DEX 加载器证据，文件头未拆包故内部格式为推断），FlashBack SDK 本体是编译期静态打进 APK 的 Kotlin 模块。
2. **插件桥与类隔离亮点（值得借鉴的思想）**：
   - `OplusPluginDependency`（`com/android/systemui/plugins/OplusPluginDependency.java:6-27`）：与 AOSP `PluginDependency` 平行的 `@ProvidesInterface(version=1)` 静态门面，调用者是外部插件 APK（宿主内 `get()` 调用点为 0）；宿主侧 `OplusPluginDependencyProvider`（`com/oplus/systemui/oplusplugin/OplusPluginDependencyProvider.java:20-43`）同时校验 `pluginManager.dependsOn(plugin, cls)` 与 `mDependencies` 白名单。白名单实例：`SeedlingPluginManager.java:1360-1362` 只放行 `RemoteViewsWrapper`、`UserProxy`、`TaskStackChangeController`；`OplusSeparateQSManager.java:938` 放行 `QSSpecialModeUpdateMonitor`；`OplusCentralSurfacesExImpl.java:483-484` 放行 `SysUiStateController`。高权限操作（锁屏上启动 Activity/任务等）由插件请求、宿主 `SeedlingHost` 收敛执行，权限留在宿主侧。
3. **锁屏时钟跨 ClassLoader 通信（有巧思但也有字符串耦合债）**：
   - 为什么不用自定义 Java 接口直接传？外部 APK 用另一个 ClassLoader 加载时，同名接口在两边是不同 Class，强转 `ClassCastException`；
   - OPPO 做法（`OplusStylePluginComm.java:29-133`）：用 Bootstrap ClassLoader 全局唯一的 **JDK `java.util.function`** 接口做传输层——`IntFunction`（`getView(int)`）、`BiFunction`（`onCall(String, Bundle)`）、`BiPredicate`（注册/注销回调），外层包成 `IOplusStyleBase`（`getView`、`onCall`、`registerCallback`）；
   - `onCall` 对入参 `bundle.deepCopy()`（`:67`）防跨模块改引用；
   - `PluginCommandDispatcher.java:45-61`：未加载时缓存命令副本，队列上限 `maxPending = 20`（满丢最老，`:55-57`），加载后 `flushOnPluginLoaded` 重放；
   - 加载有效性硬校验 `getView(0) != null`（`KeyguardPlugin.java:214`），失败回调 `onKeyguardPluginUnavailable` 并回退 `KeyguardStyleDescriptor.ReadOnlyKeyguardStyleDescriptor.INSTANCE`（`:108`）；
   - 老化点：`String command + Bundle` 是无 schema 的字符串 RPC（`"setUp"`/`"getStyleData"`/`"transFrom"`...），命令名拼错、Bundle key 改名都要运行期才暴露，久了比强耦合更难查。
4. **Tingle 动态代理与 `mirror` 反射（不是主 UI Hook 主干）**：
   - `InvocationHandler` 主要集中在外部 IPC 代理 `com.oplus.tingle`（`WindowManagerProxy.java:15-22` 取 `WindowManagerGlobal.getWindowSession()` 包 `SlaveBinder` 再 `Proxy.newProxyInstance`，入口在 `TingleProvider.java:43-86`，Manifest `:1980-1986` 配 `android:process="com.oplus.tingle:tingle"` **独立进程**运行）；
   - `mirror/android/**` 仅 8 个类，用 `RefClass` 类型化反射封装隐藏 API 字段句柄（JADX 常把触发静态初始化的调用显示成 `$r8$clinit; throw null`，是反编译伪影，不是运行时真抛 NPE）；
   - `com.android.systemui` 内反射 `Method/Field` 粗统计仅约 46 处/18 文件——证明主 SystemUI 的 OPPO 逻辑主要是**直接改源码编译期耦合**，而不是运行期无侵入 Hook。

## 4. 三条对照铁案（讲清好设计与坏设计只差一层窗户纸）

| 维度 | 正面案例 | 反面案例 | 关键差异 |
|---|---|---|---|
| 差异怎么表达 | `CurrentTilesInteractorEx.filterTileSpec`：`default` 返回 `false`（行为返回值），`EMPTY` 中立 | `ISysUiCustom.usingSysUiCustom()`：`NotificationPanelView.java:56-70,175-180` 到处 `if (!usingSysUiCustom()) paint.setXfermode(...)`；`QSImpl.java:496,626,684` 同样内联分叉 | 正面把“是否接管”编码为行为结果；反面把“是不是 OPPO”泄露给 AOSP，业务 Canvas 逻辑仍写在 AOSP 方法里 |
| 桩的默认语义 | `default` 与 `EMPTY` 的返回值与 AOSP 原行为严格一致 | `OplusUtilsEx`：桩 `useMediaResumption()=true`，Impl 返回 `false`（`OplusUtilsExImpl.java:30-36`），且 `isOplusLogic()` 被渗透到 `Utils.java:49-50`、媒体层级、锁屏 Dream 迁移、通知 Binder 等 10+ 处 | 桩只按“能编译”写而非“与原生等价”写；上游改 AOSP 逻辑时，OPPO 分支静默漂移 |
| 配置隔离 | `CurrentTilesInteractorExImpl` 私有 key `oplus_sysui_qs_tiles`（`:35`） | 大量直接改 AOSP 共享 Settings key 或在 `apply()` 里插早退 `if` | 私有 key 回退干净；共享 key/早退 hook 容易覆盖 AOSP 新补丁 |
