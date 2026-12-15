# AOSP Android 17 r2 artifact build and compile recovery

> **Correction / revalidation required (2026-12-15 local date):** The
> historical experiment notes below are not release acceptance evidence.
> The AAPT2 resource experiment used a partial framework resource tree and
> synthetic test declarations; its assigned IDs have not been matched to an
> r2 `framework-res.apk`. Its SDK changes have been reverted and its jar
> removed. The Dagger overlay changed `getOnlyElement` to `getFirst` and
> `Optional.of` to `ofNullable`; an empty key can therefore be interpreted as
> an unwrapped annotation rather than the intended enum key. The overlay and
> `unwrapValue=false` source edits have been removed. KSP success under that
> overlay did not establish a valid Dagger graph. The r2 ACE compat jar and
> visualizer AAR have 27 duplicate classes. Generated flags and other manually
> assembled jars remain provisional until AOSP release configuration,
> runtime closure, provenance and regeneration are verified. The local SDK
> `android.jar` is restored to SHA-256
> `e13d398243f4e9454871aede10e1d6577a65a5264a4d6d00d212c8bac762499b`.

## Official SDK base discovery

The official Google SDK package `platform-37.0_r02.zip` was downloaded from
the Tencent mirror and passed `unzip -tq`. Its SHA-256 is
`840b23e827f96e64aea4c89a1194aac3dc5f6bad37edb231c5c795d890330e8d`.
The contained public `android.jar` SHA-256 is
`bf1b4387cc7ca94fc6ef684f040d9d16fbf16248e181819f020736ea2053f177`, equal to
the installed public `android-37.0` SDK. It has no
`large_screen_container_*` or `customColorSurfaceEffect4` private
`com.android.internal.R` symbols, so it is a valid public SDK base but not a
replacement for the AOSP r2 `framework-res.apk` input.

## Background

The SystemUI source and resource trees have been directly aligned to the AOSP
`android-17.0.0_r2` snapshot. The remaining work is to make the Gradle build
consume real r2 generated and platform artifacts without introducing Java/Kotlin
stubs or synthetic resources.

## Verification before this step

Command:

```text
./gradlew :SystemUI-core:compileDebugKotlin --console=plain
```

Result: failed in 21 seconds with two independent blockers:

1. `SystemUI-animation` cannot resolve the four r2 generated APIs
   `animationLibraryOverrideDialogBackgroundOpacity`,
   `animationLibrarySharedContainer`, `animationLibrarySpringWobble`, and
   `animationLibraryStableSpringPivot`.
2. `SystemUI-unfold:kspDebugKotlin` cannot resolve generated AIDL types
   `IUnfoldAnimation.Stub` and `IUnfoldTransitionListener.Stub`.

The full captured output is `/tmp/sysui_sync/r2-compile-20261215-1.log`.

## Work in this step

- Build the r2 aconfig flags jar from AOSP-generated sources and real annotation
  dependencies.
- Trace the r2 unfold AIDL source and Gradle source-set/classpath wiring.
- Re-run the narrow compile after each artifact or wiring change.

## Constraints

- Do not create Java/Kotlin stubs.
- Do not use fixed-return-value flag implementations as release artifacts.
- Do not create synthetic Android resources.
- Keep generated artifact inputs and reproduction commands documented.

## Open issues

- The r2 framework-res/API surface still requires a regenerated SysUISdk. The
  local published r1-r2 SDK was restored after rejecting an experimental jar
  whose resource constants were zero-valued.
- Additional non-SystemUI r2 jars/AARs may appear after the remaining framework
  resource gap is removed.

## Progress after the initial compile

- Compiled and installed a real r2-generated `systemui-flags.jar`; animation
  compilation passes.
- Added AIDL output directories and exact `compile*Aidl -> ksp*Kotlin` task
  dependencies to `SystemUI-unfold`; unfold KSP and Java/Kotlin compilation pass.
- Added r2 scene flags, tunable/protobuf runtime, and scene delicate API jars;
  Compose compilation passed until framework resource symbols were reached.
- Added r2 clock framework API jar and r2 shared/Launcher3 generated flags;
  customization and shared compilation pass.
- Added official AutoValue annotations/processor for complex Dagger map keys;
  core KSP now gets past the previous `MapKeys.unwrapValue` exception.
- Added a narrowly scoped Dagger 2.61 KSP compiler overlay because the clean
  processor still calls `getOnlyElement()` on Kotlin enum map-key metadata;
  the overlay changes only that compiler lookup and is not an app/runtime jar.
- Built a real AAPT2 r2 framework resource API bridge from the complete r2
  `core/res/res/values` set plus the current SDK stable-id map. The bridge
  merges, rather than replaces, the existing `com.android.internal.R` classes
  and adds the five large-screen dimens plus `customColorSurfaceEffect4`.
- After installing that bridge into the local SysUISdk, the command
  `./gradlew :SystemUI-compose:compileDebugKotlin --console=plain` passed.
- Generated and wired the r2 framework selection-toolbar API, PersonalContext
  API, displaylib wireless, WM Shell window-decor, ACE common/compat, and a
  broad r2 aconfig flag family. `:SystemUI-core:kspDebugKotlin` now passes.
- The current full core Kotlin compile reaches source/API compatibility errors
  rather than missing KSP types. The remaining families include Compose
  navigation/mechanics API differences, new SystemUI pod AIDL/resource inputs,
  and several r2 platform API signatures; the captured output is
  `/tmp/sysui_sync/r2-core-compile-20261215-13-explicit-flags.log`.
- Added exact r2 resource-owner modules for `pods/agenticon/ui`,
  `pods/apps/apppicker`, and `pods/bouncer_copy/shared`, plus production pod
  AIDL roots. This removes the previous namespace/source-owner mismatch without
  copying resources into `SystemUI-res`.
- After composing the generated r2 flags and framework classes into the local
  SysUISdk `android.jar`, platform class shadowing errors were reduced, but the
  core compile still has real r2 pod AIDL/resource and upstream API gaps. The
  latest run is `/tmp/sysui_sync/r2-core-compile-20261215-15-structure.log`.

The latest narrow compile command is:

```text
./gradlew :SystemUI-core:kspDebugKotlin --rerun-tasks --console=plain
```

The pre-bridge failure is captured in
`/tmp/sysui_sync/r2-core-ksp-autovalue-20261215.log`; the successful resource
bridge verification is captured in
`/tmp/sysui_sync/r2-compose-20261215-6-merged-resource.log`.

