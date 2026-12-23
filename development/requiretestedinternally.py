#!/usr/bin/env python3

#
# Copyright 2026, The Android Open Source Project
#
# Licensed under the Apache License, Version 2.0 (the "License");
# you may not use this file except in compliance with the License.
# You may obtain a copy of the License at
#
#     http://www.apache.org/licenses/LICENSE-2.0
#
# Unless required by applicable law or agreed to in writing, software
# distributed under the License is distributed on an "AS IS" BASIS,
# WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
# See the License for the specific language governing permissions and
# limitations under the License.
#

"""Asks for a Tested-internally: line on commits that touch production code."""

import argparse
import re
import subprocess
import sys

# "main", and every source set whose name ends in Main, such as commonMain or
# androidMain. A new production source set is covered without a change here.
# Test source sets do not match.
SOURCE_SET_PATTERN = r"(?:main|\w+Main)"
SOURCE_EXTENSIONS = (".kt", ".java")

# The caller strips the value. ASCII keeps IGNORECASE from matching letters
# outside ASCII that only look like the ones in the name.
TAG_RE = re.compile(r"^Tested-internally:(.*)$", re.IGNORECASE | re.ASCII)

ERROR_MISSING_TAG = """
Tested-internally is required for commits that add, change, delete or move
Kotlin or Java production sources in:
  {modules}

Changes to these modules are high risk. Many apps depend on them, and a
break is often found only after the change has landed. So these changes
need a stronger bar for verification before submitting: they must be
tested internally.

Please add a Tested-internally: line with the date the change was tested
internally (not in AndroidX), for example YYYY-MM-DD, or the reason no
test was needed. If you cannot run the internal tests, for example as an
external contributor, write "not tested yet" so that a reviewer can run
them for you. Do not include links or CL numbers.

Examples:
  Tested-internally: <YYYY-MM-DD>
  Tested-internally: N/A - comment-only change
  Tested-internally: N/A - revert
  Tested-internally: not tested yet
"""


def _clean_modules(modules):
    """Returns modules without outer slashes, empty entries or repeats."""
    cleaned = (module.strip("/") for module in modules)
    return list(dict.fromkeys(module for module in cleaned if module))


def _compile_module_pattern(modules):
    r"""Compiles a regex matching 1-level artifact production .kt/.java files.

    The pattern has this shape:
      ^({modules})/[^/]+/src/(main|\w+Main)/.*\.(kt|java)$
    """
    mods = "|".join(re.escape(module) for module in modules)
    exts = "|".join(re.escape(ext) for ext in SOURCE_EXTENSIONS)
    return re.compile(
        rf"^(?:{mods})/[^/]+/src/{SOURCE_SET_PATTERN}/.*(?:{exts})$"
    )


def is_tracked_source_file(path, pattern):
    """Returns True if path matches a tracked production Kotlin/Java file."""
    return bool(pattern.match(path))


def get_touched_paths(sha):
    """Returns the paths that commit sha touches, or None if git cannot tell.

    The list includes deleted files. A moved file is listed under both its old
    and its new path.
    """
    # git would read a value that starts with a dash as an option.
    if not sha or sha.startswith("-"):
        return None
    try:
        result = subprocess.run(
            [
                "git", "diff", "--no-ext-diff", "--no-renames", "--name-only",
                "-z", "--end-of-options", f"{sha}^-", "--",
            ],
            capture_output=True,
            text=True,
            errors="replace",
            check=True,
        )
    except (OSError, subprocess.CalledProcessError):
        return None
    return [path for path in result.stdout.split("\0") if path]


def validate_commit_message(commit_message, modules):
    """Checks that commit_message has a Tested-internally: line with a value.

    Any value passes. Reviewers judge whether the value is good enough.
    Reverts and relands are asked like any other commit.

    Returns:
      (ok, error_message) tuple.
    """
    for line in commit_message.splitlines():
        match = TAG_RE.match(line)
        if match and match.group(1).strip():
            return True, None

    return False, ERROR_MISSING_TAG.format(modules=", ".join(modules))


def main(argv=None):
    parser = argparse.ArgumentParser(
        prog="requiretestedinternally",
        description="Check if a Tested-internally: line is required",
        # Pass --sha=VALUE and --commit=VALUE, and the files after "--". Then
        # a commit message or a file name that starts with a dash is never
        # read as an option.
        allow_abbrev=False,
    )
    parser.add_argument("--module", nargs="+", required=True)
    parser.add_argument("--commit", required=True)
    parser.add_argument("--sha")
    parser.add_argument("files", nargs="*")

    args = parser.parse_args(argv)
    modules = _clean_modules(args.module)
    if not modules:
        parser.error("--module needs at least one module path")
    pattern = _compile_module_pattern(modules)

    def has_tracked_file(paths):
        return any(is_tracked_source_file(path, pattern) for path in paths)

    # The upload runner leaves deleted files out of its file list, and lists
    # a moved file only under its new path. So when that list has no tracked
    # file, git is asked for every path the commit touches.
    tracked = has_tracked_file(args.files)
    if not tracked and args.sha:
        tracked = has_tracked_file(get_touched_paths(args.sha) or [])
    if not tracked:
        sys.exit(0)

    # Every author is asked for the line. An author who cannot run the
    # internal tests writes "not tested yet", so that a reviewer sees it.
    ok, error_message = validate_commit_message(args.commit, modules)
    if not ok:
        print(error_message)
        sys.exit(1)

    sys.exit(0)


if __name__ == "__main__":
    main()
