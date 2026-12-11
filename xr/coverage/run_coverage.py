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

Reports are written under ``$DIST_DIR/xr-coverage/{unit,integration,combined}/``
(defaulting to
``../../out/dist/xr-coverage/{unit,integration,combined}/{report.xml,html}``
relative to ``frameworks/support``).

Invocation modes (mutually exclusive):
  (default)     Instruments ``:xr:*`` release libraries, executes
                ``testReleaseUnitTest`` across eligible XR libraries via
                ``:runXrUnitTestsWithCoverage``, and writes ``unit/`` (plus
                ``combined/`` or ``all`` when requested via ``--scope``, or
                defaulting to ``all`` when an exec dir is given via
                ``--exec-dir``, ``-Pxr.coverage.execDir``, or
                ``XR_COVERAGE_EXEC_DIR``).
  --with-apks   Runs everything in default mode plus ``zipTestConfigsWithApks``
                so instrumented ``:xr:*`` test APKs are packaged for
                downstream on-device / MobileHarness instrumentation runs.
  --report-only Runs only report generation tasks without executing host
                unit tests. Defaults to ``--scope all`` (generating separate
                ``unit``, ``integration``, and ``combined`` reports from
                existing ``.exec``/``.ec`` outputs and any exec dir). Note:
                Gradle skips any requested report scope that has no matching
                execution files, leaving any earlier output in that scope
                directory untouched.
  --ci          For Android Build (AB) postsubmit bots rather than local dev
                runs: invokes ``busytown/impl/host_test_common_test_runner.sh``
                (``impl/build.sh``) to run ``--with-apks`` coverage alongside AB
                artifact/test-failure handling (``--continue``, ``DIST_DIR``,
                ``zipOwnersFiles``, ``createModuleInfo``).

Optional flags:
  --scope       Selects which coverage report(s) to generate:
                ``unit`` (:createXrUnitCoverageReport, ``.exec`` only),
                ``integration`` (:createXrIntegrationCoverageReport,
                ``.ec`` only; requires ``--report-only``),
                ``combined`` (:createXrCoverageReport, ``.exec`` + ``.ec``;
                also writes ``unit/`` when running unit tests),
                or ``all`` (all three reports).
  --exec-dir    Can be combined with any of the 4 modes above. Validates and
                passes ``-Pxr.coverage.execDir=<abs_path>``. Files are routed
                by extension: ``.exec`` files feed ``unit``/``combined``, and
                ``.ec`` files feed ``integration``/``combined`` (rename any
                device-pulled ``.exec`` files to ``.ec`` for integration
                reporting).

Any unrecognized trailing arguments are forwarded directly to ``./gradlew`` (or
to ``host_test_common_test_runner.sh`` in ``--ci`` mode).

Examples:
  xr/coverage/run_coverage.py
  xr/coverage/run_coverage.py --with-apks
  xr/coverage/run_coverage.py --report-only --scope integration --exec-dir ./pulled_ec
  xr/coverage/run_coverage.py --report-only --exec-dir ./pulled_ec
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
UNIT_REPORT_TASK = ":createXrUnitCoverageReport"
INTEGRATION_REPORT_TASK = ":createXrIntegrationCoverageReport"
COMBINED_REPORT_TASK = ":createXrCoverageReport"
RUN_UNIT_TESTS_TASK = ":runXrUnitTestsWithCoverage"
CI_TAIL_TASKS = ("zipTestConfigsWithApks", "zipOwnersFiles", "createModuleInfo")
SCOPE_CHOICES = ("unit", "integration", "combined", "all")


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
            "  xr/coverage/run_coverage.py --report-only --scope integration --exec-dir ./pulled_ec\n"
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
            "Generate coverage report(s) without running unit tests; "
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
        "--scope",
        choices=SCOPE_CHOICES,
        default=None,
        help=(
            "Which coverage report(s) to write under $DIST_DIR/xr-coverage/: "
            "'unit' (unit/, .exec only), "
            "'integration' (integration/, .ec only; requires --report-only), "
            "'combined' (combined/, .exec + .ec; also writes unit/ when "
            "running unit tests), or 'all' (unit, integration, and combined). "
            "Defaults to 'all' for --report-only or when an external exec dir "
            "is set, and 'unit' otherwise."
        ),
    )
    parser.add_argument(
        "--exec-dir",
        metavar="DIR",
        help=(
            "Can be combined with any mode above. Directory tree containing "
            "extra JaCoCo execution files passed via "
            "-Pxr.coverage.execDir=<absolute_path>. Files are routed by "
            "extension (.exec -> unit/combined, .ec -> integration/combined; "
            "rename device-pulled .exec files to .ec for integration)."
        ),
    )
    return parser


def _has_external_exec_dir(
    args: argparse.Namespace,
    extra_args: Sequence[str],
) -> bool:
    """Returns True if an exec dir was passed via flag, Gradle arg, or env."""
    if args.exec_dir is not None:
        return True
    if os.environ.get("XR_COVERAGE_EXEC_DIR", "").strip():
        return True
    prefix = "-Pxr.coverage.execDir="
    return any(
        arg.startswith(prefix) and bool(arg[len(prefix) :].strip())
        for arg in extra_args
    )


def resolve_scope(
    args: argparse.Namespace,
    extra_args: Sequence[str] = (),
) -> str:
    """Resolves the effective coverage scope from flags and environment."""
    explicit_scope = getattr(args, "scope", None)
    if explicit_scope is not None:
        return explicit_scope
    if args.report_only or _has_external_exec_dir(args, extra_args):
        return "all"
    return "unit"


def _report_tasks_for_scope(
    scope: str,
    *,
    include_unit_task: bool,
) -> List[str]:
    """Maps a resolved scope to the corresponding Gradle tasks."""
    if include_unit_task:
        if scope == "unit":
            return [RUN_UNIT_TESTS_TASK]
        if scope == "combined":
            return [RUN_UNIT_TESTS_TASK, COMBINED_REPORT_TASK]
        if scope == "all":
            return [
                RUN_UNIT_TESTS_TASK,
                INTEGRATION_REPORT_TASK,
                COMBINED_REPORT_TASK,
            ]
        raise ValueError("--scope integration requires --report-only")

    scope_task_map = {
        "unit": [UNIT_REPORT_TASK],
        "integration": [INTEGRATION_REPORT_TASK],
        "combined": [COMBINED_REPORT_TASK],
        "all": [
            UNIT_REPORT_TASK,
            INTEGRATION_REPORT_TASK,
            COMBINED_REPORT_TASK,
        ],
    }
    if scope not in scope_task_map:
        raise ValueError(f"Unsupported scope: {scope}")
    return list(scope_task_map[scope])


def parse_args(
    argv: Optional[Sequence[str]] = None,
) -> Tuple[argparse.Namespace, List[str]]:
    """Parses script options and validates `--exec-dir` and `--scope`."""
    parser = _build_parser()
    args, extra_args = parser.parse_known_args(argv)
    if extra_args and extra_args[0] == "--":
        extra_args = extra_args[1:]

    if args.exec_dir is not None:
        exec_path = Path(args.exec_dir)
        if not args.exec_dir.strip() or not exec_path.is_dir():
            parser.error(f"--exec-dir directory does not exist: {args.exec_dir}")
        args.exec_dir = str(exec_path.resolve())

    if args.scope == "integration" and not args.report_only:
        parser.error("--scope integration requires --report-only")

    args.scope = resolve_scope(args, extra_args)
    return args, extra_args


def build_command(
    args: argparse.Namespace,
    extra_args: Sequence[str],
) -> List[str]:
    """Builds the Gradle or busytown CI command to execute from SUPPORT_ROOT."""
    forwarded_args = list(extra_args)
    if args.exec_dir is not None:
        forwarded_args.insert(0, f"-Pxr.coverage.execDir={args.exec_dir}")

    scope = resolve_scope(args, extra_args)
    if args.ci:
        runner = SUPPORT_ROOT / "busytown" / "impl" / "host_test_common_test_runner.sh"
        ci_tasks = [
            *_report_tasks_for_scope(scope, include_unit_task=True),
            *CI_TAIL_TASKS,
        ]
        return [
            str(runner),
            "impl/build.sh",
            " ".join(ci_tasks),
            CI_INIT_SCRIPT_ARG,
            *forwarded_args,
        ]

    tasks = _report_tasks_for_scope(scope, include_unit_task=not args.report_only)
    if args.with_apks:
        tasks.append("zipTestConfigsWithApks")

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
