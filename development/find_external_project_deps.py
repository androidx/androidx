#!/usr/bin/env python3
#
# Copyright (C) 2026 The Android Open Source Project
#
# Licensed under the Apache License, Version 2.0 (the "License");
# you may not use this file except in compliance with the License.
# You may obtain a copy of the License at
#
#      http://www.apache.org/licenses/LICENSE-2.0
#
# Unless required by applicable law or agreed to in writing, software
# distributed under the License is distributed on an "AS IS" BASIS,
# WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
# See the License for the specific language governing permissions and
# limitations under the License.

"""Find `project(...)` dependencies in build.gradle files outside the project's group.

For a Gradle project like `:foo:bar`, lists dependencies such as `:baz:boo`
while excluding same-group dependencies like `:foo:bar-another`.
"""

from __future__ import annotations

import argparse
import os
from pathlib import Path
import re
import signal
import sys

DEFAULT_PROJECT_PATH = Path(__file__).resolve().parent.parent

# Matches Groovy/Kotlin strings (preserved) or line/block comments (stripped).
COMMENT_OR_STRING_RE = re.compile(
    r'("""[\s\S]*?"""|\'\'\'[\s\S]*?\'\'\'|"(?:\\.|[^"\\])*"|\'(?:\\.|[^\'\\])*\')'
    r"|//[^\n]*"
    r"|/\*[\s\S]*?\*/"
)

# Matches `File someRoot = new File(rootDir, "relative/path")` in settings.gradle.
FILE_VAR_RE = re.compile(
    r'\bFile\s+(\w+)\s*=\s*new\s+File\(\s*rootDir\s*,\s*["\']([^"\']+)["\']\s*\)'
)

# Matches `includeProject(":path"[, "dir" | new File(var, "dir")][, ...])`.
INCLUDE_PROJECT_RE = re.compile(
    r'\bincludeProject\(\s*["\'](:[^"\']+)["\']'
    r'(?:\s*,\s*(?:["\']([^"\']+)["\']|new\s+File\(\s*(\w+)\s*,\s*["\']([^"\']+)["\']\s*\)))?'
)

PROJECT_DEP_RE = re.compile(
    r'(?<![A-Za-z0-9_])project\(\s*(?:path\s*[:=]\s*)?["\'](:[^"\']+)["\']'
)

PROJECT_OR_ARTIFACT_DEP_RE = re.compile(
    r'(?<![A-Za-z0-9_])(?:project|projectOrArtifact)\(\s*(?:path\s*[:=]\s*)?["\'](:[^"\']+)["\']'
)

PRUNED_WALK_DIRS = frozenset({
    ".git",
    ".gradle",
    ".idea",
    ".buildcache",
    "build",
    "buildSrc",
    "out",
    "src",
    "kotlin-js-store",
})


def strip_comments(text: str) -> str:
    """Remove // and /* ... */ comments while leaving string literals intact."""
    return COMMENT_OR_STRING_RE.sub(
        lambda m: m.group(1) if m.group(1) is not None else "",
        text,
    )


def find_settings_root(start_dir: Path) -> Path | None:
    """Walk upward from start_dir to locate the nearest settings.gradle."""
    current = start_dir.resolve()
    for candidate in (current, *current.parents):
        if (candidate / "settings.gradle").is_file():
            return candidate
    return None


def parse_settings_projects(settings_root: Path) -> dict[Path, str]:
    """Return a mapping of resolved project directory -> Gradle project path."""
    settings_text = strip_comments(
        (settings_root / "settings.gradle").read_text(encoding="utf-8", errors="replace")
    )

    file_vars: dict[str, Path] = {}
    for match in FILE_VAR_RE.finditer(settings_text):
        var_name, rel_path = match.group(1), match.group(2)
        file_vars[var_name] = (settings_root / rel_path).resolve()

    dir_to_project: dict[Path, str] = {}
    for match in INCLUDE_PROJECT_RE.finditer(settings_text):
        project_path = match.group(1)
        explicit_dir = match.group(2)
        file_var = match.group(3)
        file_subpath = match.group(4)

        if explicit_dir is not None:
            project_dir = (settings_root / explicit_dir).resolve()
        elif file_var is not None and file_subpath is not None:
            base = file_vars.get(file_var)
            if base is None:
                continue
            project_dir = (base / file_subpath).resolve()
        else:
            project_dir = (
                settings_root / project_path.lstrip(":").replace(":", "/")
            ).resolve()

        dir_to_project[project_dir] = project_path

    return dir_to_project


def discover_projects(
    target_root: Path,
    include_kts: bool = False,
) -> tuple[Path | None, list[tuple[Path, str]]]:
    """Return (settings_root, list of (build_file_path, gradle_project_path))."""
    target_root = target_root.resolve()
    build_filenames = ("build.gradle", "build.gradle.kts") if include_kts else ("build.gradle",)
    settings_root = find_settings_root(target_root)

    results: list[tuple[Path, str]] = []
    if settings_root is not None:
        dir_to_project = parse_settings_projects(settings_root)
        for project_dir, project_path in dir_to_project.items():
            try:
                project_dir.relative_to(target_root)
            except ValueError:
                continue
            for filename in build_filenames:
                build_file = project_dir / filename
                if build_file.is_file():
                    results.append((build_file, project_path))
                    break
        return settings_root, sorted(results, key=lambda item: item[0])

    # Fallback when no settings.gradle exists: scan directory tree directly.
    for dirpath, dirnames, filenames in os.walk(target_root):
        dirnames[:] = [d for d in dirnames if d not in PRUNED_WALK_DIRS]
        current_dir = Path(dirpath)
        for filename in build_filenames:
            if filename in filenames:
                rel = current_dir.relative_to(target_root)
                if rel == Path("."):
                    continue
                project_path = ":" + ":".join(rel.parts)
                results.append((current_dir / filename, project_path))
                break

    return None, sorted(results, key=lambda item: item[0])


def top_level_group(project_path: str) -> str:
    """Return the top-level Gradle path segment (e.g. ':foo:bar' -> ':foo')."""
    segments = [seg for seg in project_path.split(":") if seg]
    return f":{segments[0]}" if segments else ":"


class MavenGroupResolver:
    """Resolves AndroidX Maven group IDs from libraryversions.toml."""

    def __init__(self, toml_path: Path) -> None:
        import tomllib

        with toml_path.open("rb") as f:
            data = tomllib.load(f)

        self.groups_by_id: set[str] = set()
        self.override_by_path: dict[str, str] = {}

        for info in data.get("groups", {}).values():
            group_id = info.get("group")
            if not group_id:
                continue
            self.groups_by_id.add(group_id)
            for override_path in info.get("overrideInclude", []):
                self.override_by_path[override_path] = group_id

    def resolve(self, project_path: str) -> str:
        """Return Maven group ID for project_path, falling back to top-level segment."""
        if project_path in self.override_by_path:
            return self.override_by_path[project_path]

        segments = [seg for seg in project_path.split(":") if seg]
        if len(segments) <= 1:
            return top_level_group(project_path)

        # Longest matching prefix (excluding leaf artifact segment) mirrors
        # AndroidX's LibraryVersionsService and nests samples/integration-tests
        # under their enclosing library group.
        for end in range(len(segments) - 1, 0, -1):
            candidate = "androidx." + ".".join(segments[:end])
            if candidate in self.groups_by_id:
                return candidate

        if segments[0] == "external" and len(segments) >= 2:
            if segments[1] in self.groups_by_id:
                return segments[1]

        return top_level_group(project_path)


def extract_project_dependencies(
    build_file: Path,
    include_project_or_artifact: bool = False,
) -> set[str]:
    """Extract all `project(":...")` dependency paths from a build.gradle file."""
    content = strip_comments(build_file.read_text(encoding="utf-8", errors="replace"))
    pattern = PROJECT_OR_ARTIFACT_DEP_RE if include_project_or_artifact else PROJECT_DEP_RE
    return {match.group(1) for match in pattern.finditer(content)}


def parse_args(argv: list[str]) -> argparse.Namespace:
    parser = argparse.ArgumentParser(
        description=(
            "Find `project(` dependencies in build.gradle files that are outside "
            "each project's group."
        )
    )
    parser.add_argument(
        "project_path",
        nargs="?",
        default=str(DEFAULT_PROJECT_PATH),
        help="Root directory to scan (default: frameworks/support root)",
    )
    parser.add_argument(
        "--group-by",
        choices=("top-level", "maven"),
        default="top-level",
        help=(
            "How to determine a project's group: 'top-level' compares the first "
            "Gradle path segment (e.g. ':foo' for ':foo:bar'); 'maven' resolves "
            "Maven group IDs from libraryversions.toml with top-level fallback "
            "(default: top-level)."
        ),
    )
    parser.add_argument(
        "--include-project-or-artifact",
        action="store_true",
        help="Also include androidx.projectOrArtifact(...) dependencies.",
    )
    parser.add_argument(
        "--include-kts",
        action="store_true",
        help="Also scan build.gradle.kts files.",
    )
    parser.add_argument(
        "--show-project-path",
        action="store_true",
        help="Show the project's Gradle path alongside the build.gradle filename.",
    )
    return parser.parse_args(argv)


def main(argv: list[str] | None = None) -> int:
    if hasattr(signal, "SIGPIPE"):
        signal.signal(signal.SIGPIPE, signal.SIG_DFL)

    args = parse_args(argv if argv is not None else sys.argv[1:])
    target_root = Path(args.project_path).resolve()
    if not target_root.is_dir():
        print(f"Error: directory not found: {target_root}", file=sys.stderr)
        return 1

    settings_root, projects = discover_projects(
        target_root,
        include_kts=args.include_kts,
    )

    if args.group_by == "maven":
        toml_root = settings_root if settings_root is not None else target_root
        toml_path = toml_root / "libraryversions.toml"
        if not toml_path.is_file():
            print(
                f"Error: --group-by=maven requires {toml_path}",
                file=sys.stderr,
            )
            return 1
        resolver = MavenGroupResolver(toml_path)
        get_group = resolver.resolve
    else:
        get_group = top_level_group

    for build_file, project_path in projects:
        deps = extract_project_dependencies(
            build_file,
            include_project_or_artifact=args.include_project_or_artifact,
        )
        project_group = get_group(project_path)
        external_deps = sorted(
            dep for dep in deps if get_group(dep) != project_group
        )
        if not external_deps:
            continue

        rel_file = build_file.relative_to(target_root)
        if args.show_project_path:
            print(f"{rel_file} ({project_path})")
        else:
            print(rel_file)
        for dep in external_deps:
            print(f"  {dep}")

    return 0


if __name__ == "__main__":
    raise SystemExit(main())
