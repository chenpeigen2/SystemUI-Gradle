#!/usr/bin/env python3
"""Architecture & anti-aging audit for OPPO-style SystemUI extensions.

Pure standard-library Python 3.11+. Designed for this repository's AOSP mirror
rules (Rule C/B, ADR 0004 CONV markup) and the modernized OPPO-style SysUI Ext Framework
(single Dagger composition root, reactive @Inject Ex objects, no DependencyEx, no parallel full Dagger graphs).

Usage (from repository root):
    uv run python .agents/skills/systemui-oppo-ext-architecture/scripts/audit_ext_architecture.py
    uv run python .agents/skills/systemui-oppo-ext-architecture/scripts/audit_ext_architecture.py --strict
    uv run python .agents/skills/systemui-oppo-ext-architecture/scripts/audit_ext_architecture.py --format json
"""
from __future__ import annotations

import argparse
import json
import re
import sys
from dataclasses import asdict, dataclass, field
from pathlib import Path

RULE_HINTS = {
    "CONV001": "Fix unbalanced, nested, or kind-mismatched CONV_* BEGIN/END blocks (ADR 0004).",
    "CONV002": "Wrap non-import extension references in AOSP mirror files with // CONV_ADD BEGIN/END.",
    "CONV003": "In XML use three independent <!-- --> comments; never // or <!CONV (breaks AAPT2).",
    "EXT001": "AOSP mirror code must only reference extension interfaces (*Ex / contract), never Impl or com.oplus.",
    "EXT002": "Do not reintroduce OPPO aging mechanisms (DependencyEx service locator, isOplusLogic/usingSysUiCustom flags).",
    "EXT004": "Keep Gradle dependency direction: interface <- core, interface <- impl, impl <- dagger/composition root.",
    "EXT005": "Split god *Ex interfaces by host capability/domain; keep single-host cohesive contracts small.",
    "EXT007": "Avoid scattered SystemProperties switches inside impl; inject configuration/feature-flag providers.",
    "EXT008": "Replace Any? container/host escape hatches with explicit value fields or narrow host capability interfaces.",
    "EXT009": "Remove unchecked downcasts of untyped host containers and instanceof/is *ExImpl type tests.",
    "EXT010": "Use consistent naming: interface *Ex, implementation *ExImpl (not Ext/Imp/ExImp/Exlmpl).",
    "EXT011": "Do not put *ExImpl business classes into com.android.systemui packages (package laundering).",
    "EXT012": "Do not expose mutable 'var' fields on extension contracts; use immutable values or methods.",
    "EXT013": "Do not hand-assemble dozens of public fields in Dagger modules; use @Inject constructor parameters.",
    "EXT014": "Avoid duplicating full AOSP subcomponent module lists; install a focused product @Module in one composition root.",
    "DAGGER101": "Upstream ReferenceSysUIComponent module missing in Product graph; sync QPR module list before build.",
    "DAGGER102": "Unexpected Product-only module; keep shared AOSP modules aligned or declare it in product_only_modules.",
}


@dataclass
class Finding:
    rule: str
    severity: str  # ERROR, WARN, INFO
    path: str
    line: int
    message: str
    hint: str = ""

    def __post_init__(self) -> None:
        if not self.hint:
            self.hint = RULE_HINTS.get(self.rule, "")

    def to_dict(self) -> dict:
        return asdict(self)


@dataclass
class AuditConfig:
    composition_modules: list[str] = field(
        default_factory=lambda: ["SystemUI-application", "app"]
    )
    reference_component: str = (
        "SystemUI-application/src/com/android/systemui/dagger/ReferenceSysUIComponent.java"
    )
    product_component: str = ""  # empty -> auto-discover ProductSysUIComponent in non-mirror roots
    reference_only_modules: list[str] = field(
        default_factory=lambda: ["ExDefaultModule", "DefaultExModule", "AddonDaggerModule"]
    )
    product_only_modules: list[str] = field(
        default_factory=lambda: ["ProductExModule", "ExProductModule", "ExtProductModule", "ProductExHelloModule"]
    )
    ext_package_prefixes: list[str] = field(
        default_factory=lambda: ["org.aosp.sysui.ext", "org.sysui.ext", "com.android.systemui.addon"]
    )
    max_ex_methods: int = 25
    max_field_assignments: int = 8

    @classmethod
    def from_json_file(cls, path: Path) -> "AuditConfig":
        data = json.loads(path.read_text(encoding="utf-8"))
        cfg = cls()
        for k, v in data.items():
            if not hasattr(cfg, k):
                raise ValueError(f"Unknown audit config key: {k}")
            setattr(cfg, k, v)
        return cfg


CONV_RE = re.compile(r"\bCONV_(ADD|MOD|DEL)\s+(BEGIN|END)\b")


def find_repo_root(explicit: str | None = None) -> Path:
    if explicit:
        return Path(explicit).resolve()
    candidates = [Path.cwd(), *Path.cwd().parents, Path(__file__).resolve()]
    for start in candidates:
        for p in [start, *start.parents]:
            if (p / "settings.gradle.kts").is_file() and (p / "AGENTS.md").is_file():
                return p.resolve()
    raise RuntimeError("Cannot locate repository root; pass --repo-root explicitly.")


def rel_posix(path: Path, repo_root: Path) -> str:
    try:
        return path.resolve().relative_to(repo_root.resolve()).as_posix()
    except ValueError:
        return path.as_posix()


def strip_comments(text: str) -> str:
    """Replace // and /* */ comments with spaces, preserving line numbers and strings."""
    out = list(text)
    i, n = 0, len(text)
    state = "code"  # code, line, block, str, rawstr, char
    block_depth = 0
    while i < n:
        ch = text[i]
        nxt = text[i + 1] if i + 1 < n else ""
        if state == "code":
            if ch == "/" and nxt == "/":
                out[i] = out[i + 1] = " "
                i += 2
                state = "line"
                continue
            if ch == "/" and nxt == "*":
                out[i] = out[i + 1] = " "
                i += 2
                state = "block"
                block_depth = 1
                continue
            if text.startswith('"""', i):
                i += 3
                state = "rawstr"
                continue
            if ch == '"':
                state = "str"
            elif ch == "'":
                state = "char"
            i += 1
        elif state == "line":
            if ch == "\n":
                state = "code"
            else:
                out[i] = " "
            i += 1
        elif state == "block":
            if ch == "/" and nxt == "*":
                out[i] = out[i + 1] = " "
                block_depth += 1
                i += 2
                continue
            if ch == "*" and nxt == "/":
                out[i] = out[i + 1] = " "
                block_depth -= 1
                i += 2
                if block_depth == 0:
                    state = "code"
                continue
            if ch != "\n":
                out[i] = " "
            i += 1
        elif state == "str":
            if ch == "\\":
                i += 2
                continue
            if ch == '"' or ch == "\n":
                state = "code"
            i += 1
        elif state == "rawstr":
            if text.startswith('"""', i):
                i += 3
                state = "code"
            else:
                i += 1
        else:  # char
            if ch == "\\":
                i += 2
                continue
            if ch == "'" or ch == "\n":
                state = "code"
            i += 1
    return "".join(out)


def mask_literals(clean: str) -> str:
    """Mask string/char literal contents in already comment-stripped code (keeps length and newlines)."""
    out = list(clean)
    i, n = 0, len(clean)
    state = "code"
    while i < n:
        ch = clean[i]
        if state == "code":
            if clean.startswith('"""', i):
                out[i] = out[i + 1] = out[i + 2] = " "
                i += 3
                state = "rawstr"
                continue
            if ch == '"':
                out[i] = " "
                state = "str"
            elif ch == "'":
                out[i] = " "
                state = "char"
            i += 1
        elif state == "str":
            if ch == "\\":
                out[i] = out[i + 1] = " "
                i += 2
                continue
            if ch == '"':
                state = "code"
            elif ch != "\n":
                out[i] = " "
            i += 1
        elif state == "rawstr":
            if clean.startswith('"""', i):
                out[i] = out[i + 1] = out[i + 2] = " "
                i += 3
                state = "code"
            else:
                if ch != "\n":
                    out[i] = " "
                i += 1
        else:
            if ch == "\\":
                out[i] = out[i + 1] = " "
                i += 2
                continue
            if ch == "'":
                state = "code"
            elif ch != "\n":
                out[i] = " "
            i += 1
    return "".join(out)


def scan_conv_blocks(text: str, rel: str, is_xml: bool = False) -> tuple[list[tuple[int, int]], list[Finding]]:
    findings: list[Finding] = []
    stack: list[tuple[str, int]] = []
    ranges: list[tuple[int, int]] = []
    for lineno, raw in enumerate(text.split("\n"), start=1):
        if is_xml and CONV_RE.search(raw):
            s = raw.strip()
            if not (s.startswith("<!--") and s.endswith("-->")):
                findings.append(Finding("CONV003", "ERROR", rel, lineno, f"Malformed XML CONV comment: {s[:80]}"))
        for m in CONV_RE.finditer(raw):
            kind, action = m.group(1), m.group(2)
            if action == "BEGIN":
                if stack:
                    findings.append(
                        Finding("CONV001", "ERROR", rel, lineno,
                                f"Nested CONV_{kind} BEGIN inside open CONV_{stack[-1][0]} (line {stack[-1][1]})")
                    )
                stack.append((kind, lineno))
            else:
                if not stack:
                    findings.append(Finding("CONV001", "ERROR", rel, lineno, f"Orphan CONV_{kind} END"))
                else:
                    bkind, blineno = stack.pop()
                    ranges.append((blineno, lineno))
                    if bkind != kind:
                        findings.append(
                            Finding("CONV001", "ERROR", rel, lineno,
                                    f"CONV_{kind} END does not match CONV_{bkind} BEGIN at line {blineno}")
                        )
    for kind, blineno in stack:
        findings.append(Finding("CONV001", "ERROR", rel, blineno, f"Unclosed CONV_{kind} BEGIN"))
    return ranges, findings


def in_ranges(lineno: int, ranges: list[tuple[int, int]]) -> bool:
    return any(a <= lineno <= b for a, b in ranges)


def extract_package(text: str) -> str:
    m = re.search(r"^\s*package\s+([\w.]+)", text, re.M)
    return m.group(1) if m else ""


def load_source_mappings(repo_root: Path) -> list[tuple[str, str]]:
    """Extract (project_module, project_src_root) from tools/check_source_alignment.py without executing it."""
    tool = repo_root / "tools" / "check_source_alignment.py"
    pairs: list[tuple[str, str]] = []
    if tool.is_file():
        txt = tool.read_text(encoding="utf-8", errors="ignore")
        for m in re.finditer(r'\bM\(\[.*?\],\s*"([^"]+)"\s*,\s*"([^"]+)"', txt):
            pairs.append((m.group(1), m.group(2)))
    if not pairs:
        pairs = [
            ("SystemUI-core", "src"),
            ("SystemUI-application", "src"),
            ("SystemUI-common", "src"),
        ]
    return list(dict.fromkeys(pairs))


def is_source_file(p: Path) -> bool:
    return p.suffix in {".kt", ".java"} and "build" not in p.parts and ".gradle" not in p.parts


def collect_source_files(base: Path) -> list[Path]:
    if not base.exists():
        return []
    return sorted(p for p in base.rglob("*") if p.is_file() and is_source_file(p))


def iter_interfaces(text: str) -> list[tuple[str, str, int]]:
    """Yield (interface_name, body_text, start_line_offset_index) for interface declarations."""
    results: list[tuple[str, str, int]] = []
    for m in re.finditer(r"\binterface\s+([A-Za-z_]\w*)[^{]*\{", text):
        name = m.group(1)
        start = m.end()
        depth = 1
        i = start
        while i < len(text) and depth > 0:
            if text[i] == "{":
                depth += 1
            elif text[i] == "}":
                depth -= 1
            i += 1
        body = text[start : i - 1]
        results.append((name, body, start))
    return results


def count_methods_in_interface(body: str) -> int:
    # Strip nested bodies (e.g. fun ... { ... } lambdas counted once by their signature)
    kotlin_funs = re.findall(r"\bfun\s+(?:<[^>]+>\s*)?\w+\s*\(", body)
    java_methods = re.findall(
        r"^\s*(?:public\s+|default\s+|static\s+|synchronized\s+)*[\w<>\[\]?,\s.]+\s+\w+\s*\([^;{}]*\)\s*(?:default\s*[^;]+)?[;{]",
        body,
        re.M,
    )
    return max(len(kotlin_funs), len(java_methods))


def find_brace_blocks(text: str) -> list[tuple[int, int, str]]:
    blocks: list[tuple[int, int, str]] = []
    for m in re.finditer(r"\)\s*(?::\s*[^{]+)?\{\s*", text):
        start = m.end()
        depth = 1
        i = start
        while i < len(text) and depth > 0:
            if text[i] == "{":
                depth += 1
            elif text[i] == "}":
                depth -= 1
            i += 1
        blocks.append((start, i, text[start : i - 1]))
    return blocks


def audit_mirror_file(
    path: Path,
    repo_root: Path,
    cfg: AuditConfig,
    impl_packages: list[str],
) -> list[Finding]:
    rel = rel_posix(path, repo_root)
    text = path.read_bytes().decode("utf-8", errors="replace").replace("\r\n", "\n")
    clean = strip_comments(text)
    masked = mask_literals(clean)
    ranges, findings = scan_conv_blocks(text, rel)
    raw_lines = text.split("\n")
    clean_lines = masked.split("\n")

    for idx, cl in enumerate(clean_lines):
        lineno = idx + 1
        in_conv = in_ranges(lineno, ranges)
        stripped = cl.strip()

        if re.search(r"^\s*import\s+com\.oplus(os)?\b", cl):
            findings.append(Finding("EXT001", "ERROR", rel, lineno, "AOSP mirror imports com.oplus*"))
        if re.search(r"\b(DependencyEx|createDependencyEx)\b", cl):
            findings.append(Finding("EXT002", "ERROR", rel, lineno, "AOSP mirror references DependencyEx"))
        elif re.search(r"\bsDependency\b", cl) and (in_conv or not rel.endswith("Dependency.java")):
            findings.append(Finding("EXT002", "ERROR", rel, lineno, "Newly added sDependency static service locator reference"))
        if re.search(r"\b(isOplusLogic|usingSysUiCustom)\b", cl):
            findings.append(Finding("EXT002", "ERROR", rel, lineno, "AOSP mirror uses identity mode switch"))

        if re.search(r"\bclass\s+\w*(?:ExImpl|ExImp|Exlmpl)\b", cl):
            findings.append(Finding("EXT011", "ERROR", rel, lineno, "Mirror file declares *ExImpl business class"))

        m_cast = re.search(r"\b(?:instanceof|is)\s+([\w.]*(?:ExImpl|ExImp|Exlmpl))\b", cl)
        if m_cast:
            findings.append(
                Finding("EXT009", "ERROR", rel, lineno, f"Type test against implementation class {m_cast.group(1)}")
            )

        m_imp = re.search(r"^\s*import\s+([\w.]+)\s*;?\s*$", cl)
        if m_imp:
            imp_target = m_imp.group(1)
            pkg = imp_target.rsplit(".", 1)[0] if "." in imp_target else ""
            if any(pkg == p or pkg.startswith(p + ".") for p in impl_packages):
                findings.append(
                    Finding("EXT001", "ERROR", rel, lineno, f"AOSP mirror imports Impl package: {imp_target}")
                )

        # Non-import extension contract references outside CONV blocks (imports exempt by ADR 0004 #4)
        if not in_conv and stripped and not stripped.startswith("import ") and not stripped.startswith("package "):
            for pref in cfg.ext_package_prefixes:
                if pref and pref in cl:
                    findings.append(
                        Finding("CONV002", "ERROR", rel, lineno,
                                f"Reference to extension package '{pref}' outside CONV block")
                    )
                    break

        # Impl class name used directly outside import, even inside CONV (preventing lazy hard coupling)
        if not stripped.startswith("import "):
            m_direct = re.search(r"\b([A-Z]\w*(?:ExImpl|ExImp))\b", cl)
            if m_direct and (("new " + m_direct.group(1)) in cl or m_direct.group(1) + ".class" in cl):
                findings.append(
                    Finding("EXT001", "ERROR", rel, lineno, f"Direct reference to Impl class {m_direct.group(1)}")
                )

    # XML CONV balance for adjacent manifests is handled separately.
    _ = raw_lines
    return findings


def audit_ext_file(
    path: Path,
    repo_root: Path,
    cfg: AuditConfig,
    module_kind: str,  # api | impl | dagger | glue
    dagger_packages: list[str],
) -> list[Finding]:
    rel = rel_posix(path, repo_root)
    text = path.read_bytes().decode("utf-8", errors="replace").replace("\r\n", "\n")
    clean = strip_comments(text)
    masked = mask_literals(clean)
    findings: list[Finding] = []

    for m in re.finditer(r"\b(DependencyEx|createDependencyEx|sDependency|isOplusLogic|usingSysUiCustom)\b", masked):
        lineno = clean.count("\n", 0, m.start()) + 1
        findings.append(Finding("EXT002", "ERROR", rel, lineno, f"Forbidden aging mechanism: {m.group(1)}"))

    pkg = extract_package(clean)
    stem = path.stem
    if pkg.startswith("com.android.systemui.") and re.search(r"\bclass\s+\w*ExImpl\b", clean):
        lineno = clean[: clean.index("class")].count("\n") + 1
        findings.append(Finding("EXT011", "ERROR", rel, lineno, f"{stem} placed in AOSP package {pkg}"))

    if re.search(r"(?:ExImp|Exlmpl|Imp)$", stem):
        lineno = next((i + 1 for i, l in enumerate(clean.split("\n")) if stem in l and ("class " in l or "object " in l)), 1)
        findings.append(Finding("EXT010", "WARN", rel, lineno, f"Non-standard implementation suffix in {stem}"))

    if module_kind == "api":
        for name, body, start_pos in iter_interfaces(clean):
            if not (name.endswith("Ex") or "Addon" in name):
                continue
            base_line = clean.count("\n", 0, start_pos) + 1
            n_methods = count_methods_in_interface(body)
            if n_methods > cfg.max_ex_methods:
                findings.append(
                    Finding("EXT005", "WARN", rel, base_line,
                            f"{name} declares {n_methods} methods (max {cfg.max_ex_methods})")
                )
            for vm in re.finditer(r"^\s*(?:public\s+|private\s+)?var\s+\w+\s*:", body, re.M):
                findings.append(
                    Finding("EXT012", "WARN", rel, base_line + body[: vm.start()].count("\n") + 1,
                            f"Mutable 'var' member in {name} contract")
                )

        for m in re.finditer(r"(?:val|var)\s+(\w+)\s*:\s*Any\??(?![\w>])|(?<=[(,])\s*(\w+)\s*:\s*Any\??(?![\w>])", clean):
            lineno = clean.count("\n", 0, m.start()) + 1
            findings.append(
                Finding("EXT008", "WARN", rel, lineno, f"Untyped '{m.group(1) or m.group(2)}: Any?' escape hatch in contract")
            )

    if module_kind == "impl":
        for m in re.finditer(r"\.container\s+as\??\s+[A-Za-z_]", clean):
            lineno = clean.count("\n", 0, m.start()) + 1
            findings.append(Finding("EXT009", "ERROR", rel, lineno, "Downcast of untyped .container"))
        for m in re.finditer(r"^\s*import\s+([\w.]+)\s*$", clean, re.M):
            target = m.group(1)
            tpkg = target.rsplit(".", 1)[0] if "." in target else ""
            if any(tpkg == dp or tpkg.startswith(dp + ".") for dp in dagger_packages):
                lineno = clean.count("\n", 0, m.start()) + 1
                findings.append(Finding("EXT004", "ERROR", rel, lineno, f"Impl imports dagger wiring package {tpkg}"))
        for m in re.finditer(r"SystemProperties\.(?:getBoolean|getInt|get)\s*\(", clean):
            lineno = clean.count("\n", 0, m.start()) + 1
            findings.append(Finding("EXT007", "WARN", rel, lineno, "Scattered SystemProperties read in Impl"))

    if module_kind == "dagger":
        for block_start, _, body in find_brace_blocks(clean):
            assignments = re.findall(r"\b(?!this\b)([a-z]\w*)\.([A-Za-z_]\w*)\s*=(?!=)", body)
            by_recv: dict[str, set[str]] = {}
            for recv, prop in assignments:
                by_recv.setdefault(recv, set()).add(prop)
            for recv, props in by_recv.items():
                if len(props) >= cfg.max_field_assignments:
                    pos = body.find(recv + ".")
                    # find position relative to file
                    lineno = clean.count("\n", 0, block_start + pos) + 1
                    findings.append(
                        Finding("EXT013", "WARN", rel, lineno,
                                f"Module method assigns {len(props)} public properties on '{recv}'")
                    )
    return findings


def audit_gradle_files(repo_root: Path, cfg: AuditConfig) -> list[Finding]:
    findings: list[Finding] = []
    for bfile in sorted(repo_root.glob("*/build.gradle.kts")):
        mod_name = bfile.parent.name
        txt = bfile.read_text(encoding="utf-8", errors="ignore")
        deps = re.findall(r'project\(\s*"(:[^"]+)"\s*\)', txt)
        dep_names = [d.lstrip(":") for d in deps]
        is_mirror = mod_name.startswith("SystemUI-")
        is_api_mod = mod_name in {"addon_interface", "ext_api", "ext_interface"} or mod_name.endswith("_interface")
        for idx, l in enumerate(txt.split("\n"), start=1):
            if "project(" not in l:
                continue
            for d in re.findall(r'project\(\s*"(:[^"]+)"\s*\)', l):
                dep = d.lstrip(":")
                dep_l = dep.lower()
                looks_impl = dep_l.endswith("_impl") or dep_l == "impl" or dep_l.endswith("_impl_android")
                looks_dagger = dep_l.endswith("_dagger") or dep_l.endswith("dagger")
                if is_mirror and mod_name not in cfg.composition_modules and (looks_impl or looks_dagger):
                    findings.append(
                        Finding("EXT004", "ERROR", rel_posix(bfile, repo_root), idx,
                                f"Mirror module {mod_name} depends on {dep}; only interface dependency is allowed")
                    )
                if is_api_mod and (dep.startswith("SystemUI-") or looks_impl or looks_dagger):
                    findings.append(
                        Finding("EXT004", "ERROR", rel_posix(bfile, repo_root), idx,
                                f"Interface module {mod_name} must not depend on {dep}")
                    )
        _ = deps, dep_names
    return findings


def parse_subcomponent_modules(path: Path) -> tuple[list[str], int]:
    """Return (module simple names, annotation line number) for @Subcomponent(modules=...)."""
    if not path.is_file():
        return [], 0
    txt = path.read_text(encoding="utf-8", errors="replace")
    m = re.search(r"@Subcomponent\s*\(", txt)
    if not m:
        return [], 0
    start = m.end() - 1
    depth = 0
    i = start
    while i < len(txt):
        if txt[i] == "(":
            depth += 1
        elif txt[i] == ")":
            depth -= 1
            if depth == 0:
                break
        i += 1
    block = txt[start : i + 1]
    mods: list[str] = []
    mm = re.search(r"modules\s*=\s*[\{\[]", block)
    if mm:
        bstart = mm.end() - 1
        open_ch = block[bstart]
        close_ch = "}" if open_ch == "{" else "]"
        bend = block.find(close_ch, bstart)
        body = block[bstart + 1 : bend if bend != -1 else len(block)]
        for entry in re.finditer(r"([\w.]+)\s*(?:::class|\.class)", body):
            mods.append(entry.group(1).split(".")[-1])
    return mods, txt.count("\n", 0, m.start()) + 1


def audit_dagger_graphs(repo_root: Path, cfg: AuditConfig) -> list[Finding]:
    ref_path = repo_root / cfg.reference_component
    findings: list[Finding] = []
    ref_mods, _ = parse_subcomponent_modules(ref_path)
    if not ref_mods:
        return findings

    prod_rel = cfg.product_component
    prod_path: Path | None = None
    if prod_rel:
        prod_path = repo_root / prod_rel
    else:
        # Warn on newly introduced parallel full SystemUI Dagger subcomponents in ext-src (QPR drift risk).
        ext_src = repo_root / "SystemUI-application" / "ext-src"
        if ext_src.exists():
            for p in sorted(ext_src.rglob("*.java")) + sorted(ext_src.rglob("*.kt")):
                if p.stem in {"ProductSysUIComponent", "ExtProductSysUIComponent"}:
                    findings.append(
                        Finding("EXT014", "WARN", rel_posix(p, repo_root), 1,
                                f"Parallel SystemUI subcomponent {p.stem} duplicates AOSP module lists; prefer single composition root module")
                    )
        return findings

    if not prod_path.is_file():
        return findings

    prod_mods, prod_anno_line = parse_subcomponent_modules(prod_path)
    ref_set = set(ref_mods)
    prod_set = set(prod_mods)
    ref_only = set(cfg.reference_only_modules) | {m for m in ref_set if m.endswith("DefaultExModule")}
    prod_only = set(cfg.product_only_modules) | {m for m in prod_set if m.endswith("ProductExModule")}

    baseline = ref_set - ref_only
    missing = sorted(baseline - prod_set)
    for name in missing:
        findings.append(
            Finding("DAGGER101", "ERROR", rel_posix(ref_path, repo_root), 1,
                    f"Module {name} is in ReferenceSysUIComponent but missing in {prod_path.name}")
        )
    extra = sorted(prod_set - baseline - prod_only)
    for name in extra:
        findings.append(
            Finding("DAGGER102", "WARN", rel_posix(prod_path, repo_root), prod_anno_line,
                    f"Product-only module {name} not in Reference baseline; declare it in product_only_modules if intentional")
        )
    findings.append(
        Finding("DAGGER101", "INFO", rel_posix(prod_path, repo_root), prod_anno_line,
                f"Dagger module graph check: reference={len(ref_mods)}, product={len(prod_mods)}, shared_baseline={len(baseline & prod_set)}")
    )
    return findings


def classify_ext_module(mod_name: str) -> str | None:
    ml = mod_name.lower()
    if ml == "sysui_ext_product":
        return "dagger"  # product composition root: allowed to bind Impl classes, checked for redlines
    if mod_name in {"addon_interface", "ext_api", "ext_interface"} or ml.endswith("_interface") or ml.endswith("_api"):
        return "api"
    if mod_name in {"addon_dagger", "ext_dagger"} or ml.endswith("_dagger"):
        return "dagger"
    if ml == "sysui_ext_runtime":
        return "impl"
    if mod_name in {"addon_impl", "ext_impl"} or ml.endswith("_impl"):
        return "impl"
    return None


def run_audit(
    repo_root: Path,
    cfg: AuditConfig,
    only_paths: list[str] | None = None,
) -> tuple[list[Finding], dict]:
    mirror_roots = [(mod, sub) for mod, sub in load_source_mappings(repo_root)]
    mirror_files: list[Path] = []
    for mod, sub in mirror_roots:
        mirror_files.extend(collect_source_files(repo_root / mod / sub))
    # Also scan manifest XML for CONV XML comment discipline
    manifest = repo_root / "SystemUI-application" / "src" / "main" / "AndroidManifest.xml"

    ext_modules: list[tuple[str, str]] = []  # (module_name, kind)
    for d in sorted(repo_root.iterdir()):
        if d.is_dir() and not d.name.startswith(".") and d.name not in {"build", "app"}:
            kind = classify_ext_module(d.name)
            if kind:
                ext_modules.append((d.name, kind))

    api_files: list[Path] = []
    impl_files: list[Path] = []
    dagger_files: list[Path] = []
    ext_by_kind: dict[Path, str] = {}
    for mod_name, kind in ext_modules:
        for f in collect_source_files(repo_root / mod_name):
            ext_by_kind[f.resolve()] = kind
            if kind == "api":
                api_files.append(f)
            elif kind == "impl":
                impl_files.append(f)
            elif kind == "dagger":
                dagger_files.append(f)

    ext_src_root = repo_root / "SystemUI-application" / "ext-src"
    glue_files = collect_source_files(ext_src_root)

    def pkg_set(files: list[Path]) -> list[str]:
        pkgs = set()
        for f in files:
            p = extract_package(strip_comments(f.read_bytes().decode("utf-8", errors="replace")))
            if p:
                pkgs.add(p)
        return sorted(pkgs, key=len, reverse=True)

    impl_packages = pkg_set(impl_files)
    dagger_packages = pkg_set(dagger_files)

    selected: set[Path] | None = None
    if only_paths:
        selected = {(repo_root / p).resolve() if not Path(p).is_absolute() else Path(p).resolve() for p in only_paths}

    def wanted(p: Path) -> bool:
        return selected is None or p.resolve() in selected

    findings: list[Finding] = []
    mirror_scanned = 0
    for p in sorted(set(mirror_files)):
        if not wanted(p):
            continue
        mirror_scanned += 1
        findings.extend(audit_mirror_file(p, repo_root, cfg, impl_packages))

    if wanted(manifest) and manifest.is_file():
        mtxt = manifest.read_text(encoding="utf-8", errors="replace").replace("\r\n", "\n")
        _, mfind = scan_conv_blocks(mtxt, rel_posix(manifest, repo_root), is_xml=True)
        findings.extend(mfind)

    ext_scanned = 0
    for f, kind in sorted(ext_by_kind.items(), key=lambda kv: str(kv[0])):
        if not wanted(f):
            continue
        ext_scanned += 1
        findings.extend(audit_ext_file(f, repo_root, cfg, kind, dagger_packages))
    for f in glue_files:
        if not wanted(f):
            continue
        ext_scanned += 1
        findings.extend(audit_ext_file(f, repo_root, cfg, "glue", dagger_packages))

    if selected is None or selected == set():
        findings.extend(audit_gradle_files(repo_root, cfg))
        findings.extend(audit_dagger_graphs(repo_root, cfg))
    else:
        # Still run gradle & dagger graph checks if config files are in selected or run by default on full audit only.
        pass

    findings.sort(key=lambda x: (x.path, x.line, x.rule, x.severity))
    errors = sum(1 for f in findings if f.severity == "ERROR")
    warns = sum(1 for f in findings if f.severity == "WARN")
    infos = sum(1 for f in findings if f.severity == "INFO")
    stats = {
        "errors": errors,
        "warnings": warns,
        "infos": infos,
        "mirror_files_scanned": mirror_scanned,
        "extension_files_scanned": ext_scanned,
        "mirror_roots_loaded": len(mirror_roots),
    }
    return findings, stats


def build_arg_parser() -> argparse.ArgumentParser:
    p = argparse.ArgumentParser(description="Audit SystemUI OPPO-style extension architecture and anti-aging redlines.")
    p.add_argument("--repo-root", default=None, help="Repository root (default: auto-detect from cwd/script).")
    p.add_argument("--config", default=None, help="JSON config file overriding default AuditConfig fields.")
    p.add_argument("--strict", action="store_true", help="Exit non-zero on WARN as well as ERROR.")
    p.add_argument("--format", choices=["text", "json"], default="text", help="Output format.")
    p.add_argument("--paths", nargs="*", default=None, help="Only audit specific source files (repo-relative or absolute).")
    p.add_argument("--reference-component", default=None, help="Repo-relative ReferenceSysUIComponent path.")
    p.add_argument("--product-component", default=None, help="Repo-relative ProductSysUIComponent path.")
    p.add_argument("--max-ex-methods", type=int, default=None, help="Max methods before god-interface WARN.")
    p.add_argument("--reference-only-module", action="append", default=[], help="Extra module allowed only in Reference graph (repeatable).")
    p.add_argument("--product-only-module", action="append", default=[], help="Extra module allowed only in Product graph (repeatable).")
    p.add_argument("--ext-package-prefix", action="append", default=[], help="Extra extension package prefix that must appear inside CONV in mirrors.")
    return p


def main(argv: list[str] | None = None) -> int:
    for stream in (sys.stdout, sys.stderr):
        if hasattr(stream, "reconfigure"):
            try:
                stream.reconfigure(encoding="utf-8")
            except Exception:
                pass
    args = build_arg_parser().parse_args(argv)
    try:
        root = find_repo_root(args.repo_root)
        cfg = AuditConfig.from_json_file(Path(args.config)) if args.config else AuditConfig()
    except Exception as exc:
        print(f"Config error: {exc}", file=sys.stderr)
        return 2

    if args.reference_component:
        cfg.reference_component = args.reference_component
    if args.product_component:
        cfg.product_component = args.product_component
    if args.max_ex_methods is not None:
        cfg.max_ex_methods = args.max_ex_methods
    if args.reference_only_module:
        cfg.reference_only_modules = sorted(set(cfg.reference_only_modules) | set(args.reference_only_module))
    if args.product_only_module:
        cfg.product_only_modules = sorted(set(cfg.product_only_modules) | set(args.product_only_module))
    if args.ext_package_prefix:
        cfg.ext_package_prefixes = sorted(set(cfg.ext_package_prefixes) | set(args.ext_package_prefix))

    findings, stats = run_audit(root, cfg, args.paths)
    has_fail = stats["errors"] > 0 or (args.strict and stats["warnings"] > 0)

    if args.format == "json":
        payload = {
            "repo_root": str(root),
            "strict": args.strict,
            "pass": not has_fail,
            "stats": stats,
            "findings": [f.to_dict() for f in findings],
        }
        print(json.dumps(payload, ensure_ascii=False, indent=2))
    else:
        for f in findings:
            tag = f"{f.rule} [{f.severity}]"
            print(f"{tag} {f.path}:{f.line}: {f.message}")
            if f.hint and f.severity != "INFO":
                print(f"    -> {f.hint}")
        print(
            f"SUMMARY errors={stats['errors']} warnings={stats['warnings']} infos={stats['infos']} "
            f"mirror_files={stats['mirror_files_scanned']} ext_files={stats['extension_files_scanned']} "
            f"strict={args.strict} result={'FAIL' if has_fail else 'PASS'}"
        )
    return 1 if has_fail else 0


if __name__ == "__main__":
    raise SystemExit(main())
