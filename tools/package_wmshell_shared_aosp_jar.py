#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Package AOSP ``WindowManager-Shell-shared-AOSP`` classes into a deterministic tier-2 JAR.

Soong ``java_library "WindowManager-Shell-shared-AOSP"`` (frameworks/base/libs/WindowManager/Shell/
shared/Android.bp, ``srcs: src-aosp/**/*.java, src-aosp/**/*.kt``) is a static_libs dependency of
``WindowManager-Shell-shared`` and ``WindowManager-Shell``, but ``package_aosp_aar.py`` only merges
``WindowManager-Shell-shared`` and ``WindowManager-Shell-shared-aidls`` JARs. Without this JAR,
WM-Shell bytecode fails at runtime with ``NoClassDefFoundError`` for:
  - com.android.wm.shell.shared.bubbles.BubbleFlagHelper
  - com.android.wm.shell.shared.bubbles.logging.EntryPoint

Per Rule F these AOSP non-SystemUI classes are delivered as a compiled JAR (never copied into a
SystemUI module's source roots). Per ADR 0002 the script is Python only.

Usage (from AOSP checkout):
    uv run python tools/package_wmshell_shared_aosp_jar.py --aosp-root /path/to/aosp \
        --compiler-jar <kotlin-compiler-embeddable.jar> --kotlin-stdlib <kotlin-stdlib.jar> \
        --parcelize-compiler <kotlin-parcelize-compiler.jar> \
        --parcelize-runtime <kotlin-parcelize-runtime.jar>

Or with an explicit pre-fetched ``src-aosp`` directory (offline builds):
    uv run python tools/package_wmshell_shared_aosp_jar.py --src-aosp-dir <dir> ...
"""
from __future__ import annotations

import argparse
import re
import subprocess
import sys
import tempfile
import zipfile
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
from aosp_paths import PROJECT_ROOT, aosp_root  # noqa: E402

SRC_RELATIVE = "frameworks/base/libs/WindowManager/Shell/shared/src-aosp"
DEFAULT_OUTPUT = "libs/runtime/jars/wmshell-shared-aosp.jar"


def read_sdk_android_jar() -> Path:
    props = PROJECT_ROOT / "local.properties"
    sdk_dir = None
    if props.is_file():
        for line in props.read_text(encoding="utf-8").splitlines():
            line = line.strip()
            if line.startswith("sdk.dir"):
                raw = line.split("=", 1)[1].strip()
                # Unescape Java properties escapes (\\: and \\\\)
                sdk_dir = re.sub(r"\\(.)", r"\1", raw)
                break
    if not sdk_dir:
        raise SystemExit("sdk.dir not found in local.properties; pass --sdk-android-jar")
    jar = Path(sdk_dir) / "platforms" / "android-SysUISdk" / "android.jar"
    if not jar.is_file():
        raise SystemExit(f"Missing SysUISdk android.jar: {jar}; pass --sdk-android-jar")
    return jar


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--aosp-root", type=Path, default=None)
    parser.add_argument("--src-aosp-dir", type=Path, default=None,
                        help=f"Override AOSP shared/src-aosp dir (default: <aosp_root>/{SRC_RELATIVE})")
    parser.add_argument("--compiler-jar", type=Path, required=True, help="kotlin-compiler-embeddable jar")
    parser.add_argument("--kotlin-stdlib", type=Path, required=True, help="kotlin-stdlib jar")
    parser.add_argument("--coroutines-jar", type=Path, default=None,
                        help="kotlinx-coroutines-core-jvm jar (needed on compiler JVM classpath; auto-detected from Gradle cache if omitted)")
    parser.add_argument("--parcelize-compiler", type=Path, required=True, help="kotlin-parcelize-compiler jar")
    parser.add_argument("--parcelize-runtime", type=Path, required=True, help="kotlin-parcelize-runtime jar")
    parser.add_argument("--sdk-android-jar", type=Path, default=None, help="SysUISdk android.jar")
    parser.add_argument("--wm-shell-flags", type=Path, default=PROJECT_ROOT / "libs/runtime/jars/wm-shell-flags.jar")
    parser.add_argument("--window-flags-jar", type=Path, default=PROJECT_ROOT / "libs/runtime/jars/systemui-aconfig-flags.jar")
    parser.add_argument("--framework-jar", type=Path, default=PROJECT_ROOT / "libs/compile/jars/framework.jar")
    parser.add_argument("--output", type=Path, default=PROJECT_ROOT / DEFAULT_OUTPUT)
    args = parser.parse_args(argv)

    src_dir = args.src_aosp_dir or (aosp_root(args.aosp_root) / SRC_RELATIVE)
    java_src = src_dir / "com/android/wm/shell/shared/bubbles/BubbleFlagHelper.java"
    kt_src = src_dir / "com/android/wm/shell/shared/bubbles/logging/EntryPoint.kt"
    for p in (java_src, kt_src, args.compiler_jar, args.kotlin_stdlib, args.parcelize_compiler, args.parcelize_runtime):
        if not p.is_file():
            raise SystemExit(f"Missing input: {p}")

    sdk_jar = args.sdk_android_jar or read_sdk_android_jar()
    # Real flags JARs must precede framework.jar so stub flags never shadow real ones (AGENTS §2.4).
    flags_cp = [args.wm_shell_flags.resolve(), args.window_flags_jar.resolve()]

    with tempfile.TemporaryDirectory(prefix="wmshell-shared-aosp-") as tmp:
        classes_dir = Path(tmp) / "classes"
        classes_dir.mkdir()

        # 1) Compile @Parcelize EntryPoint.kt with real Kotlin parcelize compiler plugin.
        coroutines = args.coroutines_jar
        if coroutines is None:
            cache_base = Path.home() / ".gradle/caches/modules-2/files-2.1/org.jetbrains.kotlinx/kotlinx-coroutines-core-jvm"
            if cache_base.is_dir():
                candidates = sorted(
                    p for p in cache_base.glob("*/*/kotlinx-coroutines-core-jvm-*.jar")
                    if "sources" not in p.name and "javadoc" not in p.name
                )
                if candidates:
                    coroutines = candidates[-1]
        compiler_rt_jars = [args.compiler_jar.resolve(), args.kotlin_stdlib.resolve()]
        if coroutines and coroutines.is_file():
            compiler_rt_jars.append(coroutines.resolve())
        jb_ann_cache = Path.home() / ".gradle/caches/modules-2/files-2.1/org.jetbrains/annotations"
        if jb_ann_cache.is_dir():
            for p in sorted(jb_ann_cache.glob("*/*/annotations-*.jar")):
                if "sources" not in p.name and "javadoc" not in p.name:
                    compiler_rt_jars.append(p.resolve())
                    break
        compiler_rt_cp = os_pathsep_join(compiler_rt_jars)
        kt_cmd = [
            "java", "-cp", compiler_rt_cp, "org.jetbrains.kotlin.cli.jvm.K2JVMCompiler",
            "-no-stdlib", "-no-reflect", "-jvm-target", "21", "-Xjvm-default=all",
            "-classpath", os_pathsep_join([sdk_jar, args.kotlin_stdlib.resolve(), args.parcelize_runtime.resolve()]),
            f"-Xplugin={args.parcelize_compiler.resolve()}",
            "-d", str(classes_dir), str(kt_src.resolve()),
        ]
        subprocess.run(kt_cmd, check=True)

        # 2) Compile BubbleFlagHelper.java with javac against real flags jars + SDK.
        java_cmd = [
            "javac", "-proc:none", "-source", "21", "-target", "21", "-Xlint:-options",
            "-cp", os_pathsep_join(flags_cp + [sdk_jar, args.kotlin_stdlib.resolve(), args.framework_jar.resolve()]),
            "-d", str(classes_dir), str(java_src.resolve()),
        ]
        subprocess.run(java_cmd, check=True)

        class_files = sorted(p for p in classes_dir.rglob("*.class") if p.is_file())
        names = [p.relative_to(classes_dir).as_posix() for p in class_files]
        required = {
            "com/android/wm/shell/shared/bubbles/BubbleFlagHelper.class",
            "com/android/wm/shell/shared/bubbles/logging/EntryPoint.class",
        }
        if not required.issubset(set(names)):
            raise SystemExit(f"Compiled classes missing required entries: {names}")

        args.output.parent.mkdir(parents=True, exist_ok=True)
        with zipfile.ZipFile(args.output, "w", compression=zipfile.ZIP_DEFLATED, compresslevel=9) as zf:
            for name, p in zip(names, class_files):
                info = zipfile.ZipInfo(name, date_time=(1980, 1, 1, 0, 0, 0))
                info.compress_type = zipfile.ZIP_DEFLATED
                info.external_attr = 0o644 << 16
                zf.writestr(info, p.read_bytes(), compress_type=zipfile.ZIP_DEFLATED, compresslevel=9)

    print(f"Wrote {args.output} ({len(names)} classes): {names}")
    return 0


def os_pathsep_join(paths: list[Path]) -> str:
    import os
    return os.pathsep.join(str(p) for p in paths)


if __name__ == "__main__":
    sys.exit(main())
