#!/usr/bin/env python3
"""Mark AOSP product-variant strings that AGP/AAPT2 cannot consume."""

from __future__ import annotations

import re
from pathlib import Path


ROOT = Path(__file__).resolve().parents[1] / "SystemUI-res" / "res-product"
PATTERN = re.compile(
    r'<string\b(?=[^>]*\bproduct="(?!default")[^"]+")[^>]*>.*?</string>',
    re.DOTALL,
)
BEGIN = "<!-- CONV_DEL BEGIN [r2] reason: product-variant unsupported by AGP -->"
END = "<!-- CONV_DEL END -->"


def mark(text: str) -> tuple[str, int]:
    marked = 0

    def replace(match: re.Match[str]) -> str:
        nonlocal marked
        block = match.group(0)
        if "CONV_DEL BEGIN" in block:
            return block
        if "--" in block or "<!--" in block or "-->" in block:
            raise ValueError("product string contains XML comment delimiter")
        marked += 1
        return f"{BEGIN}\n<!-- {block} -->\n{END}"

    return PATTERN.subn(replace, text), marked


def main() -> int:
    files = 0
    blocks = 0
    for path in sorted(ROOT.glob("values*/strings.xml")):
        original = path.read_text(encoding="utf-8")
        (updated, matches), marked = mark(original)
        if marked:
            path.write_text(updated, encoding="utf-8")
            files += 1
            blocks += marked
        elif matches != 0:
            raise AssertionError(f"unexpected unmarked match count for {path}: {matches}")
    print(f"files={files} blocks={blocks}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
