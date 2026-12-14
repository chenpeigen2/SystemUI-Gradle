#!/usr/bin/env python3
"""Replay AOSP SystemUI file changes into the Gradle source topology.

The AOSP checkout and this project do not share a Git history, so ``git am``
cannot be used.  This tool consumes a first-parent raw ledger produced from
the AOSP commit list and applies each mapped file operation in ledger order.
It deliberately ignores AOSP-only build metadata, tests, docs, and modules
that are outside this Gradle project's source topology.

The tool is intended for the r1 -> r2 migration documented in
``docs/issues/2026-12-14-r1-to-r2-migration.md``.  It does not add CONV
markers; those are applied only after file-set alignment is verified.
"""

from __future__ import annotations

import argparse
import subprocess
import sys
from dataclasses import dataclass
from pathlib import Path

from aosp_paths import PROJECT_ROOT
from check_source_alignment import APP_TOP_FILES, RES_MAPPINGS, SOURCE_MAPPINGS


SOURCE_SUFFIXES = {".kt", ".java", ".aidl", ".proto", ".logtags"}
EXCLUDED_TOP_LEVELS = {"tests", "multivalentTests", "scripts", "docs", "checks"}


@dataclass(frozen=True)
class Operation:
    commit: str
    status: str
    old_path: str | None
    new_path: str | None
    new_oid: str | None


def _is_source_file(path: str) -> bool:
    return Path(path).suffix in SOURCE_SUFFIXES


def _is_relevant(path: str) -> bool:
    parts = Path(path).parts
    if not parts or parts[0] in EXCLUDED_TOP_LEVELS:
        return False
    if path.endswith(".bp") or path.endswith("Android.bp"):
        return False
    if path.startswith("packages/SystemUI/"):
        rel = Path(path).relative_to("packages/SystemUI")
    else:
        return False
    if rel.parts and rel.parts[0] in EXCLUDED_TOP_LEVELS:
        return False
    for aosp_subdir, _ in RES_MAPPINGS:
        prefix = Path(aosp_subdir)
        if rel == prefix or prefix in rel.parents:
            return True
    if rel.as_posix() in APP_TOP_FILES:
        return True
    return _is_source_file(rel.as_posix())


def _map_path(aosp_path: str, project_root: Path) -> Path | None:
    if not aosp_path.startswith("packages/SystemUI/"):
        return None
    rel = Path(aosp_path).relative_to("packages/SystemUI")
    rel_posix = rel.as_posix()

    app_target = APP_TOP_FILES.get(rel_posix)
    if app_target:
        return project_root / app_target

    for aosp_subdir, project_rel in RES_MAPPINGS:
        prefix = Path(aosp_subdir)
        if rel == prefix or prefix not in rel.parents:
            continue
        return project_root / project_rel / rel.relative_to(prefix)

    for mapping in SOURCE_MAPPINGS:
        for aosp_subdir in mapping.aosp_subdirs:
            prefix = Path(aosp_subdir)
            if rel == prefix or prefix not in rel.parents:
                continue
            if not _is_source_file(rel_posix) and not rel_posix.endswith(".defaults.txtpb"):
                return None
            if rel.name in mapping.exclude_tails:
                return None
            if any(rel_posix.startswith(prefix_text) for prefix_text in mapping.exclude_prefixes):
                return None
            return project_root / mapping.project_module / mapping.project_src_root / rel.relative_to(prefix)
    return None


def _parse_raw_log(raw_log: Path) -> list[Operation]:
    operations: list[Operation] = []
    commit = None
    for line in raw_log.read_text(encoding="utf-8").splitlines():
        if line.startswith("COMMIT "):
            commit = line.split(maxsplit=2)[1]
            continue
        if not commit or not line.startswith(":"):
            continue
        fields = line.split("\t", 1)
        if len(fields) != 2:
            continue
        metadata, paths = fields
        mode_fields = metadata.split()
        if len(mode_fields) < 5:
            continue
        status = mode_fields[4]
        new_oid = mode_fields[3]
        path_fields = paths.split("\t")
        if status.startswith(("R", "C")) and len(path_fields) == 2:
            operations.append(Operation(commit, status[0], path_fields[0], path_fields[1], new_oid))
        elif path_fields:
            path = path_fields[0]
            operations.append(
                Operation(commit, status[0], None if status == "A" else path,
                          path if status != "D" else None,
                          None if status == "D" else new_oid)
            )
    return operations


class GitBlobReader:
    """Read blob payloads through one persistent promisor-aware Git process."""

    def __init__(self, aosp_root: Path) -> None:
        self._process = subprocess.Popen(
            ["git", "-c", "http.version=HTTP/1.1", "-C", str(aosp_root), "cat-file", "--batch"],
            stdin=subprocess.PIPE,
            stdout=subprocess.PIPE,
        )

    def read(self, oid: str) -> bytes:
        assert self._process.stdin is not None
        assert self._process.stdout is not None
        self._process.stdin.write(f"{oid}\n".encode("ascii"))
        self._process.stdin.flush()
        header = self._process.stdout.readline()
        if not header:
            raise RuntimeError("git cat-file --batch exited before returning a blob")
        fields = header.split()
        if len(fields) < 3 or fields[1] != b"blob":
            raise RuntimeError(f"unable to read blob {oid}: {header.decode(errors='replace').strip()}")
        size = int(fields[2])
        payload = self._process.stdout.read(size)
        trailer = self._process.stdout.read(1)
        if len(payload) != size or trailer != b"\n":
            raise RuntimeError(f"short blob payload for {oid}: expected {size}, got {len(payload)}")
        return payload

    def close(self) -> None:
        if self._process.stdin:
            self._process.stdin.close()
        self._process.wait()


def _apply_operation(operation: Operation, blob_reader: GitBlobReader, project_root: Path) -> tuple[int, int]:
    deleted = 0
    written = 0
    old_target = _map_path(operation.old_path, project_root) if operation.old_path else None
    new_target = _map_path(operation.new_path, project_root) if operation.new_path else None

    if operation.status in {"D", "R"} and old_target and old_target.exists():
        old_target.unlink()
        deleted = 1
    if operation.status in {"A", "M", "R", "C"} and operation.new_path and new_target:
        new_target.parent.mkdir(parents=True, exist_ok=True)
        if not operation.new_oid or set(operation.new_oid) == {"0"}:
            raise RuntimeError(f"missing new blob oid for {operation.commit} {operation.new_path}")
        new_target.write_bytes(blob_reader.read(operation.new_oid))
        written = 1
    return written, deleted


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--aosp-root", type=Path, required=True)
    parser.add_argument("--raw-log", type=Path, required=True)
    parser.add_argument("--project-root", type=Path, default=PROJECT_ROOT)
    parser.add_argument("--limit", type=int, default=0, help="stop after this many operations (for a smoke run)")
    parser.add_argument("--start-commit", help="resume at this commit SHA, inclusive")
    parser.add_argument("--dry-run", action="store_true")
    args = parser.parse_args()

    operations = _parse_raw_log(args.raw_log)
    if args.limit:
        operations = operations[:args.limit]
    written = deleted = skipped = 0
    current_commit = None
    commit_count = 0
    started = args.start_commit is None
    blob_reader = None if args.dry_run else GitBlobReader(args.aosp_root)
    try:
        for operation in operations:
            if not started:
                if operation.commit != args.start_commit:
                    continue
                started = True
            if operation.commit != current_commit:
                current_commit = operation.commit
                commit_count += 1
                print(f"[{commit_count}] {current_commit}", flush=True)
            if not _is_relevant(operation.old_path or operation.new_path or ""):
                skipped += 1
                continue
            if args.dry_run:
                continue
            assert blob_reader is not None
            w, d = _apply_operation(operation, blob_reader, args.project_root)
            written += w
            deleted += d
    finally:
        if blob_reader is not None:
            blob_reader.close()
    if args.start_commit and not started:
        raise SystemExit(f"start commit not found in raw log: {args.start_commit}")
    print(f"commits={commit_count} operations={len(operations)} written={written} deleted={deleted} skipped={skipped}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
