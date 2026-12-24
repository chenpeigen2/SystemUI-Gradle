#!/usr/bin/env python3
"""Runtime verifier for the AOSP-compiled Hello World CoreStartable Dagger graph.

Prerequisite (run once from repository root):
    ./gradlew :SystemUI-application:compileDebugJavaWithJavac

This script does NOT invoke Gradle (avoids concurrent build-directory contention).
It locates the KSP-generated DaggerHelloAospExtCheckComponent classes, compiles a tiny Java
assertion harness in a temp dir, runs it on the JVM, and checks:
  - real AOSP CoreStartable map contains HelloWorldCoreStartable.class;
  - start() and onBootCompleted() drive HelloEx StateFlow;
  - the injected HelloEx singleton and the Startable's HelloEx share state;
  - dump() prints the current greeting.
"""
from __future__ import annotations

import argparse
import subprocess
import sys
import tempfile
import shutil
from pathlib import Path


JAVA_SRC = r"""
import com.android.systemui.CoreStartable;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.Map;
import javax.inject.Provider;
import org.aosp.sysui.ext.bridge.HelloAospExtCheckComponent;
import org.aosp.sysui.ext.bridge.HelloWorldCoreStartable;
import org.aosp.sysui.ext.features.hello.HelloEx;
import org.aosp.sysui.ext.bridge.DaggerHelloAospExtCheckComponent;

public class VerifyAospHelloRuntime {
    public static void main(String[] args) throws Exception {
        HelloAospExtCheckComponent comp = DaggerHelloAospExtCheckComponent.create();
        HelloEx ex = comp.helloEx();
        Map<Class<?>, Provider<CoreStartable>> map = comp.startables();
        Provider<CoreStartable> p = map.get(HelloWorldCoreStartable.class);
        if (p == null) throw new AssertionError("HelloWorldCoreStartable missing from CoreStartable map");
        CoreStartable cs = p.get();
        cs.start();
        cs.onBootCompleted();
        String afterBoot = ex.getGreeting().getValue();
        StringWriter sw = new StringWriter();
        cs.dump(new PrintWriter(sw), new String[0]);
        if (!afterBoot.contains("BootCompletedUser")) throw new AssertionError("unexpected greeting: " + afterBoot);
        if (!ex.getGreeting().getValue().equals(afterBoot)) throw new AssertionError("singleton state mismatch");
        if (!sw.toString().contains("BootCompletedUser")) throw new AssertionError("dump mismatch: " + sw);
        System.out.println("MAP_SIZE=" + map.size());
        System.out.println("AFTER_BOOT_COMPLETED=" + afterBoot);
        System.out.println("SAME_SINGLETON_STATE=true");
        System.out.println("DUMP=" + sw.toString().trim());
        System.out.println("AOSP_DAGGER_CORESTARTABLE_RUNTIME_OK");
    }
}
"""


def find_class_root(base: Path, rel_suffix: str) -> Path | None:
    if not base.exists():
        return None
    needle = "/" + rel_suffix
    for cf in base.rglob("*.class"):
        s = cf.as_posix()
        if s.endswith(needle):
            return Path(s[: -len(needle)])
    return None


def main() -> int:
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument("--repo-root", default=str(Path(__file__).resolve().parents[4]))
    args = ap.parse_args()
    root = Path(args.repo_root).resolve()

    cp_roots = []
    probes = [
        (root / "SystemUI-application/build", "org/aosp/sysui/ext/bridge/DaggerHelloAospExtCheckComponent.class"),
        (root / "SystemUI-application/build", "org/aosp/sysui/ext/bridge/HelloWorldCoreStartable.class"),
        (root / "SystemUI-core/build", "com/android/systemui/CoreStartable.class"),
        (root / "SystemUI-common/build", "com/android/systemui/Dumpable.class"),
        (root / "sysui_ext_api/build", "org/aosp/sysui/ext/api/ExtLifecycle.class"),
        (root / "sysui_ext_runtime/build", "org/aosp/sysui/ext/runtime/MapFeatureConfig.class"),
        (root / "sysui_ext_features/build", "org/aosp/sysui/ext/features/hello/HelloEx.class"),
        (root / "sysui_ext_features_impl/build", "org/aosp/sysui/ext/features/hello/impl/HelloExImpl.class"),
    ]
    for base, rel in probes:
        found = find_class_root(base, rel)
        if found is None:
            print(f"Missing compiled class {rel} under {base}. Run ./gradlew :SystemUI-application:compileDebugJavaWithJavac first.", file=sys.stderr)
            return 2
        cp_roots.append(found)

    cache = Path.home() / ".gradle/caches/modules-2/files-2.1"
    jars = []
    specs = [
        ("com.google.dagger/dagger", "2.59.2"),
        ("javax.inject/javax.inject", None),
        ("jakarta.inject/jakarta.inject-api", None),
        ("org.jetbrains.kotlin/kotlin-stdlib", "2.2.10"),
        ("org.jetbrains.kotlinx/kotlinx-coroutines-core-jvm", None),
    ]
    for sub, ver in specs:
        d = cache / sub
        if not d.exists():
            continue
        cands = [p for p in d.rglob("*.jar") if "sources" not in p.name and "javadoc" not in p.name and (ver is None or ver in str(p))]
        if cands:
            jars.append(max(cands, key=lambda p: p.stat().st_mtime))

    cp = ";".join([str(p) for p in cp_roots] + [str(p) for p in jars])
    work = Path(tempfile.mkdtemp(prefix="sysui-ext-verify-"))
    try:
        src = work / "VerifyAospHelloRuntime.java"
        src.write_text(JAVA_SRC, encoding="utf-8")
        arg = work / "javac.args"
        arg.write_text(f'-encoding UTF-8\n-cp "{cp.replace(chr(92), "/")}"\n-d "{(work / "out").as_posix()}"\n"{src.as_posix()}"\n', encoding="utf-8")
        comp = subprocess.run(["javac", "@" + arg.as_posix()], capture_output=True, text=True)
        if comp.returncode != 0:
            print(comp.stderr, file=sys.stderr)
            return 1
        run = subprocess.run(["java", "-cp", f"{(work / 'out')};{cp}", "VerifyAospHelloRuntime"], capture_output=True, text=True)
        print(run.stdout.strip())
        if run.returncode != 0 or "AOSP_DAGGER_CORESTARTABLE_RUNTIME_OK" not in run.stdout:
            print(run.stderr, file=sys.stderr)
            return 1
        return 0
    finally:
        shutil.rmtree(work, ignore_errors=True)


if __name__ == "__main__":
    raise SystemExit(main())
