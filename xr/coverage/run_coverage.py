#!/usr/bin/env python3

# Copyright 2026 The Android Open Source Project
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

"""Run opt-in JaCoCo bytecode coverage across AndroidX `:xr:*` modules.

This wrapper sets ``ANDROIDX_PROJECTS=XR`` and passes
``--init-script xr/coverage/coverage.init.gradle`` so JaCoCo coverage can be
collected without modifying shared ``buildSrc/`` or ``busytown/`` files.

Reports are written to ``$DIST_DIR/xr-coverage/`` (defaulting to
``../../out/dist/xr-coverage/{report.xml,html}`` relative to
``frameworks/support``).

Invocation modes (mutually exclusive):
  (default)     Instruments ``:xr:*`` release libraries, executes
                ``testReleaseUnitTest`` across eligible XR libraries via
                ``:runXrUnitTestsWithCoverage``, and writes the aggregated
                XML/HTML report.
  --with-apks   Runs everything in default mode plus ``zipTestConfigsWithApks``
                so instrumented ``:xr:*`` test APKs are packaged for
                downstream on-device / MobileHarness instrumentation runs.
  --report-only Runs only ``:createXrCoverageReport`` without executing host
                unit tests. Aggregates existing ``.exec``/``.ec`` files in
                build directories together with any files under ``--exec-dir``.
  --ci          For Android Build (AB) postsubmit bots rather than local dev
                runs: invokes ``busytown/impl/host_test_common_test_runner.sh``
                (``impl/build.sh``) to run ``--with-apks`` coverage alongside AB
                artifact/test-failure handling (``--continue``, ``DIST_DIR``,
                ``zipOwnersFiles``, ``createModuleInfo``).

Optional flags:
  --exec-dir    Can be combined with any of the 4 modes above. Validates and
                passes ``-Pxr.coverage.execDir=<abs_path>`` so external
                ``.exec``/``.ec`` files (e.g., pulled from MobileHarness or
                device runs) are merged into ``:createXrCoverageReport``.

Any unrecognized trailing arguments are forwarded directly to ``./gradlew`` (or
to ``host_test_common_test_runner.sh`` in ``--ci`` mode).

Examples:
  xr/coverage/run_coverage.py
  xr/coverage/run_coverage.py --with-apks
  xr/coverage/run_coverage.py --report-only --exec-dir /path/to/pulled_ec_files
  xr/coverage/run_coverage.py --ci
"""

import argparse
import os
from pathlib import Path
import subprocess
import sys
from typing import List, Optional, Sequence, Tuple

# Resolve paths from .../frameworks/support/xr/coverage/run_coverage.py so relative
# invocations or symlinks still locate the frameworks/support Gradle root (parents[1]).
SCRIPT_DIR = Path(__file__).resolve().parent
SUPPORT_ROOT = SCRIPT_DIR.parents[1]
INIT_SCRIPT = SCRIPT_DIR / "coverage.init.gradle"
# Single-token --init-script= flag avoids unquoted word-splitting in
# busytown/impl/host_test_common_test_runner.sh.
CI_INIT_SCRIPT_ARG = (
    f"--init-script={INIT_SCRIPT.relative_to(SUPPORT_ROOT).as_posix()}"
)
CI_TASKS = (
    ":runXrUnitTestsWithCoverage zipTestConfigsWithApks "
    "zipOwnersFiles createModuleInfo"
)


def _build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        prog="run_coverage.py",
        description=(
            "Run opt-in JaCoCo coverage across AndroidX :xr:* modules "
            "using xr/coverage/coverage.init.gradle."
        ),
        epilog=(
            "Examples:\n"
            "  xr/coverage/run_coverage.py\n"
            "  xr/coverage/run_coverage.py --with-apks\n"
            "  xr/coverage/run_coverage.py --report-only --exec-dir ./pulled_ec\n"
            "  xr/coverage/run_coverage.py --ci\n\n"
            "Trailing arguments not listed above are forwarded to ./gradlew "
            "(or busytown/impl/host_test_common_test_runner.sh under --ci)."
        ),
        allow_abbrev=False,
        formatter_class=argparse.RawDescriptionHelpFormatter,
    )
    mode_group = parser.add_mutually_exclusive_group()
    mode_group.add_argument(
        "--with-apks",
        action="store_true",
        help=(
            "Run host unit tests with coverage (:runXrUnitTestsWithCoverage) "
            "and package instrumented XR test APKs (zipTestConfigsWithApks)."
        ),
    )
    mode_group.add_argument(
        "--report-only",
        action="store_true",
        help=(
            "Run only :createXrCoverageReport without running unit tests; "
            "aggregates existing build outputs and any --exec-dir files."
        ),
    )
    mode_group.add_argument(
        "--ci",
        action="store_true",
        help=(
            "Pass --init-script=xr/coverage/coverage.init.gradle to AndroidX's "
            "existing busytown/impl/host_test_common_test_runner.sh "
            "(impl/build.sh) for Android Build CI runs with APKs, OWNERS, and "
            "module info."
        ),
    )
    parser.add_argument(
        "--exec-dir",
        metavar="DIR",
        help=(
            "Can be combined with any mode above. Directory tree containing "
            "extra JaCoCo .exec/.ec files (e.g., pulled from androidTest or "
            "MobileHarness runs) to merge via "
            "-Pxr.coverage.execDir=<absolute_path>."
        ),
    )
    return parser


def parse_args(
    argv: Optional[Sequence[str]] = None,
) -> Tuple[argparse.Namespace, List[str]]:
    """Parses script options and validates `--exec-dir` before changing cwd."""
    parser = _build_parser()
    args, extra_args = parser.parse_known_args(argv)
    if extra_args and extra_args[0] == "--":
        extra_args = extra_args[1:]

    if args.exec_dir is not None:
        exec_path = Path(args.exec_dir)
        if not args.exec_dir.strip() or not exec_path.is_dir():
            parser.error(f"--exec-dir directory does not exist: {args.exec_dir}")
        args.exec_dir = str(exec_path.resolve())

    return args, extra_args


def build_command(
    args: argparse.Namespace,
    extra_args: Sequence[str],
) -> List[str]:
    """Builds the Gradle or busytown CI command to execute from SUPPORT_ROOT."""
    forwarded_args = list(extra_args)
    if args.exec_dir is not None:
        forwarded_args.insert(0, f"-Pxr.coverage.execDir={args.exec_dir}")

    if args.ci:
        runner = SUPPORT_ROOT / "busytown" / "impl" / "host_test_common_test_runner.sh"
        return [
            str(runner),
            "impl/build.sh",
            CI_TASKS,
            CI_INIT_SCRIPT_ARG,
            *forwarded_args,
        ]

    if args.with_apks:
        tasks = [":runXrUnitTestsWithCoverage", "zipTestConfigsWithApks"]
    elif args.report_only:
        tasks = [":createXrCoverageReport"]
    else:
        tasks = [":runXrUnitTestsWithCoverage"]

    return ["./gradlew", "--init-script", str(INIT_SCRIPT), *tasks, *forwarded_args]


def main(argv: Optional[Sequence[str]] = None) -> int:
    args, extra_args = parse_args(argv)
    cmd = build_command(args, extra_args)

    env = os.environ.copy()
    env["ANDROIDX_PROJECTS"] = "XR"

    result = subprocess.run(cmd, cwd=SUPPORT_ROOT, env=env, check=False)
    return result.returncode


if __name__ == "__main__":
    sys.exit(main())
