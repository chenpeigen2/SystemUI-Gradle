# AOSP Android 17 r2 artifact build and compile recovery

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

The latest narrow compile command is:

```text
./gradlew :SystemUI-core:kspDebugKotlin --rerun-tasks --console=plain
```

It reaches the dependent Compose compilation and currently fails only on the
six missing r2 framework-res symbols listed above. The captured run is
`/tmp/sysui_sync/r2-core-ksp-autovalue-20261215.log`.

