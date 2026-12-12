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
  (default)     Instruments ``:xr:*`` release libraries and ``xr-integration-tests``
                apps, runs the test suites for the selected ``--scope``, and
                writes coverage reports. Without ``--scope`` or an external exec
                dir, defaults to ``unit`` (host unit tests only). When
                ``--scope`` includes instrumented coverage (``integration``,
                ``combined``, or ``all``) without ``--report-only`` or an
                external exec dir, auto-detects a connected ``adb`` XR headset
                or API 36+ Projected device (honoring ``ANDROID_SERIAL``) and
                fails gracefully if no compatible device is ready.
  --with-apks   Runs everything in default mode plus ``zipTestConfigsWithApks``
                so instrumented ``:xr:*`` test APKs are packaged for
                downstream on-device / MobileHarness instrumentation runs.
  --report-only Runs only report generation tasks without executing host or
                device tests. Defaults to ``--scope all`` (generating separate
                ``unit``, ``integration``, and ``combined`` reports from
                existing ``.exec``/``.ec`` outputs and any exec dir). Note:
                Gradle skips any requested report scope that has no matching
                execution files, leaving any earlier output in that scope
                directory untouched.
  --ci          For Android Build (AB) postsubmit bots rather than local dev
                runs: invokes ``busytown/impl/host_test_common_test_runner.sh``
                (``impl/build.sh``) to run host unit coverage and package
                instrumented XR test APKs (``zipTestConfigsWithApks``) alongside
                AB artifact/test-failure handling (``--continue``, ``DIST_DIR``,
                ``zipOwnersFiles``, ``createModuleInfo``).

Optional flags:
  --scope       Selects which coverage report(s) to generate:
                ``unit`` (:createXrUnitCoverageReport, ``.exec`` only),
                ``integration`` (:createXrIntegrationCoverageReport,
                ``.ec`` only; runs connected device tests unless
                ``--report-only`` or an external exec dir is set, and
                aggregates all ``.ec`` files present in XR build dirs),
                ``combined`` (:createXrCoverageReport, ``.exec`` + ``.ec``;
                also writes ``unit/`` when running unit tests and
                ``integration/`` when running connected device tests),
                or ``all`` (all three reports). Note: Gradle skips any
                requested report scope with zero matching execution files,
                leaving any earlier output in that directory untouched.
  --exec-dir    Can be combined with any of the 4 modes above. Validates and
                passes ``-Pxr.coverage.execDir=<abs_path>`` and aggregates
                external files instead of running live connected device tests.
                Files are routed by extension: ``.exec`` files feed
                ``unit``/``combined``, and ``.ec`` files feed
                ``integration``/``combined`` (rename any device-pulled ``.exec``
                files to ``.ec`` for integration reporting).

Any unrecognized trailing arguments are forwarded directly to ``./gradlew`` (or
to ``host_test_common_test_runner.sh`` in ``--ci`` mode).

Examples:
  xr/coverage/run_coverage.py
  xr/coverage/run_coverage.py --scope integration
  xr/coverage/run_coverage.py --scope all
  xr/coverage/run_coverage.py --with-apks
  xr/coverage/run_coverage.py --report-only --scope integration --exec-dir ./pulled_ec
  xr/coverage/run_coverage.py --report-only --exec-dir ./pulled_ec
  xr/coverage/run_coverage.py --ci
"""

import argparse
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
from typing import List, Optional, Sequence, Set, Tuple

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
RUN_HEADSET_INTEGRATION_TESTS_TASK = ":runXrHeadsetIntegrationTestsWithCoverage"
RUN_PROJECTED_INTEGRATION_TESTS_TASK = ":runXrProjectedIntegrationTestsWithCoverage"
CI_TAIL_TASKS = ("zipTestConfigsWithApks", "zipOwnersFiles", "createModuleInfo")
SCOPE_CHOICES = ("unit", "integration", "combined", "all")
PROJECTED_MIN_SDK = 36
PROJECTED_DISPLAY_NAME = "ProjectionDisplay"
SURFACE_FLINGER_PROJECTED_DISPLAY_REGEX = re.compile(
    rf'^\s*Display\s+(\d+)\b.*displayName="{PROJECTED_DISPLAY_NAME}"(?:\s|$)'
)
ADB_TIMEOUT_SECONDS = 15


class DeviceDetectionError(RuntimeError):
    """Raised when connected XR device auto-detection cannot select a target."""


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
            "  xr/coverage/run_coverage.py --scope integration\n"
            "  xr/coverage/run_coverage.py --scope all\n"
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
            "Run coverage tests for the selected --scope and package "
            "instrumented XR test APKs (zipTestConfigsWithApks)."
        ),
    )
    mode_group.add_argument(
        "--report-only",
        action="store_true",
        help=(
            "Generate coverage report(s) without running host or device tests; "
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
            "'integration' (integration/, .ec only; runs connected device tests "
            "unless --report-only or an external exec dir is set), "
            "'combined' (combined/, .exec + .ec; also writes unit/ when "
            "running unit tests and integration/ when running connected tests), "
            "or 'all' (unit, integration, and combined). Defaults to 'all' for "
            "--report-only or when an external exec dir is set, and 'unit' "
            "otherwise."
        ),
    )
    parser.add_argument(
        "--exec-dir",
        metavar="DIR",
        help=(
            "Can be combined with any mode above. Directory tree containing "
            "extra JaCoCo execution files passed via "
            "-Pxr.coverage.execDir=<absolute_path> (skips live connected "
            "device test execution). Files are routed by extension "
            "(.exec -> unit/combined, .ec -> integration/combined; rename "
            "device-pulled .exec files to .ec for integration)."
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


def needs_connected_device(
    args: argparse.Namespace,
    extra_args: Sequence[str] = (),
) -> bool:
    """Returns True when this invocation should execute connected device tests."""
    if args.report_only or args.ci or _has_external_exec_dir(args, extra_args):
        return False
    return resolve_scope(args, extra_args) in ("integration", "combined", "all")


def _adb_in_sdk(sdk_root: Path) -> Optional[str]:
    """Returns executable adb inside ``sdk_root/platform-tools`` if present."""
    candidate = sdk_root / "platform-tools" / "adb"
    if candidate.is_file() and os.access(candidate, os.X_OK):
        return str(candidate)
    return None


def find_adb() -> Optional[str]:
    """Locates adb matching AndroidX ./gradlew SDK precedence before PATH."""
    # Match development/build-environment/build-environment.sh so adb version matches
    # AGP sdkComponents.adb and avoids mid-run adb server restarts.
    sdk_dir_name = "fullsdk-darwin" if sys.platform == "darwin" else "fullsdk-linux"
    candidate_sdks = [SUPPORT_ROOT.parents[1] / "prebuilts" / sdk_dir_name]
    for env_var in ("ANDROID_HOME", "ANDROID_SDK_ROOT"):
        env_sdk = os.environ.get(env_var, "").strip()
        if env_sdk:
            candidate_sdks.append(Path(env_sdk))

    for sdk_root in candidate_sdks:
        adb_path = _adb_in_sdk(sdk_root)
        if adb_path is not None:
            return adb_path

    return shutil.which("adb")


def _run_adb(
    adb_path: str,
    adb_args: Sequence[str],
) -> subprocess.CompletedProcess:
    """Runs an adb command with a bounded timeout."""
    try:
        return subprocess.run(
            [adb_path, *adb_args],
            capture_output=True,
            text=True,
            check=False,
            timeout=ADB_TIMEOUT_SECONDS,
        )
    except (OSError, subprocess.TimeoutExpired) as err:
        raise DeviceDetectionError(
            f"Failed to run '{adb_path} {' '.join(adb_args)}': {err}"
        ) from err


def _parse_adb_devices(output: str) -> Tuple[List[str], List[Tuple[str, str]]]:
    """Parses `adb devices` output into online serials and non-online entries."""
    online_serials: List[str] = []
    other_devices: List[Tuple[str, str]] = []
    saw_header = False
    for raw_line in output.splitlines():
        line = raw_line.strip()
        if not line or line.startswith("* "):
            continue
        if line.startswith("List of devices attached"):
            saw_header = True
            continue
        if not saw_header:
            continue
        parts = line.split()
        if len(parts) < 2:
            continue
        serial, state = parts[0], parts[1]
        if state == "device":
            online_serials.append(serial)
        else:
            other_devices.append((serial, state))
    return online_serials, other_devices


def _parse_pm_features(output: str) -> Set[str]:
    """Extracts exact feature names from `pm list features` output."""
    features: Set[str] = set()
    for raw_line in output.splitlines():
        line = raw_line.strip()
        if not line.startswith("feature:"):
            continue
        feature_spec = line[len("feature:") :]
        feature_name = feature_spec.split("=", 1)[0].strip()
        if feature_name:
            features.add(feature_name)
    return features


def _has_projected_display(adb_path: str, serial: str) -> bool:
    """Returns True if SurfaceFlinger reports an active ProjectionDisplay."""
    display_result = _run_adb(
        adb_path, ["-s", serial, "shell", "dumpsys", "SurfaceFlinger", "--display-id"]
    )
    if display_result.returncode != 0:
        detail = (display_result.stderr or display_result.stdout).strip()
        raise DeviceDetectionError(
            f"Failed to inspect displays on adb device {serial}: {detail}"
        )

    return any(
        SURFACE_FLINGER_PROJECTED_DISPLAY_REGEX.match(line)
        for line in display_result.stdout.splitlines()
    )


def _classify_device(adb_path: str, serial: str) -> Tuple[str, str]:
    """Classifies an online adb device as headset, projected, or unsupported."""
    features_result = _run_adb(
        adb_path, ["-s", serial, "shell", "pm", "list", "features"]
    )
    if features_result.returncode != 0:
        detail = (features_result.stderr or features_result.stdout).strip()
        raise DeviceDetectionError(
            f"Failed to inspect features on adb device {serial}: {detail}"
        )

    features = _parse_pm_features(features_result.stdout)
    is_xr_projected = "com.google.android.feature.XR_PROJECTED" in features
    is_headset = not is_xr_projected and (
        "com.google.android.feature.XR" in features
        or any(name.startswith("android.software.xr.") for name in features)
    )
    if is_headset:
        return "headset", "XR headset"

    sdk_result = _run_adb(
        adb_path, ["-s", serial, "shell", "getprop", "ro.build.version.sdk"]
    )
    if sdk_result.returncode != 0:
        detail = (sdk_result.stderr or sdk_result.stdout).strip()
        raise DeviceDetectionError(
            f"Failed to read SDK version on adb device {serial}: {detail}"
        )

    raw_sdk = sdk_result.stdout.strip()
    sdk_level = int(raw_sdk) if raw_sdk.isdigit() else None
    sdk_desc = f"API {sdk_level}" if sdk_level is not None else "unknown API"
    if sdk_level is None or sdk_level < PROJECTED_MIN_SDK:
        if is_xr_projected:
            return (
                "unsupported",
                f"{sdk_desc}, XR_PROJECTED, requires API {PROJECTED_MIN_SDK}+",
            )
        return "unsupported", f"{sdk_desc}, non-XR"

    if _has_projected_display(adb_path, serial):
        return "projected", f"{sdk_desc}, paired {PROJECTED_DISPLAY_NAME}"

    if is_xr_projected:
        return "unsupported", f"{sdk_desc}, XR_PROJECTED, no paired Projected display"
    return "unsupported", f"{sdk_desc}, non-XR, no paired Projected display"


def detect_connected_device() -> Tuple[str, str]:
    """Auto-detects a connected XR headset or API 36+ Projected device via adb."""
    adb_path = find_adb()
    if adb_path is None:
        raise DeviceDetectionError(
            "adb not found on PATH or in AndroidX prebuilts. Connect an XR "
            "device with adb available, or pass --report-only / --exec-dir "
            "to aggregate existing .ec files."
        )

    devices_result = _run_adb(adb_path, ["devices"])
    if devices_result.returncode != 0:
        detail = (devices_result.stderr or devices_result.stdout).strip()
        raise DeviceDetectionError(f"`adb devices` failed: {detail}")

    online_serials, other_devices = _parse_adb_devices(devices_result.stdout)
    explicit_serial = os.environ.get("ANDROID_SERIAL", "").strip()
    if explicit_serial:
        if explicit_serial not in online_serials:
            other_note = (
                " (non-online: "
                + ", ".join(f"{serial}={state}" for serial, state in other_devices)
                + ")"
                if other_devices
                else ""
            )
            online_note = ", ".join(online_serials) if online_serials else "none"
            raise DeviceDetectionError(
                f"ANDROID_SERIAL={explicit_serial} is not an online adb device "
                f"(online: {online_note}){other_note}. Connect the device or "
                "pass --report-only / --exec-dir to aggregate existing .ec files."
            )
        candidate_serials = [explicit_serial]
    else:
        if not online_serials:
            other_note = (
                " Non-online devices: "
                + ", ".join(f"{serial} ({state})" for serial, state in other_devices)
                + "."
                if other_devices
                else ""
            )
            raise DeviceDetectionError(
                "No online adb device found for instrumented integration tests."
                f"{other_note} Connect an XR headset (API 34+) or paired "
                "Projected device (API 36+), or pass --report-only / "
                "--exec-dir <dir> to aggregate existing .ec files."
            )
        candidate_serials = online_serials

    compatible: List[Tuple[str, str]] = []
    unsupported_notes: List[str] = []
    for serial in candidate_serials:
        try:
            device_type, reason = _classify_device(adb_path, serial)
        except DeviceDetectionError as err:
            if explicit_serial:
                raise
            unsupported_notes.append(f"{serial} (inspection failed: {err})")
            continue
        if device_type in ("headset", "projected"):
            compatible.append((serial, device_type))
        else:
            unsupported_notes.append(f"{serial} ({reason})")

    if not compatible:
        devices_desc = ", ".join(unsupported_notes)
        raise DeviceDetectionError(
            "No compatible XR device found for instrumented integration tests "
            f"(inspected: {devices_desc}). Connect an XR headset or an API "
            f"{PROJECTED_MIN_SDK}+ paired Projected device (or set "
            "ANDROID_SERIAL=<serial>), or pass --report-only / --exec-dir "
            "<dir> to aggregate existing .ec files."
        )

    if len(compatible) > 1:
        choices = ", ".join(
            f"{serial} ({device_type})" for serial, device_type in compatible
        )
        raise DeviceDetectionError(
            "Multiple compatible XR devices are connected: "
            f"{choices}. Set ANDROID_SERIAL=<serial> to choose which device "
            "to run instrumented integration tests against."
        )

    return compatible[0]


def _integration_run_task_for_device(device_type: Optional[str]) -> str:
    """Returns the connected integration Gradle task for a detected device type."""
    if device_type == "headset":
        return RUN_HEADSET_INTEGRATION_TESTS_TASK
    if device_type == "projected":
        return RUN_PROJECTED_INTEGRATION_TESTS_TASK
    raise ValueError(f"Unsupported connected device type: {device_type}")


def _tasks_for_invocation(
    args: argparse.Namespace,
    scope: str,
    *,
    run_connected_integration: bool,
    device_type: Optional[str],
) -> List[str]:
    """Maps invocation flags and scope to the corresponding Gradle tasks."""
    if args.report_only:
        report_task_map = {
            "unit": [UNIT_REPORT_TASK],
            "integration": [INTEGRATION_REPORT_TASK],
            "combined": [COMBINED_REPORT_TASK],
            "all": [
                UNIT_REPORT_TASK,
                INTEGRATION_REPORT_TASK,
                COMBINED_REPORT_TASK,
            ],
        }
        if scope not in report_task_map:
            raise ValueError(f"Unsupported scope: {scope}")
        return list(report_task_map[scope])

    if run_connected_integration:
        integration_task = _integration_run_task_for_device(device_type)
        if scope == "integration":
            return [integration_task]
        if scope in ("combined", "all"):
            return [RUN_UNIT_TESTS_TASK, integration_task, COMBINED_REPORT_TASK]
        raise ValueError(f"Unexpected scope for connected integration run: {scope}")

    if scope == "unit":
        return [RUN_UNIT_TESTS_TASK]
    if scope == "integration":
        if args.ci:
            raise ValueError("--scope integration cannot be combined with --ci")
        return [INTEGRATION_REPORT_TASK]
    if scope == "combined":
        return [RUN_UNIT_TESTS_TASK, COMBINED_REPORT_TASK]
    if scope == "all":
        return [
            RUN_UNIT_TESTS_TASK,
            INTEGRATION_REPORT_TASK,
            COMBINED_REPORT_TASK,
        ]
    raise ValueError(f"Unsupported scope: {scope}")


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

    if args.scope == "integration" and args.ci:
        parser.error("--scope integration cannot be combined with --ci")

    args.scope = resolve_scope(args, extra_args)
    return args, extra_args


def build_command(
    args: argparse.Namespace,
    extra_args: Sequence[str],
    *,
    device_type: Optional[str] = None,
) -> List[str]:
    """Builds the Gradle or busytown CI command to execute from SUPPORT_ROOT."""
    forwarded_args = list(extra_args)
    if args.exec_dir is not None:
        forwarded_args.insert(0, f"-Pxr.coverage.execDir={args.exec_dir}")

    scope = resolve_scope(args, extra_args)
    run_connected = needs_connected_device(args, extra_args)
    tasks = _tasks_for_invocation(
        args,
        scope,
        run_connected_integration=run_connected,
        device_type=device_type,
    )
    if args.ci:
        runner = SUPPORT_ROOT / "busytown" / "impl" / "host_test_common_test_runner.sh"
        ci_tasks = [*tasks, *CI_TAIL_TASKS]
        return [
            str(runner),
            "impl/build.sh",
            " ".join(ci_tasks),
            CI_INIT_SCRIPT_ARG,
            *forwarded_args,
        ]

    if args.with_apks:
        tasks.append("zipTestConfigsWithApks")

    gradle_flags = ["--init-script", str(INIT_SCRIPT)]
    if (
        run_connected
        and "--no-configure-on-demand" not in forwarded_args
        and "--configure-on-demand" not in forwarded_args
    ):
        gradle_flags.append("--no-configure-on-demand")

    return ["./gradlew", *gradle_flags, *tasks, *forwarded_args]


def main(argv: Optional[Sequence[str]] = None) -> int:
    args, extra_args = parse_args(argv)
    selected_serial: Optional[str] = None
    device_type: Optional[str] = None
    if needs_connected_device(args, extra_args):
        try:
            selected_serial, device_type = detect_connected_device()
        except DeviceDetectionError as err:
            print(f"Error: {err}", file=sys.stderr)
            return 1
        print(
            f"Detected connected {device_type} device: {selected_serial}",
            file=sys.stderr,
        )

    cmd = build_command(args, extra_args, device_type=device_type)

    env = os.environ.copy()
    env["ANDROIDX_PROJECTS"] = "XR"
    if selected_serial is not None:
        env["ANDROID_SERIAL"] = selected_serial

    result = subprocess.run(cmd, cwd=SUPPORT_ROOT, env=env, check=False)
    return result.returncode


if __name__ == "__main__":
    sys.exit(main())
