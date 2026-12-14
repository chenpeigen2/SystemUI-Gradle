#!/usr/bin/env python3
"""Synchronize the Gradle SystemUI source topology with an AOSP snapshot.

This is the approved fallback for the r1 -> r2 migration: the AOSP checkout at
the requested revision is the sole content source, and the project's existing
owner mapping determines where each file belongs.  Only source/resource file
types understood by ``check_source_alignment.py`` are touched.  AOSP build
metadata, tests, docs, and unrelated modules remain outside this conversion.

CONV markers are intentionally not generated here.  The file-set gate must be
zero before any project-specific compatibility markers are re-applied.
"""

from __future__ import annotations

import argparse
import shutil
from dataclasses import dataclass
from pathlib import Path

from aosp_paths import PROJECT_ROOT
from check_source_alignment import APP_TOP_FILES, RES_MAPPINGS, SOURCE_MAPPINGS


SOURCE_SUFFIXES = {".kt", ".java", ".aidl", ".proto", ".logtags"}
SOURCE_EXTRA_SUFFIXES = {".defaults.txtpb"}


@dataclass
class Stats:
    copied: int = 0
    removed: int = 0
    unchanged: int = 0


def _is_source(path: Path) -> bool:
    return path.suffix in SOURCE_SUFFIXES or path.name.endswith(tuple(SOURCE_EXTRA_SUFFIXES))


def _iter_files(root: Path, source_only: bool) -> set[str]:
    if not root.exists():
        return set()
    files = set()
    for path in root.rglob("*"):
        if path.is_file() and (not source_only or _is_source(path)):
            files.add(path.relative_to(root).as_posix())
    return files


def _copy_tree(aosp_root: Path, project_root: Path, aosp_subdir: str,
               project_root_rel: str, source_only: bool, stats: Stats) -> None:
    source = aosp_root / "frameworks/base/packages/SystemUI" / aosp_subdir
    target = project_root / project_root_rel
    aosp_files = _iter_files(source, source_only)
    project_files = _iter_files(target, source_only)

    for relative in sorted(project_files - aosp_files):
        path = target / relative
        path.unlink()
        stats.removed += 1

    for relative in sorted(aosp_files):
        source_file = source / relative
        target_file = target / relative
        target_file.parent.mkdir(parents=True, exist_ok=True)
        payload = source_file.read_bytes()
        if target_file.is_file() and target_file.read_bytes() == payload:
            stats.unchanged += 1
            continue
        shutil.copyfile(source_file, target_file)
        stats.copied += 1


def _sync(aosp_root: Path, project_root: Path, dry_run: bool) -> Stats:
    stats = Stats()
    if dry_run:
        # Use a temporary staging tree only for planning; no project files are changed.
        import tempfile
        with tempfile.TemporaryDirectory(prefix="systemui-r2-sync-") as staging:
            staging_root = Path(staging)
            for mapping in SOURCE_MAPPINGS:
                for subdir in mapping.aosp_subdirs:
                    _copy_tree(aosp_root, staging_root, subdir,
                               f"{mapping.project_module}/{mapping.project_src_root}",
                               True, stats)
            for aosp_subdir, project_rel in RES_MAPPINGS:
                _copy_tree(aosp_root, staging_root, aosp_subdir, project_rel, False, stats)
        return stats

    for mapping in SOURCE_MAPPINGS:
        for subdir in mapping.aosp_subdirs:
            _copy_tree(aosp_root, project_root, subdir,
                       f"{mapping.project_module}/{mapping.project_src_root}",
                       True, stats)
    for aosp_subdir, project_rel in RES_MAPPINGS:
        _copy_tree(aosp_root, project_root, aosp_subdir, project_rel, False, stats)

    for aosp_file, project_rel in APP_TOP_FILES.items():
        source = aosp_root / "frameworks/base/packages/SystemUI" / aosp_file
        target = project_root / project_rel
        if not source.is_file():
            continue
        target.parent.mkdir(parents=True, exist_ok=True)
        if target.is_file() and target.read_bytes() == source.read_bytes():
            stats.unchanged += 1
        else:
            shutil.copyfile(source, target)
            stats.copied += 1
    return stats


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--aosp-root", type=Path, required=True)
    parser.add_argument("--project-root", type=Path, default=PROJECT_ROOT)
    parser.add_argument("--dry-run", action="store_true")
    args = parser.parse_args()
    stats = _sync(args.aosp_root, args.project_root, args.dry_run)
    mode = "dry-run" if args.dry_run else "sync"
    print(f"mode={mode} copied={stats.copied} removed={stats.removed} unchanged={stats.unchanged}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
