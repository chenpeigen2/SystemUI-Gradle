#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
One-command AOSP SystemUI QPR upgrade & sync script.

Automates upgrading this 17-module Gradle SystemUI project to a new AOSP build:
  1. Syncs SystemUI sources & resources 1:1 from AOSP using check_source_alignment.py mappings
  2. Preserves / re-applies minimal CONV_* Gradle adaptations (AndroidManifest package removal,
     UncaughtExceptionPreHandlerManager reflection, Lottie lightTracing fallback)
  3. Runs markup_product_variants.py on SystemUI-res/res-product
  4. Syncs production pods/*/src/{api,main,dagger} dirs in SystemUI-core/build.gradle.kts from Soong .rsp
  5. Regenerates all compile/runtime JARs, AARs, local Maven repo, and android-SysUISdk
  6. Runs check_source_alignment.py --strict to confirm zero missing/misplaced/extra files

Usage:
    python3 tools/sync_aosp_qpr.py --aosp-root /path/to/aosp --sdk-root /path/to/Android/Sdk --base-platform android-36
"""

import argparse
import io
import os
import re
import shutil
import subprocess
import sys
import zipfile
from pathlib import Path

TOOLS_DIR = Path(__file__).resolve().parent
PROJECT_ROOT = TOOLS_DIR.parent
sys.path.insert(0, str(TOOLS_DIR))
import check_source_alignment as csa  # noqa: E402

COMPILE_JAR_NAMES = {
    "framework.jar",
    "framework-statsd.jar",
    "android.car.jar",
    "android_module_lib_stubs_current.jar",
    "keepanno-annotations.jar",
    "platform-test-annotations.jar",
    "SceneTransitionLayoutDelicateApiLib.jar",
}


def run_step(cmd, env):
    print(f"\n>>> {' '.join(str(c) for c in cmd)}", flush=True)
    subprocess.run(cmd, cwd=PROJECT_ROOT, env=env, check=True)


def sync_sources_and_res(aosp_root: Path):
    aosp_sysui = aosp_root / "frameworks/base/packages/SystemUI"
    uep_rel = "SystemUI-shared/src/com/android/systemui/shared/system/UncaughtExceptionPreHandlerManager.kt"
    uep_backup = (PROJECT_ROOT / uep_rel).read_text(encoding="utf-8") if (PROJECT_ROOT / uep_rel).is_file() else None

    copied = deleted = 0
    for m in csa.SOURCE_MAPPINGS:
        proj_root = PROJECT_ROOT / m.project_module / m.project_src_root
        aosp_files = {}
        for sub in m.aosp_subdirs:
            files = csa.walk_source(aosp_sysui / sub, csa.SOURCE_SUFFIXES, recursive=m.recursive)
            for t in csa._filter_tails(set(files), m.exclude_tails, m.exclude_prefixes):
                aosp_files[t] = files[t]
        proj_files = csa.walk_source(proj_root, csa.SOURCE_SUFFIXES, recursive=m.recursive)
        proj_files = {t: proj_files[t] for t in csa._filter_tails(set(proj_files), m.exclude_tails, m.exclude_prefixes)}
        missing, extra, modified = csa.diff_pair(aosp_files, proj_files)
        for t in extra:
            proj_files[t].unlink()
            deleted += 1
        for t in missing + modified:
            dst = proj_root / t
            dst.parent.mkdir(parents=True, exist_ok=True)
            shutil.copy2(aosp_files[t], dst)
            copied += 1

    for aosp_sub, proj_sub in csa.RES_MAPPINGS:
        aosp_files = csa.walk_source(aosp_sysui / aosp_sub, suffixes=None, recursive=True)
        proj_files = csa.walk_source(PROJECT_ROOT / proj_sub, suffixes=None, recursive=True)
        missing, extra, modified = csa.diff_pair(aosp_files, proj_files)
        for t in extra:
            proj_files[t].unlink()
            deleted += 1
        for t in missing + modified:
            dst = PROJECT_ROOT / proj_sub / t
            dst.parent.mkdir(parents=True, exist_ok=True)
            shutil.copy2(aosp_files[t], dst)
            copied += 1

    for aosp_name, proj_rel in csa.APP_TOP_FILES.items():
        src = aosp_sysui / aosp_name
        dst = PROJECT_ROOT / proj_rel
        if src.is_file():
            dst.parent.mkdir(parents=True, exist_ok=True)
            shutil.copy2(src, dst)
            copied += 1

    # Re-apply minimal CONV_* Gradle adaptations
    mf_path = PROJECT_ROOT / "SystemUI-application/src/main/AndroidManifest.xml"
    mf_txt = re.sub(r'\s+package="com\.android\.systemui"', "", mf_path.read_text(encoding="utf-8"), count=1)
    mf_path.write_text(mf_txt, encoding="utf-8")

    if uep_backup:
        (PROJECT_ROOT / uep_rel).write_text(uep_backup, encoding="utf-8")

    app_impl = PROJECT_ROOT / "SystemUI-core/src/com/android/systemui/application/impl/SystemUIApplicationImpl.java"
    if app_impl.is_file():
        txt = app_impl.read_text(encoding="utf-8")
        if ".setEnableLightTracing(Build.IS_DEBUGGABLE)" in txt:
            txt = txt.replace(
                ".setEnableLightTracing(Build.IS_DEBUGGABLE)",
                "// CONV_MOD: AOSP-only Lottie patch replaced for Maven Central Lottie\n"
                "                        .setEnableSystraceMarkers(Build.IS_DEBUGGABLE)",
                1,
            )
            app_impl.write_text(txt, encoding="utf-8")

    print(f"Source/res sync complete: copied/updated={copied}, deleted={deleted}", flush=True)


def sync_pods_in_core_kts(aosp_root: Path):
    pod_inter = aosp_root / "out/soong/.intermediates/frameworks/base/packages/SystemUI/pods"
    core = PROJECT_ROOT / "SystemUI-core"
    src_dirs = set()
    for rsp in pod_inter.rglob("*.jar.rsp"):
        for tok in rsp.read_text(encoding="utf-8", errors="ignore").split():
            if tok.startswith("frameworks/base/packages/SystemUI/pods/"):
                rel = tok[len("frameworks/base/packages/SystemUI/"):]
                m = re.match(r"^(pods/(?:.+/)?src/(?:api|main|dagger))/", rel)
                if m:
                    src_dirs.add(m.group(1))
    src_dirs.discard("pods/util/dimens/src/api")
    if (core / "pods/src/api").is_dir():
        src_dirs.add("pods/src/api")
    pod_list = sorted(d for d in src_dirs if (core / d).is_dir())
    all_dirs = ["src", "compose/features/src", "compose/facade/enabled/src"] + pod_list
    dirs_block = "\n".join(f'                "{d}",' for d in all_dirs)
    kts = core / "build.gradle.kts"
    txt = kts.read_text(encoding="utf-8")
    txt = re.sub(r"java\.srcDirs\(\n.*?\n            \)", f"java.srcDirs(\n{dirs_block}\n            )", txt, count=1, flags=re.DOTALL)
    txt = re.sub(r"kotlin\.srcDirs\(\n.*?\n            \)", f"kotlin.srcDirs(\n{dirs_block}\n            )", txt, count=1, flags=re.DOTALL)
    kts.write_text(txt, encoding="utf-8")
    print(f"Synced {len(pod_list)} production pod source dirs into SystemUI-core/build.gradle.kts", flush=True)


def organize_compile_runtime_libs():
    libs = PROJECT_ROOT / "libs"
    c_jars = libs / "compile/jars"
    r_jars = libs / "runtime/jars"
    r_aars = libs / "runtime/aars"
    r_maven = libs / "runtime/maven"
    c_jars.mkdir(parents=True, exist_ok=True)
    r_jars.mkdir(parents=True, exist_ok=True)
    for fp in list(libs.iterdir()):
        if fp.is_file() and (fp.suffix == ".jar" or fp.name == "systemui-aconfig-flags.txt"):
            dst = (c_jars if fp.name in COMPILE_JAR_NAMES else r_jars) / fp.name
            shutil.move(str(fp), str(dst))
    if (libs / "prebuilts").is_dir():
        for fp in (libs / "prebuilts").rglob("*.jar"):
            shutil.move(str(fp), str(r_jars / fp.name))
        shutil.rmtree(libs / "prebuilts")
    if (libs / "aars").is_dir():
        r_aars.mkdir(parents=True, exist_ok=True)
        for fp in (libs / "aars").glob("*.aar"):
            shutil.move(str(fp), str(r_aars / fp.name))
        shutil.rmtree(libs / "aars")
    if (libs / "maven").is_dir():
        shutil.copytree(libs / "maven", r_maven, dirs_exist_ok=True)
        shutil.rmtree(libs / "maven")


def main():
    ap = argparse.ArgumentParser(description="Sync & regenerate 17-module SystemUI Gradle project from AOSP")
    ap.add_argument("--aosp-root", required=True, type=Path)
    ap.add_argument("--sdk-root", required=True, type=Path)
    ap.add_argument("--base-platform", default="android-36")
    ap.add_argument("--skip-sources", action="store_true")
    args = ap.parse_args()

    env = os.environ.copy()
    env["AOSP_ROOT"] = str(args.aosp_root)

    if not args.skip_sources:
        sync_sources_and_res(args.aosp_root)
        run_step([sys.executable, "tools/markup_product_variants.py"], env)
        sync_pods_in_core_kts(args.aosp_root)

    # Regenerate all JARs & AARs from AOSP out/
    run_step([sys.executable, "tools/package_misc_jars.py", "--all", "--aosp-root", str(args.aosp_root)], env)
    run_step([sys.executable, "tools/package_compilelib_jars.py", "--aosp-root", str(args.aosp_root)], env)
    run_step([sys.executable, "tools/package_viewcapture_motiontool_jars.py", "--all", "--aosp-root", str(args.aosp_root)], env)
    run_step([sys.executable, "tools/package_aconfig_jars.py", "--all"], env)
    run_step([sys.executable, "tools/build_sysuisdk.py", "--aosp-root", str(args.aosp_root), "--sdk-root", str(args.sdk_root), "--base-platform", args.base_platform, "--replace"], env)
    organize_compile_runtime_libs()
    run_step([sys.executable, "tools/install_aar_to_maven.py", "--source-dir", "libs/runtime/aars", "--repo-dir", "libs/runtime/maven"], env)
    run_step([sys.executable, "tools/check_source_alignment.py", "--strict", "--summary", "--aosp-root", str(args.aosp_root)], env)
    print("\n[OK] AOSP QPR sync & artifact regeneration complete! Run ./gradlew :app:assembleDebug next.", flush=True)


if __name__ == "__main__":
    main()
