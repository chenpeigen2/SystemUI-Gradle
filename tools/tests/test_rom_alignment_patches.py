from __future__ import annotations

import io
import struct
import subprocess
import sys
import zipfile
from pathlib import Path

TOOLS_DIR = Path(__file__).resolve().parents[1]
if str(TOOLS_DIR) not in sys.path:
    sys.path.insert(0, str(TOOLS_DIR))

from package_flags_jar_patched import patch_boolean_method_in_class, patch_boolean_method_in_jar
from patch_aar_class_constants import patch_aar_file, patch_class_int_constants


def _make_class_with_two_ints(a: int, b: int) -> bytes:
    cp = b"\x03" + struct.pack(">I", a) + b"\x03" + struct.pack(">I", b)
    return b"\xca\xfe\xba\xbe" + b"\x00\x00\x00\x34" + struct.pack(">H", 3) + cp + b"\x00\x00"


def test_patch_class_int_constants_in_place() -> None:
    cls = _make_class_with_two_ints(0x010700FC, 42)
    out, changed = patch_class_int_constants(cls, {0x010700FC: 0x010700FB})
    assert changed == 1 and len(out) == len(cls)
    assert struct.unpack_from(">I", out, 11)[0] == 0x010700FB
    assert struct.unpack_from(">I", out, 16)[0] == 42


def test_patch_aar_file_preserves_resources(tmp_path: Path) -> None:
    cls = _make_class_with_two_ints(100, 200)
    inner_buf = io.BytesIO()
    with zipfile.ZipFile(inner_buf, "w") as z:
        z.writestr("A.class", cls)
        z.writestr("res/keep.txt", "keep")
    aar_in = tmp_path / "Lib.aar"
    with zipfile.ZipFile(aar_in, "w") as z:
        z.writestr("classes.jar", inner_buf.getvalue())
        z.writestr("AndroidManifest.xml", "<manifest/>")
    aar_out = tmp_path / "Lib-out.aar"
    assert patch_aar_file(aar_in, aar_out, {200: 201}) == 1
    with zipfile.ZipFile(aar_out) as z, zipfile.ZipFile(io.BytesIO(z.read("classes.jar"))) as zj:
        assert zj.read("res/keep.txt") == b"keep"
        patched_cls = zj.read("A.class")
        assert struct.unpack_from(">I", patched_cls, 11)[0] == 100
        assert struct.unpack_from(">I", patched_cls, 16)[0] == 201


def test_patch_boolean_method_flips_iconst(tmp_path: Path) -> None:
    src = tmp_path / "DummyFlags.java"
    src.write_text(
        "public class DummyFlags {\n"
        "    public boolean dualShade() { return false; }\n"
        "    public boolean composeBouncer() { return false; }\n"
        "}\n",
        encoding="utf-8",
    )
    subprocess.run(["javac", str(src)], check=True, capture_output=True)
    cls_bytes = (tmp_path / "DummyFlags.class").read_bytes()
    patched = patch_boolean_method_in_class(cls_bytes, {"dualShade": True, "composeBouncer": True})
    out_dir = tmp_path / "out"
    out_dir.mkdir()
    (out_dir / "DummyFlags.class").write_bytes(patched)
    disasm = subprocess.run(["javap", "-c", "-cp", str(out_dir), "DummyFlags"],
                            capture_output=True, text=True, check=True).stdout
    assert disasm.count("iconst_1") == 2

    jar_in = tmp_path / "flags.jar"
    with zipfile.ZipFile(jar_in, "w") as z:
        z.writestr("DummyFlags.class", cls_bytes)
    jar_out = tmp_path / "flags-patched.jar"
    assert patch_boolean_method_in_jar(jar_in, jar_out, "DummyFlags.class", {"dualShade": True}) == 1
