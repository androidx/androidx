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

    def test_with_apks_mode_with_combined_scope(self):
        args, extra = run_coverage.parse_args(
            ["--with-apks", "--scope", "combined", "--offline"]
        )

        cmd = run_coverage.build_command(args, extra)

        self.assertEqual(
            cmd,
            [
                "./gradlew",
                "--init-script",
                str(run_coverage.INIT_SCRIPT),
                ":runXrUnitTestsWithCoverage",
                ":createXrCoverageReport",
                "zipTestConfigsWithApks",
                "--offline",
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

    def test_integration_scope_without_report_only_fails_fast(self):
        for bad_args in (
            ["--scope", "integration"],
            ["--with-apks", "--scope", "integration"],
            ["--ci", "--scope", "integration"],
        ):
            with self.subTest(bad_args=bad_args):
                with self.assertRaises(SystemExit) as ctx:
                    run_coverage.parse_args(bad_args)

                self.assertEqual(ctx.exception.code, 2)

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
