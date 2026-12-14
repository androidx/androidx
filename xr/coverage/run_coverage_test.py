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

"""Unit tests for xr/coverage/run_coverage.py."""

import io
import os
from pathlib import Path
import subprocess
import tempfile
import unittest
from unittest import mock

import run_coverage


EXPECTED_CI_TASKS = (
    ":runXrUnitTestsWithCoverage zipTestConfigsWithApks "
    "zipOwnersFiles createModuleInfo"
)


class RunCoverageTest(unittest.TestCase):

    def setUp(self):
        super().setUp()
        env_patcher = mock.patch.dict(os.environ, {}, clear=False)
        env_patcher.start()
        os.environ.pop("XR_COVERAGE_EXEC_DIR", None)
        os.environ.pop("ANDROID_SERIAL", None)
        os.environ.pop("ANDROID_HOME", None)
        os.environ.pop("ANDROID_SDK_ROOT", None)
        self.addCleanup(env_patcher.stop)

    def test_resolved_paths_point_to_support_root_files(self):
        support_root = run_coverage.SUPPORT_ROOT
        init_script = run_coverage.INIT_SCRIPT
        ci_runner = support_root / "busytown" / "impl" / "host_test_common_test_runner.sh"

        self.assertEqual(support_root.name, "support")
        self.assertTrue((support_root / "gradlew").is_file())
        self.assertTrue((support_root / "settings.gradle").is_file())
        self.assertTrue(init_script.is_file())
        self.assertTrue(ci_runner.is_file())
        self.assertEqual(
            run_coverage.CI_INIT_SCRIPT_ARG,
            "--init-script=xr/coverage/coverage.init.gradle",
        )

    def test_default_mode_builds_unit_coverage_command(self):
        args, extra = run_coverage.parse_args([])

        cmd = run_coverage.build_command(args, extra)

        self.assertEqual(args.scope, "unit")
        self.assertEqual(
            cmd,
            [
                "./gradlew",
                "--init-script",
                str(run_coverage.INIT_SCRIPT),
                ":runXrUnitTestsWithCoverage",
            ],
        )

    def test_with_apks_mode(self):
        args, extra = run_coverage.parse_args(["--with-apks", "--offline"])

        cmd = run_coverage.build_command(args, extra)

        self.assertEqual(args.scope, "unit")
        self.assertEqual(
            cmd,
            [
                "./gradlew",
                "--init-script",
                str(run_coverage.INIT_SCRIPT),
                ":runXrUnitTestsWithCoverage",
                "zipTestConfigsWithApks",
                "--offline",
            ],
        )

    def test_with_apks_mode_with_combined_scope_runs_connected_device(self):
        args, extra = run_coverage.parse_args(
            ["--with-apks", "--scope", "combined", "--offline"]
        )

        self.assertTrue(run_coverage.needs_connected_device(args, extra))
        cmd = run_coverage.build_command(args, extra, device_type="headset")

        self.assertEqual(
            cmd,
            [
                "./gradlew",
                "--init-script",
                str(run_coverage.INIT_SCRIPT),
                "--no-configure-on-demand",
                ":runXrUnitTestsWithCoverage",
                ":runXrHeadsetIntegrationTestsWithCoverage",
                ":createXrCoverageReport",
                "zipTestConfigsWithApks",
                "--offline",
            ],
        )

    def test_integration_scope_builds_connected_headset_command(self):
        args, extra = run_coverage.parse_args(["--scope", "integration"])

        self.assertTrue(run_coverage.needs_connected_device(args, extra))
        cmd = run_coverage.build_command(args, extra, device_type="headset")

        self.assertEqual(
            cmd,
            [
                "./gradlew",
                "--init-script",
                str(run_coverage.INIT_SCRIPT),
                "--no-configure-on-demand",
                ":runXrHeadsetIntegrationTestsWithCoverage",
            ],
        )

    def test_all_scope_builds_connected_projected_command(self):
        args, extra = run_coverage.parse_args(["--scope", "all"])

        self.assertTrue(run_coverage.needs_connected_device(args, extra))
        cmd = run_coverage.build_command(args, extra, device_type="projected")

        self.assertEqual(
            cmd,
            [
                "./gradlew",
                "--init-script",
                str(run_coverage.INIT_SCRIPT),
                "--no-configure-on-demand",
                ":runXrUnitTestsWithCoverage",
                ":runXrProjectedIntegrationTestsWithCoverage",
                ":createXrCoverageReport",
            ],
        )

    def test_connected_command_does_not_duplicate_no_configure_on_demand(self):
        args, extra = run_coverage.parse_args(
            ["--scope", "integration", "--no-configure-on-demand"]
        )

        cmd = run_coverage.build_command(args, extra, device_type="headset")

        self.assertEqual(
            cmd,
            [
                "./gradlew",
                "--init-script",
                str(run_coverage.INIT_SCRIPT),
                ":runXrHeadsetIntegrationTestsWithCoverage",
                "--no-configure-on-demand",
            ],
        )

    def test_integration_scope_with_exec_dir_skips_connected_device(self):
        with tempfile.TemporaryDirectory() as tmpdir:
            exec_dir = Path(tmpdir).resolve()
            args, extra = run_coverage.parse_args(
                ["--scope", "integration", "--exec-dir", str(exec_dir)]
            )

            self.assertFalse(run_coverage.needs_connected_device(args, extra))
            cmd = run_coverage.build_command(args, extra)

            self.assertEqual(
                cmd,
                [
                    "./gradlew",
                    "--init-script",
                    str(run_coverage.INIT_SCRIPT),
                    ":createXrIntegrationCoverageReport",
                    f"-Pxr.coverage.execDir={exec_dir}",
                ],
            )

    def test_default_mode_with_exec_dir_defaults_to_all_scope(self):
        with tempfile.TemporaryDirectory() as tmpdir:
            exec_dir = Path(tmpdir).resolve()
            args, extra = run_coverage.parse_args(["--exec-dir", str(exec_dir)])

            cmd = run_coverage.build_command(args, extra)

            self.assertEqual(args.scope, "all")
            self.assertEqual(
                cmd,
                [
                    "./gradlew",
                    "--init-script",
                    str(run_coverage.INIT_SCRIPT),
                    ":runXrUnitTestsWithCoverage",
                    ":createXrIntegrationCoverageReport",
                    ":createXrCoverageReport",
                    f"-Pxr.coverage.execDir={exec_dir}",
                ],
            )

    def test_default_mode_with_explicit_unit_scope_and_exec_dir(self):
        with tempfile.TemporaryDirectory() as tmpdir:
            exec_dir = Path(tmpdir).resolve()
            args, extra = run_coverage.parse_args(
                ["--scope", "unit", "--exec-dir", str(exec_dir)]
            )

            cmd = run_coverage.build_command(args, extra)

            self.assertEqual(args.scope, "unit")
            self.assertEqual(
                cmd,
                [
                    "./gradlew",
                    "--init-script",
                    str(run_coverage.INIT_SCRIPT),
                    ":runXrUnitTestsWithCoverage",
                    f"-Pxr.coverage.execDir={exec_dir}",
                ],
            )

    def test_default_mode_forwarded_exec_dir_property_defaults_to_all(self):
        args, extra = run_coverage.parse_args(
            ["-Pxr.coverage.execDir=/tmp/pulled_ec"]
        )

        cmd = run_coverage.build_command(args, extra)

        self.assertEqual(args.scope, "all")
        self.assertEqual(
            cmd,
            [
                "./gradlew",
                "--init-script",
                str(run_coverage.INIT_SCRIPT),
                ":runXrUnitTestsWithCoverage",
                ":createXrIntegrationCoverageReport",
                ":createXrCoverageReport",
                "-Pxr.coverage.execDir=/tmp/pulled_ec",
            ],
        )

    def test_default_mode_with_env_exec_dir_defaults_to_all_scope(self):
        os.environ["XR_COVERAGE_EXEC_DIR"] = "/tmp/pulled_ec"
        args, extra = run_coverage.parse_args([])

        cmd = run_coverage.build_command(args, extra)

        self.assertEqual(args.scope, "all")
        self.assertEqual(
            cmd,
            [
                "./gradlew",
                "--init-script",
                str(run_coverage.INIT_SCRIPT),
                ":runXrUnitTestsWithCoverage",
                ":createXrIntegrationCoverageReport",
                ":createXrCoverageReport",
            ],
        )

    def test_report_only_without_scope_or_exec_dir_defaults_to_all_scope(self):
        args, extra = run_coverage.parse_args(["--report-only"])

        cmd = run_coverage.build_command(args, extra)

        self.assertEqual(args.scope, "all")
        self.assertEqual(
            cmd,
            [
                "./gradlew",
                "--init-script",
                str(run_coverage.INIT_SCRIPT),
                ":createXrUnitCoverageReport",
                ":createXrIntegrationCoverageReport",
                ":createXrCoverageReport",
            ],
        )

    def test_report_only_defaults_to_all_and_canonicalizes_exec_dir(self):
        with tempfile.TemporaryDirectory() as tmpdir:
            rel_parent = Path(tmpdir)
            subdir = rel_parent / "pulled_ec"
            subdir.mkdir()
            prev_cwd = Path.cwd()
            try:
                os.chdir(rel_parent)
                args, extra = run_coverage.parse_args(
                    ["--report-only", "--exec-dir", "pulled_ec"]
                )
            finally:
                os.chdir(prev_cwd)

            cmd = run_coverage.build_command(args, extra)

            self.assertEqual(args.scope, "all")
            self.assertEqual(args.exec_dir, str(subdir.resolve()))
            self.assertEqual(
                cmd,
                [
                    "./gradlew",
                    "--init-script",
                    str(run_coverage.INIT_SCRIPT),
                    ":createXrUnitCoverageReport",
                    ":createXrIntegrationCoverageReport",
                    ":createXrCoverageReport",
                    f"-Pxr.coverage.execDir={subdir.resolve()}",
                ],
            )

    def test_report_only_explicit_scopes(self):
        scope_cases = (
            ("unit", [":createXrUnitCoverageReport"]),
            ("integration", [":createXrIntegrationCoverageReport"]),
            ("combined", [":createXrCoverageReport"]),
            (
                "all",
                [
                    ":createXrUnitCoverageReport",
                    ":createXrIntegrationCoverageReport",
                    ":createXrCoverageReport",
                ],
            ),
        )
        for scope, expected_tasks in scope_cases:
            with self.subTest(scope=scope):
                args, extra = run_coverage.parse_args(
                    ["--report-only", "--scope", scope]
                )
                cmd = run_coverage.build_command(args, extra)
                self.assertEqual(
                    cmd,
                    [
                        "./gradlew",
                        "--init-script",
                        str(run_coverage.INIT_SCRIPT),
                        *expected_tasks,
                    ],
                )

    def test_ci_mode(self):
        args, extra = run_coverage.parse_args(["--ci", "--rerun-tasks"])

        cmd = run_coverage.build_command(args, extra)

        self.assertEqual(args.scope, "unit")
        self.assertEqual(
            cmd,
            [
                str(
                    run_coverage.SUPPORT_ROOT
                    / "busytown"
                    / "impl"
                    / "host_test_common_test_runner.sh"
                ),
                "impl/build.sh",
                EXPECTED_CI_TASKS,
                run_coverage.CI_INIT_SCRIPT_ARG,
                "--rerun-tasks",
            ],
        )

    def test_ci_mode_with_exec_dir_defaults_to_all_scope(self):
        with tempfile.TemporaryDirectory() as tmpdir:
            exec_dir = Path(tmpdir).resolve()
            args, extra = run_coverage.parse_args(
                ["--ci", "--exec-dir", str(exec_dir), "--rerun-tasks"]
            )

            cmd = run_coverage.build_command(args, extra)

            self.assertEqual(args.scope, "all")
            self.assertEqual(
                cmd,
                [
                    str(
                        run_coverage.SUPPORT_ROOT
                        / "busytown"
                        / "impl"
                        / "host_test_common_test_runner.sh"
                    ),
                    "impl/build.sh",
                    (
                        ":runXrUnitTestsWithCoverage "
                        ":createXrIntegrationCoverageReport "
                        ":createXrCoverageReport "
                        "zipTestConfigsWithApks zipOwnersFiles createModuleInfo"
                    ),
                    run_coverage.CI_INIT_SCRIPT_ARG,
                    f"-Pxr.coverage.execDir={exec_dir}",
                    "--rerun-tasks",
                ],
            )

    def test_ci_mode_with_explicit_unit_scope_and_exec_dir(self):
        with tempfile.TemporaryDirectory() as tmpdir:
            exec_dir = Path(tmpdir).resolve()
            args, extra = run_coverage.parse_args(
                ["--ci", "--scope", "unit", "--exec-dir", str(exec_dir)]
            )

            cmd = run_coverage.build_command(args, extra)

            self.assertEqual(
                cmd,
                [
                    str(
                        run_coverage.SUPPORT_ROOT
                        / "busytown"
                        / "impl"
                        / "host_test_common_test_runner.sh"
                    ),
                    "impl/build.sh",
                    EXPECTED_CI_TASKS,
                    run_coverage.CI_INIT_SCRIPT_ARG,
                    f"-Pxr.coverage.execDir={exec_dir}",
                ],
            )

    def test_integration_scope_with_ci_fails_fast(self):
        with self.assertRaises(SystemExit) as ctx:
            run_coverage.parse_args(["--ci", "--scope", "integration"])

        self.assertEqual(ctx.exception.code, 2)

    def test_find_adb_prefers_androidx_prebuilt_over_env_and_path(self):
        with tempfile.TemporaryDirectory() as tmpdir:
            repo_root = Path(tmpdir)
            support_root = repo_root / "frameworks" / "support"
            support_root.mkdir(parents=True)
            sdk_dir_name = (
                "fullsdk-darwin"
                if run_coverage.sys.platform == "darwin"
                else "fullsdk-linux"
            )
            prebuilt_adb = (
                repo_root / "prebuilts" / sdk_dir_name / "platform-tools" / "adb"
            )
            prebuilt_adb.parent.mkdir(parents=True)
            prebuilt_adb.write_text("#!/bin/sh\n")
            prebuilt_adb.chmod(0o755)

            env_sdk = repo_root / "env_sdk"
            env_adb = env_sdk / "platform-tools" / "adb"
            env_adb.parent.mkdir(parents=True)
            env_adb.write_text("#!/bin/sh\n")
            env_adb.chmod(0o755)
            os.environ["ANDROID_HOME"] = str(env_sdk)

            with (
                mock.patch.object(run_coverage, "SUPPORT_ROOT", support_root),
                mock.patch.object(
                    run_coverage.shutil, "which", return_value="/usr/bin/adb"
                ),
            ):
                self.assertEqual(run_coverage.find_adb(), str(prebuilt_adb))

    def test_find_adb_checks_android_home_then_sdk_root_before_path(self):
        with tempfile.TemporaryDirectory() as tmpdir:
            repo_root = Path(tmpdir)
            support_root = repo_root / "frameworks" / "support"
            support_root.mkdir(parents=True)

            home_sdk = repo_root / "home_sdk"
            home_adb = home_sdk / "platform-tools" / "adb"
            home_adb.parent.mkdir(parents=True)
            home_adb.write_text("#!/bin/sh\n")
            home_adb.chmod(0o755)

            root_sdk = repo_root / "root_sdk"
            root_adb = root_sdk / "platform-tools" / "adb"
            root_adb.parent.mkdir(parents=True)
            root_adb.write_text("#!/bin/sh\n")
            root_adb.chmod(0o755)

            os.environ["ANDROID_HOME"] = str(home_sdk)
            os.environ["ANDROID_SDK_ROOT"] = str(root_sdk)
            with (
                mock.patch.object(run_coverage, "SUPPORT_ROOT", support_root),
                mock.patch.object(
                    run_coverage.shutil, "which", return_value="/usr/bin/adb"
                ),
            ):
                self.assertEqual(run_coverage.find_adb(), str(home_adb))

            os.environ.pop("ANDROID_HOME")
            with (
                mock.patch.object(run_coverage, "SUPPORT_ROOT", support_root),
                mock.patch.object(
                    run_coverage.shutil, "which", return_value="/usr/bin/adb"
                ),
            ):
                self.assertEqual(run_coverage.find_adb(), str(root_adb))

            os.environ.pop("ANDROID_SDK_ROOT")
            with (
                mock.patch.object(run_coverage, "SUPPORT_ROOT", support_root),
                mock.patch.object(
                    run_coverage.shutil, "which", return_value="/usr/bin/adb"
                ),
            ):
                self.assertEqual(run_coverage.find_adb(), "/usr/bin/adb")

    def test_detect_connected_device_headset(self):
        def fake_run(cmd, **_kwargs):
            if cmd[1:] == ["devices"]:
                return subprocess.CompletedProcess(
                    cmd, 0, stdout="List of devices attached\nAURA01\tdevice\n", stderr=""
                )
            if cmd[1:] == ["-s", "AURA01", "shell", "pm", "list", "features"]:
                return subprocess.CompletedProcess(
                    cmd,
                    0,
                    stdout="feature:android.software.xr.api.spatial\n",
                    stderr="",
                )
            raise AssertionError(f"Unexpected adb command: {cmd}")

        with (
            mock.patch.object(run_coverage, "find_adb", return_value="/usr/bin/adb"),
            mock.patch.object(subprocess, "run", side_effect=fake_run),
        ):
            serial, device_type = run_coverage.detect_connected_device()

        self.assertEqual((serial, device_type), ("AURA01", "headset"))

    def test_detect_connected_device_projected_api36_with_xr_projected_feature(self):
        def fake_run(cmd, **_kwargs):
            if cmd[1:] == ["devices"]:
                return subprocess.CompletedProcess(
                    cmd, 0, stdout="List of devices attached\nPHONE36\tdevice\n", stderr=""
                )
            if cmd[1:] == ["-s", "PHONE36", "shell", "pm", "list", "features"]:
                return subprocess.CompletedProcess(
                    cmd,
                    0,
                    stdout=(
                        "feature:android.hardware.bluetooth\n"
                        "feature:android.software.xr.api.openxr=1\n"
                        "feature:com.google.android.feature.XR_PROJECTED\n"
                    ),
                    stderr="",
                )
            if cmd[1:] == ["-s", "PHONE36", "shell", "getprop", "ro.build.version.sdk"]:
                return subprocess.CompletedProcess(cmd, 0, stdout="36\n", stderr="")
            if cmd[1:] == [
                "-s",
                "PHONE36",
                "shell",
                "dumpsys",
                "SurfaceFlinger",
                "--display-id",
            ]:
                return subprocess.CompletedProcess(
                    cmd,
                    0,
                    stdout=(
                        'Display 4630946706660803329 (HWC display 0): port=0 displayName=""\n'
                        'Display 9999999999999999999 (Virtual display): displayName="ProjectionDisplay"\n'
                    ),
                    stderr="",
                )
            raise AssertionError(f"Unexpected adb command: {cmd}")

        with (
            mock.patch.object(run_coverage, "find_adb", return_value="/usr/bin/adb"),
            mock.patch.object(subprocess, "run", side_effect=fake_run),
        ):
            serial, device_type = run_coverage.detect_connected_device()

        self.assertEqual((serial, device_type), ("PHONE36", "projected"))

    def test_detect_connected_device_projected_api36_paired_without_feature(self):
        def fake_run(cmd, **_kwargs):
            if cmd[1:] == ["devices"]:
                return subprocess.CompletedProcess(
                    cmd, 0, stdout="List of devices attached\nPHONE36\tdevice\n", stderr=""
                )
            if cmd[1:] == ["-s", "PHONE36", "shell", "pm", "list", "features"]:
                return subprocess.CompletedProcess(cmd, 0, stdout="", stderr="")
            if cmd[1:] == ["-s", "PHONE36", "shell", "getprop", "ro.build.version.sdk"]:
                return subprocess.CompletedProcess(cmd, 0, stdout="36\n", stderr="")
            if cmd[1:] == [
                "-s",
                "PHONE36",
                "shell",
                "dumpsys",
                "SurfaceFlinger",
                "--display-id",
            ]:
                return subprocess.CompletedProcess(
                    cmd,
                    0,
                    stdout='Display 12345 (Virtual): displayName="ProjectionDisplay"\n',
                    stderr="",
                )
            raise AssertionError(f"Unexpected adb command: {cmd}")

        with (
            mock.patch.object(run_coverage, "find_adb", return_value="/usr/bin/adb"),
            mock.patch.object(subprocess, "run", side_effect=fake_run),
        ):
            serial, device_type = run_coverage.detect_connected_device()

        self.assertEqual((serial, device_type), ("PHONE36", "projected"))

    def test_detect_connected_device_rejects_unpaired_api36_phone(self):
        def fake_run(cmd, **_kwargs):
            if cmd[1:] == ["devices"]:
                return subprocess.CompletedProcess(
                    cmd, 0, stdout="List of devices attached\nPHONE36\tdevice\n", stderr=""
                )
            if cmd[1:] == ["-s", "PHONE36", "shell", "pm", "list", "features"]:
                return subprocess.CompletedProcess(cmd, 0, stdout="", stderr="")
            if cmd[1:] == ["-s", "PHONE36", "shell", "getprop", "ro.build.version.sdk"]:
                return subprocess.CompletedProcess(cmd, 0, stdout="36\n", stderr="")
            if cmd[1:] == [
                "-s",
                "PHONE36",
                "shell",
                "dumpsys",
                "SurfaceFlinger",
                "--display-id",
            ]:
                return subprocess.CompletedProcess(
                    cmd,
                    0,
                    stdout='Display 0 (HWC display 0): port=0 displayName="Built-in Screen"\n',
                    stderr="",
                )
            raise AssertionError(f"Unexpected adb command: {cmd}")

        with (
            mock.patch.object(run_coverage, "find_adb", return_value="/usr/bin/adb"),
            mock.patch.object(subprocess, "run", side_effect=fake_run),
        ):
            with self.assertRaises(run_coverage.DeviceDetectionError) as ctx:
                run_coverage.detect_connected_device()

        self.assertIn("No compatible XR device found", str(ctx.exception))
        self.assertIn(
            "PHONE36 (API 36, non-XR, no paired Projected display)",
            str(ctx.exception),
        )

    def test_detect_connected_device_reports_xr_projected_requires_api36(self):
        def fake_run(cmd, **_kwargs):
            if cmd[1:] == ["devices"]:
                return subprocess.CompletedProcess(
                    cmd, 0, stdout="List of devices attached\nGLASS35\tdevice\n", stderr=""
                )
            if cmd[1:] == ["-s", "GLASS35", "shell", "pm", "list", "features"]:
                return subprocess.CompletedProcess(
                    cmd,
                    0,
                    stdout="feature:com.google.android.feature.XR_PROJECTED\n",
                    stderr="",
                )
            if cmd[1:] == ["-s", "GLASS35", "shell", "getprop", "ro.build.version.sdk"]:
                return subprocess.CompletedProcess(cmd, 0, stdout="35\n", stderr="")
            raise AssertionError(f"Unexpected adb command: {cmd}")

        with (
            mock.patch.object(run_coverage, "find_adb", return_value="/usr/bin/adb"),
            mock.patch.object(subprocess, "run", side_effect=fake_run),
        ):
            with self.assertRaises(run_coverage.DeviceDetectionError) as ctx:
                run_coverage.detect_connected_device()

        self.assertIn(
            "GLASS35 (API 35, XR_PROJECTED, requires API 36+)",
            str(ctx.exception),
        )

    def test_detect_connected_device_reports_xr_projected_missing_display(self):
        def fake_run(cmd, **_kwargs):
            if cmd[1:] == ["devices"]:
                return subprocess.CompletedProcess(
                    cmd, 0, stdout="List of devices attached\nPHONE36\tdevice\n", stderr=""
                )
            if cmd[1:] == ["-s", "PHONE36", "shell", "pm", "list", "features"]:
                return subprocess.CompletedProcess(
                    cmd,
                    0,
                    stdout="feature:com.google.android.feature.XR_PROJECTED\n",
                    stderr="",
                )
            if cmd[1:] == ["-s", "PHONE36", "shell", "getprop", "ro.build.version.sdk"]:
                return subprocess.CompletedProcess(cmd, 0, stdout="36\n", stderr="")
            if cmd[1:] == [
                "-s",
                "PHONE36",
                "shell",
                "dumpsys",
                "SurfaceFlinger",
                "--display-id",
            ]:
                return subprocess.CompletedProcess(cmd, 0, stdout="", stderr="")
            raise AssertionError(f"Unexpected adb command: {cmd}")

        with (
            mock.patch.object(run_coverage, "find_adb", return_value="/usr/bin/adb"),
            mock.patch.object(subprocess, "run", side_effect=fake_run),
        ):
            with self.assertRaises(run_coverage.DeviceDetectionError) as ctx:
                run_coverage.detect_connected_device()

        self.assertIn(
            "PHONE36 (API 36, XR_PROJECTED, no paired Projected display)",
            str(ctx.exception),
        )

    def test_detect_connected_device_headset_exact_xr_feature_with_version(self):
        def fake_run(cmd, **_kwargs):
            if cmd[1:] == ["devices"]:
                return subprocess.CompletedProcess(
                    cmd, 0, stdout="List of devices attached\nAURA01\tdevice\n", stderr=""
                )
            if cmd[1:] == ["-s", "AURA01", "shell", "pm", "list", "features"]:
                return subprocess.CompletedProcess(
                    cmd,
                    0,
                    stdout="feature:com.google.android.feature.XR=1\n",
                    stderr="",
                )
            raise AssertionError(f"Unexpected adb command: {cmd}")

        with (
            mock.patch.object(run_coverage, "find_adb", return_value="/usr/bin/adb"),
            mock.patch.object(subprocess, "run", side_effect=fake_run),
        ):
            serial, device_type = run_coverage.detect_connected_device()

        self.assertEqual((serial, device_type), ("AURA01", "headset"))

    def test_detect_connected_device_skips_unready_device_when_xr_device_ready(self):
        def fake_run(cmd, **_kwargs):
            if cmd[1:] == ["devices"]:
                return subprocess.CompletedProcess(
                    cmd,
                    0,
                    stdout="List of devices attached\nBOOTING\tdevice\nAURA01\tdevice\n",
                    stderr="",
                )
            if cmd[1:] == ["-s", "BOOTING", "shell", "pm", "list", "features"]:
                return subprocess.CompletedProcess(
                    cmd, 1, stdout="", stderr="Can't find service: package\n"
                )
            if cmd[1:] == ["-s", "AURA01", "shell", "pm", "list", "features"]:
                return subprocess.CompletedProcess(
                    cmd,
                    0,
                    stdout="feature:android.software.xr.api.spatial=5\n",
                    stderr="",
                )
            raise AssertionError(f"Unexpected adb command: {cmd}")

        with (
            mock.patch.object(run_coverage, "find_adb", return_value="/usr/bin/adb"),
            mock.patch.object(subprocess, "run", side_effect=fake_run),
        ):
            serial, device_type = run_coverage.detect_connected_device()

        self.assertEqual((serial, device_type), ("AURA01", "headset"))

    def test_detect_connected_device_fails_gracefully_for_unsupported_device_only(self):
        def fake_run(cmd, **_kwargs):
            if cmd[1:] == ["devices"]:
                return subprocess.CompletedProcess(
                    cmd, 0, stdout="List of devices attached\nOLDPHONE\tdevice\n", stderr=""
                )
            if cmd[1:] == ["-s", "OLDPHONE", "shell", "pm", "list", "features"]:
                return subprocess.CompletedProcess(cmd, 0, stdout="", stderr="")
            if cmd[1:] == ["-s", "OLDPHONE", "shell", "getprop", "ro.build.version.sdk"]:
                return subprocess.CompletedProcess(cmd, 0, stdout="34\n", stderr="")
            raise AssertionError(f"Unexpected adb command: {cmd}")

        with (
            mock.patch.object(run_coverage, "find_adb", return_value="/usr/bin/adb"),
            mock.patch.object(subprocess, "run", side_effect=fake_run),
        ):
            with self.assertRaises(run_coverage.DeviceDetectionError) as ctx:
                run_coverage.detect_connected_device()

        self.assertIn("No compatible XR device found", str(ctx.exception))
        self.assertIn("OLDPHONE (API 34, non-XR)", str(ctx.exception))

    def test_detect_connected_device_fails_gracefully_on_adb_timeout(self):
        with (
            mock.patch.object(run_coverage, "find_adb", return_value="/usr/bin/adb"),
            mock.patch.object(
                subprocess,
                "run",
                side_effect=subprocess.TimeoutExpired(cmd=["adb", "devices"], timeout=15),
            ),
        ):
            with self.assertRaises(run_coverage.DeviceDetectionError) as ctx:
                run_coverage.detect_connected_device()

        self.assertIn("Failed to run", str(ctx.exception))

    def test_detect_connected_device_fails_when_android_serial_not_online(self):
        os.environ["ANDROID_SERIAL"] = "MISSING01"

        def fake_run(cmd, **_kwargs):
            return subprocess.CompletedProcess(
                cmd,
                0,
                stdout="List of devices attached\nAURA01\tdevice\n",
                stderr="",
            )

        with (
            mock.patch.object(run_coverage, "find_adb", return_value="/usr/bin/adb"),
            mock.patch.object(subprocess, "run", side_effect=fake_run),
        ):
            with self.assertRaises(run_coverage.DeviceDetectionError) as ctx:
                run_coverage.detect_connected_device()

        self.assertIn("ANDROID_SERIAL=MISSING01", str(ctx.exception))
        self.assertIn("online: AURA01", str(ctx.exception))

    def test_main_report_only_and_ci_never_call_device_detection(self):
        mock_result = subprocess.CompletedProcess(args=[], returncode=0)
        for argv in (
            ["--report-only", "--scope", "integration"],
            ["--ci", "--scope", "combined"],
            ["--ci", "--scope", "all"],
        ):
            with self.subTest(argv=argv):
                with (
                    mock.patch.object(
                        run_coverage,
                        "detect_connected_device",
                        side_effect=AssertionError("Should not detect device"),
                    ) as mock_detect,
                    mock.patch.object(
                        subprocess, "run", autospec=True, return_value=mock_result
                    ) as mock_run,
                ):
                    exit_code = run_coverage.main(argv)

                self.assertEqual(exit_code, 0)
                mock_detect.assert_not_called()
                mock_run.assert_called_once()

    def test_detect_connected_device_ignores_unrelated_api36_phone_when_one_xr_device(self):
        def fake_run(cmd, **_kwargs):
            if cmd[1:] == ["devices"]:
                return subprocess.CompletedProcess(
                    cmd,
                    0,
                    stdout="List of devices attached\nPHONE36\tdevice\nAURA01\tdevice\n",
                    stderr="",
                )
            if cmd[1:] == ["-s", "PHONE36", "shell", "pm", "list", "features"]:
                return subprocess.CompletedProcess(cmd, 0, stdout="", stderr="")
            if cmd[1:] == ["-s", "PHONE36", "shell", "getprop", "ro.build.version.sdk"]:
                return subprocess.CompletedProcess(cmd, 0, stdout="36\n", stderr="")
            if cmd[1:] == [
                "-s",
                "PHONE36",
                "shell",
                "dumpsys",
                "SurfaceFlinger",
                "--display-id",
            ]:
                return subprocess.CompletedProcess(
                    cmd,
                    0,
                    stdout='Display 0 (HWC display 0): displayName="Built-in Screen"\n',
                    stderr="",
                )
            if cmd[1:] == ["-s", "AURA01", "shell", "pm", "list", "features"]:
                return subprocess.CompletedProcess(
                    cmd, 0, stdout="feature:com.google.android.feature.XR\n", stderr=""
                )
            raise AssertionError(f"Unexpected adb command: {cmd}")

        with (
            mock.patch.object(run_coverage, "find_adb", return_value="/usr/bin/adb"),
            mock.patch.object(subprocess, "run", side_effect=fake_run),
        ):
            serial, device_type = run_coverage.detect_connected_device()

        self.assertEqual((serial, device_type), ("AURA01", "headset"))

    def test_detect_connected_device_multiple_compatible_requires_android_serial(self):
        def fake_run(cmd, **_kwargs):
            if cmd[1:] == ["devices"]:
                return subprocess.CompletedProcess(
                    cmd,
                    0,
                    stdout="List of devices attached\nAURA01\tdevice\nPHONE36\tdevice\n",
                    stderr="",
                )
            if cmd[1:] == ["-s", "AURA01", "shell", "pm", "list", "features"]:
                return subprocess.CompletedProcess(
                    cmd, 0, stdout="feature:android.software.xr.api.openxr\n", stderr=""
                )
            if cmd[1:] == ["-s", "PHONE36", "shell", "pm", "list", "features"]:
                return subprocess.CompletedProcess(cmd, 0, stdout="", stderr="")
            if cmd[1:] == ["-s", "PHONE36", "shell", "getprop", "ro.build.version.sdk"]:
                return subprocess.CompletedProcess(cmd, 0, stdout="36\n", stderr="")
            if cmd[1:] == [
                "-s",
                "PHONE36",
                "shell",
                "dumpsys",
                "SurfaceFlinger",
                "--display-id",
            ]:
                return subprocess.CompletedProcess(
                    cmd,
                    0,
                    stdout='Display 42 (Virtual): displayName="ProjectionDisplay"\n',
                    stderr="",
                )
            raise AssertionError(f"Unexpected adb command: {cmd}")

        with (
            mock.patch.object(run_coverage, "find_adb", return_value="/usr/bin/adb"),
            mock.patch.object(subprocess, "run", side_effect=fake_run),
        ):
            with self.assertRaises(run_coverage.DeviceDetectionError) as ctx:
                run_coverage.detect_connected_device()

        self.assertIn("ANDROID_SERIAL", str(ctx.exception))
        self.assertIn("AURA01 (headset)", str(ctx.exception))
        self.assertIn("PHONE36 (projected)", str(ctx.exception))

    def test_detect_connected_device_honors_android_serial(self):
        os.environ["ANDROID_SERIAL"] = "AURA01"

        def fake_run(cmd, **_kwargs):
            if cmd[1:] == ["devices"]:
                return subprocess.CompletedProcess(
                    cmd,
                    0,
                    stdout="List of devices attached\nAURA01\tdevice\nPHONE36\tdevice\n",
                    stderr="",
                )
            if cmd[1:] == ["-s", "AURA01", "shell", "pm", "list", "features"]:
                return subprocess.CompletedProcess(
                    cmd, 0, stdout="feature:android.software.xr.api.spatial\n", stderr=""
                )
            raise AssertionError(f"Unexpected adb command: {cmd}")

        with (
            mock.patch.object(run_coverage, "find_adb", return_value="/usr/bin/adb"),
            mock.patch.object(subprocess, "run", side_effect=fake_run),
        ):
            serial, device_type = run_coverage.detect_connected_device()

        self.assertEqual((serial, device_type), ("AURA01", "headset"))

    def test_detect_connected_device_fails_gracefully_without_online_devices(self):
        def fake_run(cmd, **_kwargs):
            return subprocess.CompletedProcess(
                cmd,
                0,
                stdout="List of devices attached\nAURA01\tunauthorized\n",
                stderr="",
            )

        with (
            mock.patch.object(run_coverage, "find_adb", return_value="/usr/bin/adb"),
            mock.patch.object(subprocess, "run", side_effect=fake_run),
        ):
            with self.assertRaises(run_coverage.DeviceDetectionError) as ctx:
                run_coverage.detect_connected_device()

        self.assertIn("No online adb device", str(ctx.exception))
        self.assertIn("AURA01 (unauthorized)", str(ctx.exception))

    def test_detect_connected_device_fails_gracefully_when_adb_missing(self):
        with mock.patch.object(run_coverage, "find_adb", return_value=None):
            with self.assertRaises(run_coverage.DeviceDetectionError) as ctx:
                run_coverage.detect_connected_device()

        self.assertIn("adb not found", str(ctx.exception))

    def test_main_fails_gracefully_when_integration_device_missing(self):
        stderr_buf = io.StringIO()
        with (
            mock.patch.object(
                run_coverage,
                "detect_connected_device",
                side_effect=run_coverage.DeviceDetectionError("No online adb device"),
            ),
            mock.patch.object(subprocess, "run", autospec=True) as mock_run,
            mock.patch.object(run_coverage.sys, "stderr", stderr_buf),
        ):
            exit_code = run_coverage.main(["--scope", "integration"])

        self.assertEqual(exit_code, 1)
        mock_run.assert_not_called()
        self.assertIn("No online adb device", stderr_buf.getvalue())

    def test_main_sets_android_serial_for_connected_integration_run(self):
        mock_result = subprocess.CompletedProcess(args=[], returncode=0)
        stderr_buf = io.StringIO()
        with (
            mock.patch.object(
                run_coverage,
                "detect_connected_device",
                return_value=("AURA01", "headset"),
            ),
            mock.patch.object(
                subprocess, "run", autospec=True, return_value=mock_result
            ) as mock_run,
            mock.patch.object(run_coverage.sys, "stderr", stderr_buf),
        ):
            exit_code = run_coverage.main(["--scope", "all"])

        self.assertEqual(exit_code, 0)
        call_args, call_kwargs = mock_run.call_args
        self.assertEqual(
            call_args[0],
            [
                "./gradlew",
                "--init-script",
                str(run_coverage.INIT_SCRIPT),
                "--no-configure-on-demand",
                ":runXrUnitTestsWithCoverage",
                ":runXrHeadsetIntegrationTestsWithCoverage",
                ":createXrCoverageReport",
            ],
        )
        self.assertEqual(call_kwargs["env"]["ANDROID_SERIAL"], "AURA01")
        self.assertEqual(call_kwargs["env"]["ANDROIDX_PROJECTS"], "XR")

    def test_invalid_scope_fails_fast(self):
        with self.assertRaises(SystemExit) as ctx:
            run_coverage.parse_args(["--report-only", "--scope", "bogus"])

        self.assertEqual(ctx.exception.code, 2)

    def test_unrecognized_prefix_flag_is_forwarded_not_abbreviated(self):
        args, extra = run_coverage.parse_args(["--c"])

        cmd = run_coverage.build_command(args, extra)

        self.assertFalse(args.ci)
        self.assertEqual(
            cmd,
            [
                "./gradlew",
                "--init-script",
                str(run_coverage.INIT_SCRIPT),
                ":runXrUnitTestsWithCoverage",
                "--c",
            ],
        )

    def test_conflicting_mode_flags_fail_fast(self):
        conflicting_pairs = (
            ["--ci", "--report-only"],
            ["--with-apks", "--report-only"],
            ["--ci", "--with-apks"],
        )

        for pair in conflicting_pairs:
            with self.subTest(pair=pair):
                with self.assertRaises(SystemExit) as ctx:
                    run_coverage.parse_args(pair)

                self.assertEqual(ctx.exception.code, 2)

    def test_invalid_exec_dir_fails_fast(self):
        bad_arg_lists = (
            ["--exec-dir", ""],
            ["--exec-dir", "   "],
            ["--exec-dir", "/nonexistent/xr/coverage/dir"],
            ["--exec-dir", "--report-only"],
            ["--exec-dir"],
        )

        for bad_args in bad_arg_lists:
            with self.subTest(bad_args=bad_args):
                with self.assertRaises(SystemExit) as ctx:
                    run_coverage.parse_args(bad_args)

                self.assertEqual(ctx.exception.code, 2)

    def test_main_sets_androidx_projects_cwd_and_propagates_exit_code(self):
        mock_result = subprocess.CompletedProcess(args=[], returncode=7)
        with mock.patch.object(
            subprocess, "run", autospec=True, return_value=mock_result
        ) as mock_run:
            exit_code = run_coverage.main(["--offline"])

            self.assertEqual(exit_code, 7)
            mock_run.assert_called_once()
            call_args, call_kwargs = mock_run.call_args
            self.assertEqual(
                call_args[0],
                [
                    "./gradlew",
                    "--init-script",
                    str(run_coverage.INIT_SCRIPT),
                    ":runXrUnitTestsWithCoverage",
                    "--offline",
                ],
            )
            self.assertEqual(call_kwargs["cwd"], run_coverage.SUPPORT_ROOT)
            self.assertEqual(call_kwargs["env"]["ANDROIDX_PROJECTS"], "XR")
            self.assertFalse(call_kwargs["check"])


if __name__ == "__main__":
    unittest.main()
