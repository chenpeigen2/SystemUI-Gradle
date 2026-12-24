from __future__ import annotations

import json
from pathlib import Path

import audit_ext_architecture as aea


def write(root: Path, rel: str, text: str) -> Path:
    p = root / rel
    p.parent.mkdir(parents=True, exist_ok=True)
    p.write_text(text, encoding="utf-8", newline="\n")
    return p


def make_repo(tmp_path: Path) -> Path:
    root = tmp_path / "repo"
    root.mkdir()
    write(root, "settings.gradle.kts", 'include(":SystemUI-core")\n')
    write(root, "AGENTS.md", "# test rules\n")
    write(
        root,
        "tools/check_source_alignment.py",
        'SOURCE_MAPPINGS = [\n    M(["src"], "SystemUI-core", "src"),\n    M(["application/src"], "SystemUI-application", "src"),\n]\n',
    )
    write(root, "SystemUI-core/build.gradle.kts", 'dependencies { implementation(project(":ext_api")) }\n')
    write(root, "ext_api/build.gradle.kts", 'dependencies { }\n')
    write(root, "ext_impl/build.gradle.kts", 'dependencies { implementation(project(":ext_api")) }\n')
    write(root, "ext_dagger/build.gradle.kts", 'dependencies { implementation(project(":ext_impl")) }\n')
    write(root, "SystemUI-application/build.gradle.kts", 'dependencies { implementation(project(":SystemUI-core")) }\n')
    write(
        root,
        "SystemUI-application/src/com/android/systemui/dagger/ReferenceSysUIComponent.java",
        """package com.android.systemui.dagger;
@Subcomponent(modules = {AlphaModule.class, BetaModule.class, ExDefaultModule.class})
public interface ReferenceSysUIComponent extends SysUIComponent {}
""",
    )
    return root


def run(root: Path, cfg: aea.AuditConfig | None = None, strict: bool = False, only: list[str] | None = None):
    cfg = cfg or aea.AuditConfig()
    findings, stats = aea.run_audit(root, cfg, only)
    has_fail = stats["errors"] > 0 or (strict and stats["warnings"] > 0)
    return findings, stats, has_fail


def rules_of(findings, severity=None):
    return {f.rule for f in findings if severity is None or f.severity == severity}


def test_clean_baseline_passes(tmp_path):
    root = make_repo(tmp_path)
    findings, stats, has_fail = run(root)
    assert not has_fail, [f.to_dict() for f in findings]
    assert stats["mirror_files_scanned"] == 1


def test_source_mappings_loaded_from_repo_tool(tmp_path):
    root = make_repo(tmp_path)
    assert ("SystemUI-core", "src") in aea.load_source_mappings(root)
    assert ("SystemUI-application", "src") in aea.load_source_mappings(root)


def test_mirror_import_impl_rejected_even_inside_conv(tmp_path):
    root = make_repo(tmp_path)
    write(
        root,
        "ext_impl/src/main/kotlin/org/sysui/ext/impl/ShadeExImpl.kt",
        "package org.sysui.ext.impl\nclass ShadeExImpl\n",
    )
    write(
        root,
        "SystemUI-core/src/com/android/systemui/shade/Host.kt",
        """package com.android.systemui.shade
// CONV_ADD BEGIN: bad
import org.sysui.ext.impl.ShadeExImpl
// CONV_ADD END
class Host(val ex: ShadeExImpl)
""",
    )
    findings, _, has_fail = run(root)
    assert has_fail
    assert "EXT001" in rules_of(findings, "ERROR")


def test_mirror_eximpl_declared_in_mirror_is_ext011(tmp_path):
    root = make_repo(tmp_path)
    write(
        root,
        "SystemUI-core/src/com/android/systemui/shade/FooExImpl.kt",
        "package com.android.systemui.shade\nclass FooExImpl\n",
    )
    findings, _, has_fail = run(root)
    assert has_fail
    assert "EXT011" in rules_of(findings)


def test_aging_mechanisms_forbidden_even_inside_conv(tmp_path):
    root = make_repo(tmp_path)
    write(
        root,
        "SystemUI-core/src/com/android/systemui/Foo.java",
        """package com.android.systemui;
// CONV_ADD BEGIN: x
if (((OplusUtilsEx) DependencyEx.sDependency.getDependency(OplusUtilsEx.class)).isOplusLogic()) { return; }
// CONV_ADD END
""",
    )
    findings, _, has_fail = run(root)
    assert has_fail
    assert "EXT002" in rules_of(findings, "ERROR")


def test_conv_required_for_non_import_extension_refs(tmp_path):
    root = make_repo(tmp_path)
    write(
        root,
        "SystemUI-core/src/com/android/systemui/shade/Good.java",
        """package com.android.systemui.shade;
import org.sysui.ext.ShadeEx;
public class Good {
    // CONV_ADD BEGIN: hook
    private final ShadeEx ex;
    public Good(ShadeEx ex) { this.ex = ex; }
    // CONV_ADD END
}
""",
    )
    write(
        root,
        "SystemUI-core/src/com/android/systemui/shade/Bad.kt",
        """package com.android.systemui.shade
class Bad(private val ex: org.sysui.ext.ShadeEx)
""",
    )
    findings, _, _ = run(root)
    conv002 = [f for f in findings if f.rule == "CONV002"]
    assert len(conv002) == 1
    assert conv002[0].path.endswith("Bad.kt")


def test_commented_code_not_flagged(tmp_path):
    root = make_repo(tmp_path)
    write(
        root,
        "SystemUI-core/src/com/android/systemui/Commented.java",
        """package com.android.systemui;
// import com.oplus.foo.Bar;
/* DependencyEx.sDependency.getDependency(X.class); */
// CONV_ADD BEGIN: ok
String s = "isOplusLogic";
// CONV_ADD END
""",
    )
    findings, _, has_fail = run(root)
    assert not has_fail, [f.to_dict() for f in findings]


def test_conv_malformed_and_xml_rules(tmp_path):
    root = make_repo(tmp_path)
    write(
        root,
        "SystemUI-core/src/com/android/systemui/BadConv.kt",
        """package com.android.systemui
// CONV_ADD BEGIN: a
// CONV_MOD BEGIN: b
// CONV_MOD END
// CONV_ADD END
// CONV_DEL END
""",
    )
    write(
        root,
        "SystemUI-application/src/main/AndroidManifest.xml",
        """<manifest>
<!CONV_ADD BEGIN: bad>
<!-- CONV_ADD BEGIN: bad xml -->
// CONV_ADD END
</manifest>
""",
    )
    findings, _, has_fail = run(root)
    assert has_fail
    assert "CONV001" in rules_of(findings, "ERROR")
    assert "CONV003" in rules_of(findings, "ERROR")


def test_gradle_dependency_direction(tmp_path):
    root = make_repo(tmp_path)
    write(
        root,
        "SystemUI-core/build.gradle.kts",
        'dependencies {\n  implementation(project(":ext_impl"))\n  implementation(project(":ext_dagger"))\n}\n',
    )
    write(
        root,
        "ext_api/build.gradle.kts",
        'dependencies { implementation(project(":SystemUI-core")) }\n',
    )
    write(
        root,
        "SystemUI-application/build.gradle.kts",
        'dependencies { implementation(project(":ext_dagger")) }\n',
    )
    findings, _, has_fail = run(root)
    ext004 = [f for f in findings if f.rule == "EXT004"]
    assert has_fail
    assert len(ext004) == 3  # 2 in core, 1 in ext_api; application allowed as composition root


def test_god_interface_and_any_container_warn_strict_fails(tmp_path):
    root = make_repo(tmp_path)
    lines = ["package org.sysui.ext", "interface GodEx {"] + [f"    fun op{i}(x: Int): Int" for i in range(30)] + ["    val ctx: Any?"] + ["}"]
    write(root, "ext_api/src/main/kotlin/org/sysui/ext/GodEx.kt", "\n".join(lines))
    findings, _, has_fail = run(root, strict=False)
    assert not has_fail
    assert "EXT005" in rules_of(findings, "WARN")
    assert "EXT008" in rules_of(findings, "WARN")
    _, _, has_fail_strict = run(root, strict=True)
    assert has_fail_strict


def test_impl_downcast_and_mutable_contract(tmp_path):
    root = make_repo(tmp_path)
    write(
        root,
        "ext_impl/src/main/kotlin/org/sysui/ext/impl/BadImpl.kt",
        """package org.sysui.ext.impl
class BadImpl {
    fun run(req: org.sysui.ext.Req) { val v = req.container as String; SystemProperties.getBoolean("x", false) }
}
""",
    )
    write(
        root,
        "ext_api/src/main/kotlin/org/sysui/ext/Req.kt",
        "package org.sysui.ext\ninterface MutEx { var flag: Boolean; fun ok(): Boolean }\n",
    )
    findings, _, has_fail = run(root)
    assert has_fail
    assert "EXT009" in rules_of(findings, "ERROR")
    assert "EXT007" in rules_of(findings, "WARN")
    assert "EXT012" in rules_of(findings, "WARN")


def test_dagger_module_public_field_assignment_storm(tmp_path):
    root = make_repo(tmp_path)
    assigns = "\n".join(f"        obj.field{i} = v{i}" for i in range(10))
    write(
        root,
        "ext_dagger/src/main/kotlin/org/sysui/ext/dagger/FieldModule.kt",
        f"""package org.sysui.ext.dagger
class FieldModule {{
    fun build(obj: Foo): Foo {{
{assigns}
        return obj
    }}
}}
""",
    )
    findings, _, _ = run(root)
    assert "EXT013" in rules_of(findings, "WARN")


def test_package_laundering_eximpl_in_aosp_package(tmp_path):
    root = make_repo(tmp_path)
    write(
        root,
        "ext_impl/src/main/kotlin/com/android/systemui/theme/BadExImpl.kt",
        "package com.android.systemui.theme\nclass BadExImpl\n",
    )
    findings, _, has_fail = run(root)
    assert has_fail
    assert "EXT011" in rules_of(findings, "ERROR")


def test_dagger_sibling_module_drift_detection(tmp_path):
    root = make_repo(tmp_path)
    write(
        root,
        "SystemUI-application/ext-src/com/android/systemui/dagger/ProductSysUIComponent.java",
        """package com.android.systemui.dagger;
@Subcomponent(modules = {AlphaModule.class, ProductExModule.class})
public interface ProductSysUIComponent extends SysUIComponent {}
""",
    )
    cfg = aea.AuditConfig(product_component="SystemUI-application/ext-src/com/android/systemui/dagger/ProductSysUIComponent.java")
    findings, _, has_fail = run(root, cfg)
    assert has_fail
    missing = [f for f in findings if f.rule == "DAGGER101" and f.severity == "ERROR"]
    assert len(missing) == 1
    assert "BetaModule" in missing[0].message


def test_dagger_sibling_module_aligned_passes(tmp_path):
    root = make_repo(tmp_path)
    write(
        root,
        "SystemUI-application/ext-src/com/android/systemui/dagger/ProductSysUIComponent.java",
        """package com.android.systemui.dagger;
@Subcomponent(modules = {BetaModule.class, AlphaModule.class, ProductExModule.class})
public interface ProductSysUIComponent extends SysUIComponent {}
""",
    )
    cfg = aea.AuditConfig(product_component="SystemUI-application/ext-src/com/android/systemui/dagger/ProductSysUIComponent.java")
    findings, _, has_fail = run(root, cfg)
    assert not has_fail, [f.to_dict() for f in findings]


def test_unconfigured_parallel_graph_warns_ext014(tmp_path):
    root = make_repo(tmp_path)
    write(
        root,
        "SystemUI-application/ext-src/com/android/systemui/dagger/ProductSysUIComponent.java",
        "package com.android.systemui.dagger;\ninterface ProductSysUIComponent\n",
    )
    findings, _, has_fail = run(root)
    assert not has_fail
    assert "EXT014" in rules_of(findings, "WARN")


def test_framework_package_outside_conv_in_mirror_blocked(tmp_path):
    root = make_repo(tmp_path)
    write(
        root,
        "SystemUI-core/src/com/android/systemui/X.kt",
        "package com.android.systemui\nval f = org.aosp.sysui.ext.api.FeatureFlag.boolean(\"x\")\n",
    )
    findings, _, has_fail = run(root)
    assert has_fail
    assert "CONV002" in rules_of(findings, "ERROR")


def test_cli_json_output_and_exit_codes(tmp_path, capsys):
    root = make_repo(tmp_path)
    rc = aea.main(["--repo-root", str(root), "--format", "json"])
    assert rc == 0
    payload = json.loads(capsys.readouterr().out)
    assert payload["pass"] is True
    assert payload["stats"]["errors"] == 0
