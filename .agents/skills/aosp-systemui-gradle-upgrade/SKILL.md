---
name: aosp-systemui-gradle-upgrade
description: >-
  Upgrade, adapt, and verify this 17-module AOSP SystemUI Gradle project when
  moving to a newer AOSP release or QPR branch (e.g. android17-qpr2-release -> QPR3/18).
  Covers SysUISdk regeneration, compile/runtime JAR & AAR extraction, pod source sync,
  product variant resource markup, aconfig feature flags, and Gradle verification gates.
---

# AOSP SystemUI Gradle Upgrade & Adaptation Playbook

Use this workflow whenever syncing this 17-module Gradle repository to a newer AOSP tree that has already built `m SystemUI`.

## Directory & Dependency Conventions

- **17 Gradle sub-modules**: mapped 1:1 to AOSP `frameworks/base/packages/SystemUI` via `tools/check_source_alignment.py` (`SOURCE_MAPPINGS`, `RES_MAPPINGS`, `APP_TOP_FILES`).
- **Strict compile vs runtime separation**:
  - `libs/compile/jars/` — `compileOnly` platform/framework/stub/annotation JARs (`framework.jar`, `framework-statsd.jar`, `android.car.jar`, `android_module_lib_stubs_current.jar`, `keepanno-annotations.jar`, `platform-test-annotations.jar`, `SceneTransitionLayoutDelicateApiLib.jar`). Never packaged into APK.
  - `libs/runtime/jars/` — runtime AOSP bytecode JARs (`SystemUI-proto.jar`, `monet.jar`, `msdl*.jar`, `mechanics*.jar`, `SurfaceEffects*.jar`, `*-flags.jar`, `*_tunable.jar`, `com.android.tunable*.jar`, `wmshell-*.jar`, `compilelib-*.jar`, etc.).
  - `libs/runtime/aars/` + `libs/runtime/maven/` — runtime AOSP AARs (`SettingsLib*.aar`, `WindowManager-Shell*.aar`, `WifiTrackerLib.aar`, `Traceur*.aar`, `dynamiccolors.aar`, pod res-only AARs, etc.).
  - Third-party dependencies (`androidx`, `compose`, `material3`, `dagger`, `room`, `coroutines`, `guava`, `lottie`, `protobuf`, `navigation-compose`) — resolved via `gradle/libs.versions.toml` using Tencent Cloud mirror (`mirrors.cloud.tencent.com`) first with Google/Maven Central fallback.
- **Custom Compile Platform (`android-SysUISdk`)**: installed in `$ANDROID_SDK_ROOT/platforms/android-SysUISdk` via `tools/build_sysuisdk.py`.

## Step-by-Step Upgrade Procedure

### 1. Build `SystemUI` in AOSP First
Ensure the target AOSP tree has compiled `SystemUI` cleanly:
```bash
cd "$AOSP_ROOT"
source build/envsetup.sh
lunch <product>-<release_config>-userdebug
m SystemUI
```
> **Colab/Container tip**: If running inside a non-root cgroup (e.g. `jupyter-children`), migrate back to root cgroup (`echo $$ > /sys/fs/cgroup/cgroup.procs`) before running `m SystemUI` so OpenJDK does not print `[warning][os,container]` to stdout and corrupt generated XML resources such as `colors_dynamic.xml`.

### 2. Sync Sources, Resources, Pods & Regenerate Artifacts
Run the automated sync script or individual `tools/` scripts:
```bash
export AOSP_ROOT=/path/to/aosp
export ANDROID_SDK_ROOT=/path/to/Android/Sdk

python3 tools/sync_aosp_qpr.py \
  --aosp-root "$AOSP_ROOT" \
  --sdk-root "$ANDROID_SDK_ROOT" \
  --base-platform android-36
```
Verify strict 1:1 alignment:
```bash
python3 tools/check_source_alignment.py --strict --summary --aosp-root "$AOSP_ROOT"
```

### 3. Handle Common QPR / New-Release Diffs
When running `./gradlew :app:assembleDebug --continue`, resolve any new AOSP changes using these exact patterns:

1. **Duplicate resources in `res-product`**:
   - New `product="..."` variants (e.g. `desktop`, `tablet`, `<bool product=...>`) -> ensure `tools/markup_product_variants.py` covers the tag/product and re-run it.
2. **Missing hidden AIDL imports** (`compileDebugAidl FAILED`):
   - Add the AOSP `.aidl` path to `AOSP_INPUT_RELPATHS` and `HIDDEN_AIDL_SOURCES` in `tools/build_sysuisdk.py` and re-run `build_sysuisdk.py --replace`.
3. **Missing JDK/ART APIs** (e.g. `Duration.isPositive()` when base SDK < AOSP API):
   - Add the `.class` path to `_ART_TIME_ENTRIES` in `tools/build_sysuisdk.py` (sourced from `art.module.public.api.stubs.module_lib.from-text.jar`) and re-run `build_sysuisdk.py --replace`.
4. **Missing AAPT2 `--feature-flags`**:
   - Resource flags go into `libs/runtime/jars/systemui-aconfig-flags.txt`; manifest/link flags go into `app/build.gradle.kts` `androidResources { additionalParameters(...) }`. Read exact values from `$AOSP_ROOT/build/release/aconfig/<release_config>/`.
5. **New QPR pods or pod resources**:
   - Inspect `$AOSP_ROOT/out/soong/.intermediates/frameworks/base/packages/SystemUI/pods/**/*.jar.rsp` for newly compiled production `pods/**/src/{api,main,dagger}` dirs (never forget `pods/src/api`!).
   - If a pod defines its own `res/` + `R` package, pack it as a clean res-only AAR with a minimal `<manifest package="..."/>` (no Soong-injected `minSdkVersion=37`!) into `libs/runtime/aars/` + `libs/runtime/maven/`.
6. **Compose / Material3 / AndroidX version bumps**:
   - Check exact versions in `$AOSP_ROOT/out/soong/.intermediates/frameworks/base/packages/SystemUI/SystemUI-core/android_common/kotlinc/classpath.rsp` and update `gradle/libs.versions.toml`.
7. **Duplicate classes with Maven deps** (`checkDebugDuplicateClasses FAILED`):
   - Never keep vendored `com/google/protobuf/**` or `androidx/**` inside AOSP-extracted JARs; strip overlapping packages when packaging from `out/soong/.intermediates/`.
8. **AOSP-only third-party patches** (e.g., `external/lottie` `setEnableLightTracing`):
   - Document any unavoidable source adjustment with `// CONV_MOD BEGIN ... // CONV_MOD END` (ADR 0004) so future rebases stay auditable.

### 4. Mandatory Verification Gates
Before committing or releasing:
```bash
python3 tools/check_source_alignment.py --strict --summary --aosp-root "$AOSP_ROOT"
./gradlew :app:assembleDebug
```
Confirm:
- `MISSING=0`, `MISPLACED=0`, `EXTRA=0`, `RES-MISS=0`, `RES-EXTRA=0`
- `app/build/outputs/apk/debug/app-debug.apk` builds cleanly with exit code 0.
