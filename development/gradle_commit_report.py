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

"""Report which AndroidX Gradle projects received the most commits/changes."""

import argparse
from collections import defaultdict
from pathlib import Path
import posixpath
import re
import subprocess

INCLUDE_PROJECT_RE = re.compile(
    r'includeProject\(\s*"(:[^"]+)"'
    r'(?:\s*,\s*(?:"([^"]+)"|new\s+File\(\s*samplesRoot\s*,\s*"([^"]+)"\s*\)))?'
)
SIMPLE_INCLUDE_RE = re.compile(r'^\s*include(?:\s+|\(\s*)"(:[^"]+)"', re.MULTILINE)


def load_projects(repo: Path) -> dict[str, str]:
    """Map repo-relative project directories to Gradle project paths."""
    projects: dict[str, str] = {}
    for raw_line in (repo / "settings.gradle").read_text().splitlines():
        line = raw_line.split("//", 1)[0]
        if "new File(externalRoot" in line:
            continue
        m = INCLUDE_PROJECT_RE.search(line)
        if not m:
            continue
        proj, custom_dir, sample_dir = m.groups()
        rel = custom_dir or (f"samples/{sample_dir}" if sample_dir else proj[1:].replace(":", "/"))
        projects[posixpath.normpath(rel).strip("/")] = proj

    for sub in ("buildSrc", "androidx-settings-plugins", "placeholder"):
        sub_dir = repo / sub
        if not sub_dir.is_dir():
            continue
        projects.setdefault(sub, f":{sub}")
        sub_settings = sub_dir / "settings.gradle"
        if sub_settings.is_file():
            for child in SIMPLE_INCLUDE_RE.findall(sub_settings.read_text()):
                projects[f"{sub}/{child[1:].replace(':', '/')}"] = f":{sub}{child}"
    return projects


def find_project(file_path: str, projects: dict[str, str]) -> str | None:
    d = posixpath.dirname(file_path)
    while d:
        if d in projects:
            return projects[d]
        d = posixpath.dirname(d)
    return None


def main() -> int:
    default_repo = Path(__file__).resolve().parent.parent
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--repo",
        default=default_repo,
        help="Path to frameworks/support repo (default: derived from script path)",
    )
    parser.add_argument("--since", help='Start date (e.g. 2026-11-01 or "30 days ago")')
    parser.add_argument("--until", help='End date (e.g. 2026-11-30 or "yesterday")')
    parser.add_argument("--top", type=int, default=30, help="Projects to show (0 for all)")
    args = parser.parse_args()

    repo = Path(args.repo).expanduser().resolve()
    projects = load_projects(repo)

    cmd = [
        "git", "-C", str(repo), "-c", "core.quotepath=false",
        "log", "--first-parent", "-m", "--no-renames", "--numstat", "--format=tformat:COMMIT",
    ]
    if args.since:
        since = f"{args.since} 00:00:00" if re.fullmatch(r"\d{4}-\d{2}-\d{2}", args.since) else args.since
        cmd.append(f"--since={since}")
    if args.until:
        until = f"{args.until} 23:59:59" if re.fullmatch(r"\d{4}-\d{2}-\d{2}", args.until) else args.until
        cmd.append(f"--until={until}")

    # [commits, files, added, deleted]
    stats: dict[str, list[int]] = defaultdict(lambda: [0, 0, 0, 0])
    total_commits = 0
    seen: set[str] = set()

    with subprocess.Popen(cmd, stdout=subprocess.PIPE, text=True, errors="replace") as proc:
        assert proc.stdout is not None
        for raw in proc.stdout:
            line = raw.rstrip("\r\n")
            if not line:
                continue
            if line == "COMMIT":
                total_commits += 1
                seen.clear()
                continue
            ins_s, del_s, path = line.split("\t", 2)
            proj = find_project(path, projects) or "<non-project>"
            row = stats[proj]
            if proj not in seen:
                row[0] += 1
                seen.add(proj)
            row[1] += 1
            if ins_s != "-":
                row[2] += int(ins_s)
                row[3] += int(del_s)
        if proc.wait() != 0:
            return proc.returncode

    unmapped = stats.pop("<non-project>", [0, 0, 0, 0])
    ranked = sorted(stats.items(), key=lambda kv: (-kv[1][0], -kv[1][1], -(kv[1][2] + kv[1][3]), kv[0]))
    shown = ranked if args.top <= 0 else ranked[: args.top]

    print(f"Commits: {total_commits:,} | Projects touched: {len(ranked):,} / {len(projects):,}")
    print(f"Non-project: {unmapped[0]:,} commits, {unmapped[1]:,} files (+{unmapped[2]:,} / -{unmapped[3]:,})\n")
    if not shown:
        print("No matching commits.")
        return 0

    w = max(len("Project"), *(len(p) for p, _ in shown))
    print(f"{'Rank':>4}  {'Project':<{w}}  {'Commits':>7}  {'Files':>6}  {'Lines':>8}  {'+Added':>8}  {'-Deleted':>8}")
    print(f"{'-'*4}  {'-'*w}  {'-'*7}  {'-'*6}  {'-'*8}  {'-'*8}  {'-'*8}")
    for i, (proj, (c, f, a, d)) in enumerate(shown, 1):
        print(f"{i:>4}  {proj:<{w}}  {c:>7,}  {f:>6,}  {a+d:>8,}  {'+'+f'{a:,}':>8}  {'-'+f'{d:,}':>8}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
