#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Patch ``R$*`` ``ConstantValue`` integer fields in ``framework.jar`` to match a target ROM's resources.

The JDK ``javac``/Kotlin compiler inlines ``public static final int`` constants from ``R$array`` /
``R$integer`` (and other integer resource tables) directly into SystemUI class bytecode. When a
prebuilt ``framework.jar`` is newer than the target ROM (e.g. two extra framework resources shift
subsequent IDs by +1), inlined resource IDs become off-by-one at runtime.

This tool reads resource IDs by name from ``aapt2 dump resources`` output of both the ROM's
``framework-res.apk`` and the reference ``framework.jar`` (or SysUISdk ``android.jar``), and rewrites
only field ``ConstantValue`` indices (appending new ``CONSTANT_Integer`` entries when needed).

Run via uv (Python-only tool, ADR 0002):
    uv run python tools/patch_framework_jar_rom_r.py \
        --framework-jar libs/compile/jars/framework.jar \
        --rom-framework-res /path/to/rom/framework-res.apk \
        --sdk-android-jar /path/to/android-SysUISdk/android.jar \
        --aapt2 /path/to/aapt2 \
        --output .gradle/framework-rom.jar
"""
from __future__ import annotations

import argparse
import re
import struct
import subprocess
import sys
import zipfile
from pathlib import Path

# R subclasses containing integer resource constants (String/Cs3DrawableDrawable etc. excluded intentionally)
_INTEGER_R_TYPES = ("array", "integer", "bool", "color", "dimen", "drawable", "id", "layout", "raw", "string", "style", "styleable", "xml", "attr", "anim", "animator", "interpolator", "menu", "mipmap", "transition", "font", "navigation")


def is_integer_r_class_entry(name: str) -> tuple[bool, str | None]:
    """Return ``(True, r_type)`` for ``.../R$array.class`` entries, else ``(False, None)``."""
    base = name.rsplit("/", 1)[-1]
    if not name.endswith(".class") or not base.startswith("R$"):
        return False, None
    r_type = base[2:-len(".class")]
    return (r_type in _INTEGER_R_TYPES), (r_type if r_type in _INTEGER_R_TYPES else None)


def parse_aapt2_resource_ids(dump_text: str) -> dict[tuple[str, str], int]:
    """Extract ``{(type, entry_name): hex_id}`` from ``aapt2 dump resources`` text."""
    out: dict[tuple[str, str], int] = {}
    pat = re.compile(r"^\s*resource (0x[0-9a-f]+) ([a-z0-9_]+)/([^\s(]+)", re.M)
    for m in pat.finditer(dump_text):
        out[(m.group(2), m.group(3))] = int(m.group(1), 16)
    return out


def dump_resource_ids(aapt2: Path, file_path: Path) -> dict[tuple[str, str], int]:
    res = subprocess.run([str(aapt2), "dump", "resources", str(file_path)],
                         capture_output=True, text=True, encoding="utf-8", errors="replace", check=True)
    return parse_aapt2_resource_ids(res.stdout)


def patch_r_constant_class(class_bytes: bytes, r_type: str, rom_ids: dict[tuple[str, str], int]) -> tuple[bytes, int]:
    """Rewrite ``ConstantValue`` attributes of integer fields in an ``R$<type>.class`` to ROM IDs."""
    cp_count = struct.unpack_from(">H", class_bytes, 8)[0]
    cp_raw: list[bytes | None] = [None] * cp_count  # index 0 unused
    cp_int: dict[int, int] = {}
    cp_utf8: dict[int, str] = {}
    off = 10
    i = 1
    while i < cp_count:
        tag = class_bytes[off]
        start = off
        if tag == 1:
            ln = struct.unpack_from(">H", class_bytes, off + 1)[0]
            off += 3 + ln
            raw = class_bytes[start:off]
            cp_utf8[i] = raw[3:].decode("utf-8", errors="replace")
        elif tag == 3:
            off += 5
            raw = class_bytes[start:off]
            cp_int[i] = struct.unpack_from(">I", raw, 1)[0]
        elif tag in (4,):
            off += 5
            raw = class_bytes[start:off]
        elif tag in (7, 8, 16, 19, 20):
            off += 3
            raw = class_bytes[start:off]
        elif tag in (9, 10, 11, 12, 17, 18):
            off += 5
            raw = class_bytes[start:off]
        elif tag == 15:
            off += 4
            raw = class_bytes[start:off]
        elif tag in (5, 6):
            off += 9
            raw = class_bytes[start:off]
            cp_raw[i] = raw
            cp_raw[i + 1] = None
            i += 2
            continue
        else:
            raise ValueError(f"unknown CP tag {tag} at index {i}")
        cp_raw[i] = raw
        i += 1

    new_entries: list[bytes] = []
    next_idx = cp_count
    value_to_new_idx: dict[int, int] = {}

    def idx_for_value(val: int) -> int:
        nonlocal next_idx
        for ci, cv in cp_int.items():
            if cv == val:
                return ci
        if val in value_to_new_idx:
            return value_to_new_idx[val]
        new_entries.append(b"\x03" + struct.pack(">I", val & 0xFFFFFFFF))
        value_to_new_idx[val] = next_idx
        next_idx += 1
        return value_to_new_idx[val]

    # Parse body after constant pool and rewrite field ConstantValue attributes in place via slices
    pos = off
    tail_out = bytearray()
    # class access/this/super + interfaces
    iface_count = struct.unpack_from(">H", class_bytes, pos + 6)[0]
    hdr_len = 8 + 2 * iface_count
    tail_out += class_bytes[pos:pos + hdr_len]
    pos += hdr_len
    fields_count = struct.unpack_from(">H", class_bytes, pos)[0]
    tail_out += class_bytes[pos:pos + 2]
    pos += 2

    changed = 0
    for _ in range(fields_count):
        access, name_idx, desc_idx, attr_count = struct.unpack_from(">HHHH", class_bytes, pos)
        pos += 8
        field_name = cp_utf8.get(name_idx, "")
        field_desc = cp_utf8.get(desc_idx, "")
        tail_out += struct.pack(">HHHH", access, name_idx, desc_idx, attr_count)
        for _a in range(attr_count):
            attr_name_idx, attr_len = struct.unpack_from(">HI", class_bytes, pos)
            pos += 6
            attr_payload = bytearray(class_bytes[pos:pos + attr_len])
            pos += attr_len
            if cp_utf8.get(attr_name_idx) == "ConstantValue" and attr_len == 2 and field_desc == "I":
                cvi = struct.unpack_from(">H", attr_payload, 0)[0]
                old_val = cp_int.get(cvi)
                target = rom_ids.get((r_type, field_name))
                if target is not None and old_val is not None and old_val != target:
                    struct.pack_into(">H", attr_payload, 0, idx_for_value(target))
                    changed += 1
            tail_out += struct.pack(">HI", attr_name_idx, attr_len) + attr_payload

    # Remaining attributes/methods unchanged
    tail_out += class_bytes[pos:]
    head = class_bytes[:8] + struct.pack(">H", next_idx)
    cp_blob = b"".join(cp_raw[1:]) + b"".join(new_entries)
    return head + cp_blob + bytes(tail_out), changed


def patch_framework_jar(framework_jar: Path, output_jar: Path, rom_ids: dict[tuple[str, str], int]) -> int:
    output_jar.parent.mkdir(parents=True, exist_ok=True)
    total = 0
    with zipfile.ZipFile(framework_jar, "r") as zin, zipfile.ZipFile(output_jar, "w") as zout:
        for info in zin.infolist():
            data = zin.read(info.filename)
            ok, r_type = is_integer_r_class_entry(info.filename)
            if ok and r_type:
                data, ch = patch_r_constant_class(data, r_type, rom_ids)
                total += ch
            zi = zipfile.ZipInfo(info.filename, date_time=info.date_time)
            zi.compress_type = info.compress_type
            zi.external_attr = info.external_attr
            zout.writestr(zi, data)
    return total


def main(argv: list[str] | None = None) -> int:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--framework-jar", type=Path, required=True, help="Input framework.jar (read-only)")
    ap.add_argument("--rom-framework-res", type=Path, required=True, help="Target ROM framework-res.apk")
    ap.add_argument("--aapt2", type=Path, required=True, help="Path to aapt2 binary")
    ap.add_argument("--output", type=Path, required=True, help="Output patched framework.jar")
    args = ap.parse_args(argv)
    rom_ids = dump_resource_ids(args.aapt2, args.rom_framework_res)
    changed = patch_framework_jar(args.framework_jar, args.output, rom_ids)
    print(f"Patched {changed} R ConstantValue fields in {args.framework_jar} -> {args.output}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
