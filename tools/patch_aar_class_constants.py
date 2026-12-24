#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Remap framework integer resource constants embedded inside compiled ``.class`` files of a JAR/AAR.

Use case
--------
Prebuilt AARs (e.g. SettingsLib, WindowManager-Shell) were compiled by AOSP Soong against a slightly
different ``framework-res`` than a target ROM. javac/kotlinc inlined framework ``R.array`` / ``R.integer``
IDs as ``CONSTANT_Integer`` constants in the constant pool. When the ROM's resource table numbers those
same named resources differently (e.g. two extra framework entries inserted in source branch), prebuilt
bytecode points to adjacent resources at runtime.

This tool updates only ``CONSTANT_Integer`` (tag 3) values listed in the provided ``old->new`` map,
in place. It changes no lengths, no offsets, and no constant-pool indices.

Run via uv (Python-only tool, ADR 0002):
    uv run python tools/patch_aar_class_constants.py \
        --input libs/runtime/aars/SettingsLib.aar \
        --output .gradle/out/SettingsLib-patched.aar \
        --remap-json .gradle/r-remap.json
"""
from __future__ import annotations

import argparse
import io
import json
import struct
import sys
import zipfile
from pathlib import Path


def patch_class_int_constants(class_bytes: bytes, remap: dict[int, int]) -> tuple[bytes, int]:
    """Return ``(new_bytes, changed_cp_entries_count)`` after in-place CONSTANT_Integer remapping."""
    if not remap:
        return class_bytes, 0
    buf = bytearray(class_bytes)
    if bytes(buf[:4]) != b"\xca\xfe\xba\xbe":
        return class_bytes, 0
    cp_count, = struct.unpack_from(">H", buf, 8)
    off = 10
    i = 1
    changed = 0
    while i < cp_count:
        tag = buf[off]
        if tag == 3:  # CONSTANT_Integer: tag(1) + u4 value(4)
            (val,) = struct.unpack_from(">I", buf, off + 1)
            if val in remap:
                struct.pack_into(">I", buf, off + 1, remap[val] & 0xFFFFFFFF)
                changed += 1
            off += 5
            i += 1
        elif tag == 4:  # CONSTANT_Float (u4)
            off += 5
            i += 1
        elif tag == 1:  # CONSTANT_Utf8
            ln, = struct.unpack_from(">H", buf, off + 1)
            off += 3 + ln
            i += 1
        elif tag in (7, 8, 16, 19, 20):  # u2
            off += 3
            i += 1
        elif tag in (9, 10, 11, 12, 17, 18):  # u4
            off += 5
            i += 1
        elif tag == 15:  # u1 + u2
            off += 4
            i += 1
        elif tag in (5, 6):  # Long / Double take 2 slots
            off += 9
            i += 2
        else:
            raise ValueError(f"unknown constant pool tag {tag} at index {i}")
    if changed == 0:
        return class_bytes, 0
    return bytes(buf), changed


def patch_classes_jar_bytes(jar_bytes: bytes, remap: dict[int, int]) -> tuple[bytes, int]:
    """Patch a ``classes.jar`` blob in memory and return ``(new_bytes, total_cp_entries_changed)``."""
    src = io.BytesIO(jar_bytes)
    dst = io.BytesIO()
    total = 0
    with zipfile.ZipFile(src, "r") as zin, zipfile.ZipFile(dst, "w") as zout:
        for info in zin.infolist():
            data = zin.read(info.filename)
            if info.filename.endswith(".class") and not info.is_dir():
                data, ch = patch_class_int_constants(data, remap)
                total += ch
            zout.writestr(info, data)
    return dst.getvalue(), total


def patch_aar_file(src_aar: Path, dst_aar: Path, remap: dict[int, int]) -> int:
    """Write patched AAR to ``dst_aar`` (modifying ``classes.jar`` and inner jars); return CP change count."""
    if not src_aar.is_file():
        raise FileNotFoundError(f"missing AAR: {src_aar}")
    dst_aar.parent.mkdir(parents=True, exist_ok=True)
    total = 0
    with zipfile.ZipFile(src_aar, "r") as zin, zipfile.ZipFile(dst_aar, "w") as zout:
        for info in zin.infolist():
            data = zin.read(info.filename)
            if info.filename == "classes.jar" or (info.filename.startswith("libs/") and info.filename.endswith(".jar")):
                data, ch = patch_classes_jar_bytes(data, remap)
                total += ch
            zout.writestr(info, data)
    return total


def main(argv: list[str] | None = None) -> int:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--input", type=Path, required=True)
    ap.add_argument("--output", type=Path, required=True)
    ap.add_argument("--remap-json", type=Path, required=True,
                    help="JSON file mapping decimal-string old int IDs to new int IDs")
    args = ap.parse_args(argv)
    raw = json.loads(args.remap_json.read_text(encoding="utf-8"))
    remap = {int(k): int(v) for k, v in raw.items()}
    n = patch_aar_file(args.input, args.output, remap)
    print(f"Patched {n} CONSTANT_Integer entries in {args.input.name} -> {args.output}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
