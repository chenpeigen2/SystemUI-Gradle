#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Patch boolean-returning zero-arg method bodies inside a flags JAR ``.class`` entry.

This tool edits Java ``.class`` ``Code`` attributes whose body is exactly two bytes
(``iconst_0; ireturn`` or ``iconst_1; ireturn``) without changing method length or
any file offsets. It writes a new JAR and never modifies the input JAR in place.

Run via uv (ADR 0002 / repo Python rules):
    uv run python tools/package_flags_jar_patched.py \
        --input libs/runtime/jars/systemui-flags.jar \
        --output .gradle/out/systemui-flags-patched.jar \
        --patch dualShade=true --patch playKeyguardSoundsInFlexiglass=true
"""
from __future__ import annotations

import argparse
import struct
import sys
import zipfile
from pathlib import Path

ICONST_0 = 0x03
ICONST_1 = 0x04
IRETURN = 0xAC


def _parse_methods(buf: bytearray) -> list[tuple[str, str, int, int]]:
    """Return ``[(name, descriptor, code_array_offset, code_length), ...]`` for all methods."""
    if bytes(buf[:4]) != b"\xca\xfe\xba\xbe":
        raise ValueError("input is not a Java .class file")
    cp_count, = struct.unpack_from(">H", buf, 8)
    utf8: dict[int, str] = {}
    off = 10
    i = 1
    while i < cp_count:
        tag = buf[off]
        off += 1
        if tag == 1:  # CONSTANT_Utf8
            ln, = struct.unpack_from(">H", buf, off)
            off += 2
            utf8[i] = bytes(buf[off:off + ln]).decode("utf-8", errors="replace")
            off += ln
            i += 1
        elif tag in (7, 8, 16, 19, 20):  # u2 index
            off += 2
            i += 1
        elif tag in (3, 4, 9, 10, 11, 12, 17, 18):  # u4 / u2+u2
            off += 4
            i += 1
        elif tag == 15:  # u1+u2
            off += 3
            i += 1
        elif tag in (5, 6):  # long/double take two CP slots
            off += 8
            i += 2
        else:
            raise ValueError(f"unsupported constant pool tag {tag} at index {i}")
    cp_end = off

    p = cp_end + 6  # access_flags, this_class, super_class
    ic, = struct.unpack_from(">H", buf, p)
    p += 2 + 2 * ic

    def read_members(pos: int, collect: bool) -> tuple[int, list[tuple[str, str, int, int]]]:
        cnt, = struct.unpack_from(">H", buf, pos)
        pos += 2
        out: list[tuple[str, str, int, int]] = []
        for _ in range(cnt):
            _acc, nidx, didx, acnt = struct.unpack_from(">HHHH", buf, pos)
            pos += 8
            name, desc = utf8[nidx], utf8[didx]
            code_pos, code_len = -1, -1
            for _ in range(acnt):
                anidx, alen = struct.unpack_from(">HI", buf, pos)
                pos += 6
                if collect and utf8[anidx] == "Code" and alen >= 12:
                    code_len, = struct.unpack_from(">I", buf, pos + 4)
                    code_pos = pos + 8
                pos += alen
            out.append((name, desc, code_pos, code_len))
        return pos, out

    # fields_count and fields section (skip to methods section)
    fields_cnt, = struct.unpack_from(">H", buf, p)
    fp = p + 2
    for _ in range(fields_cnt):
        _a, _n, _d, acnt = struct.unpack_from(">HHHH", buf, fp)
        fp += 8
        for _ in range(acnt):
            _an, alen = struct.unpack_from(">HI", buf, fp)
            fp += 6 + alen
    _mc, methods = read_members(fp, True)
    return methods


def patch_boolean_method_in_class(class_bytes: bytes, patches: dict[str, bool]) -> bytes:
    """Return patched ``.class`` bytes for given ``methodName()Z`` patches (no length change)."""
    buf = bytearray(class_bytes)
    methods = _parse_methods(buf)
    for mname, value in patches.items():
        matches = [(n, d, cp, cl) for (n, d, cp, cl) in methods if n == mname and d == "()Z"]
        if len(matches) != 1:
            raise ValueError(f"expected 1 method {mname}()Z, found {len(matches)}")
        _n, _d, cp, cl = matches[0]
        if cp < 0 or cl != 2 or buf[cp + 1] != IRETURN or buf[cp] not in (ICONST_0, ICONST_1):
            raise ValueError(f"method {mname}()Z is not a 2-byte iconst; ireturn constant method")
        buf[cp] = ICONST_1 if value else ICONST_0
    return bytes(buf)


def patch_boolean_method_in_jar(
    src_jar: Path,
    dst_jar: Path,
    target_class_entry: str,
    patches: dict[str, bool],
) -> int:
    """Write a patched copy of ``src_jar`` with ``target_class_entry`` patched; return patch count."""
    if not src_jar.is_file():
        raise FileNotFoundError(f"missing input JAR: {src_jar}")
    dst_jar.parent.mkdir(parents=True, exist_ok=True)
    patched = 0
    with zipfile.ZipFile(src_jar, "r") as zin, zipfile.ZipFile(dst_jar, "w") as zout:
        for info in zin.infolist():
            data = zin.read(info.filename)
            if info.filename == target_class_entry:
                before = len(patches)
                data = patch_boolean_method_in_class(data, patches)
                patched = before
            zi = zipfile.ZipInfo(info.filename, date_time=info.date_time)
            zi.compress_type = info.compress_type
            zi.external_attr = info.external_attr
            zout.writestr(zi, data)
    if not patched:
        raise FileNotFoundError(f"{target_class_entry} not found in {src_jar}")
    return patched


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--input", type=Path, required=True, help="Input flags JAR (read-only)")
    parser.add_argument("--output", type=Path, required=True, help="Output patched JAR path")
    parser.add_argument("--class-entry", default="com/android/systemui/Flags.class", help="Target .class entry in JAR")
    parser.add_argument("--patch", action="append", default=[], required=True, metavar="METHOD=BOOL",
                        help="Method name and true/false, e.g. dualShade=true (repeatable)")
    args = parser.parse_args(argv)

    patches: dict[str, bool] = {}
    for item in args.patch:
        if "=" not in item:
            raise SystemExit(f"--patch expects METHOD=true|false, got: {item}")
        k, v = item.split("=", 1)
        if v.lower() not in ("true", "false", "1", "0"):
            raise SystemExit(f"invalid boolean value in --patch: {item}")
        patches[k] = v.lower() in ("true", "1")

    n = patch_boolean_method_in_jar(args.input, args.output, args.class_entry, patches)
    print(f"Patched {n} method(s) in {args.class_entry} -> {args.output}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
