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

import io
import subprocess
import unittest
from unittest import mock

import requiretestedinternally

MODULES = ("compose/ui", "compose/foundation", "compose/animation")
UI_SOURCE = "compose/ui/ui/src/commonMain/kotlin/androidx/compose/ui/Foo.kt"
NO_TAG_MESSAGE = "Fix layout bug\n\nTest: ./gradlew :compose:ui:ui:test"
SHA = "0123abcd"
_NO_SHA = object()


class RequireTestedInternallyTests(unittest.TestCase):

    def _run(self, commit_msg, files, modules=MODULES, touched=_NO_SHA):
        """Runs the hook and returns its exit code and what it printed.

        Passing touched also passes --sha. touched is what the fake git
        reports as the paths of the commit, or None for a git failure. The
        fake git is kept in self.fake_git.
        """
        argv = ["--module", *modules, f"--commit={commit_msg}"]
        if touched is not _NO_SHA:
            argv.append(f"--sha={SHA}")
        argv += ["--", *files]
        stdout = io.StringIO()
        with mock.patch("sys.stdout", stdout), mock.patch(
            "sys.stderr", io.StringIO()
        ), mock.patch.object(
            requiretestedinternally,
            "get_touched_paths",
            return_value=None if touched is _NO_SHA else touched,
        ) as self.fake_git:
            with self.assertRaises(SystemExit) as cm:
                requiretestedinternally.main(argv)
        if touched is _NO_SHA:
            self.fake_git.assert_not_called()
        return cm.exception.code, stdout.getvalue()

    def test_get_touched_paths_runs_git_diff(self):
        done = subprocess.CompletedProcess(
            [], 0, stdout="a/Deleted.kt\0a/Old.kt\0b/New.kt\0"
        )
        with mock.patch("subprocess.run", return_value=done) as run:
            self.assertEqual(
                requiretestedinternally.get_touched_paths(SHA),
                ["a/Deleted.kt", "a/Old.kt", "b/New.kt"],
            )
        run.assert_called_once_with(
            [
                "git", "diff", "--no-ext-diff", "--no-renames", "--name-only",
                "-z", "--end-of-options", f"{SHA}^-", "--",
            ],
            capture_output=True,
            text=True,
            errors="replace",
            check=True,
        )

    def test_get_touched_paths_returns_none_when_git_fails(self):
        for error in (
            subprocess.CalledProcessError(128, "git"),
            FileNotFoundError("git"),
        ):
            with self.subTest(error=error):
                with mock.patch("subprocess.run", side_effect=error):
                    self.assertIsNone(
                        requiretestedinternally.get_touched_paths(SHA)
                    )

    def test_get_touched_paths_does_not_run_git_on_option_like_sha(self):
        for sha in (None, "", "-p", "--output=evil"):
            with self.subTest(sha=sha):
                with mock.patch("subprocess.run") as run:
                    self.assertIsNone(
                        requiretestedinternally.get_touched_paths(sha)
                    )
                run.assert_not_called()

    def test_delete_only_commit_without_tag_fails(self):
        code, output = self._run(NO_TAG_MESSAGE, [], touched=[UI_SOURCE])
        self.assertEqual(code, 1)
        self.assertIn("Tested-internally is required", output)
        self.fake_git.assert_called_once_with(SHA)

    def test_file_moved_out_of_production_without_tag_fails(self):
        new_path = "compose/ui/ui/src/androidUnitTest/kotlin/androidx/compose/ui/Foo.kt"
        code, output = self._run(
            NO_TAG_MESSAGE, [new_path], touched=[UI_SOURCE, new_path]
        )
        self.assertEqual(code, 1)
        self.assertIn("Tested-internally is required", output)

    def test_deleted_file_outside_tracked_modules_passes(self):
        code, output = self._run(
            NO_TAG_MESSAGE,
            [],
            touched=["compose/runtime/runtime/src/commonMain/kotlin/A.kt"],
        )
        self.assertEqual(code, 0)
        self.assertEqual(output, "")

    def test_git_is_not_asked_when_file_list_has_tracked_file(self):
        code, _ = self._run(NO_TAG_MESSAGE, [UI_SOURCE], touched=[])
        self.assertEqual(code, 1)
        self.fake_git.assert_not_called()

    def test_git_failure_leaves_only_the_file_list(self):
        code, output = self._run(NO_TAG_MESSAGE, [], touched=None)
        self.assertEqual(code, 0)
        self.assertEqual(output, "")
        self.fake_git.assert_called_once_with(SHA)

    def test_missing_tag_message(self):
        code, output = self._run(NO_TAG_MESSAGE, [UI_SOURCE])
        self.assertEqual(code, 1)
        text = " ".join(output.split())
        self.assertIn("Tested-internally is required", text)
        self.assertIn("compose/ui, compose/foundation, compose/animation", text)
        self.assertIn("Changes to these modules are high risk", text)
        self.assertIn("they must be tested internally", text)
        self.assertIn("tested internally (not in AndroidX)", text)
        self.assertIn("Tested-internally: <YYYY-MM-DD>", text)
        self.assertIn("Tested-internally: N/A - comment-only change", text)
        self.assertIn("Tested-internally: N/A - revert", text)
        self.assertIn("Tested-internally: not tested yet", text)

    def test_each_module_requires_tag(self):
        for path in (
            "compose/ui/ui/src/commonMain/kotlin/androidx/compose/ui/Modifier.kt",
            "compose/foundation/foundation/src/commonMain/kotlin/androidx/compose/foundation/Clickable.kt",
            "compose/animation/animation-core/src/commonMain/kotlin/androidx/compose/animation/core/Transition.kt",
        ):
            with self.subTest(path=path):
                code, output = self._run(NO_TAG_MESSAGE, [path])
                self.assertEqual(code, 1)
                self.assertIn("Tested-internally is required", output)

    def test_ui_test_and_lint_modules_require_tag(self):
        for path in (
            "compose/ui/ui-test/src/commonMain/kotlin/androidx/compose/ui/test/KeyInput.kt",
            "compose/foundation/foundation-lint/src/main/java/androidx/compose/foundation/lint/Detector.kt",
        ):
            with self.subTest(path=path):
                code, output = self._run(NO_TAG_MESSAGE, [path])
                self.assertEqual(code, 1)
                self.assertIn("Tested-internally is required", output)

    def test_java_source_without_tag_fails(self):
        code, output = self._run(
            NO_TAG_MESSAGE,
            ["compose/ui/ui-android-stubs/src/main/java/android/view/RenderNode.java"],
        )
        self.assertEqual(code, 1)
        self.assertIn("Tested-internally is required", output)

    def test_any_value_passes(self):
        for value in (
            "2026-12-17",
            "2026-12-17 - global presubmit",
            "N/A - KDoc only",
            "no behavior change, comment only",
            "not tested yet",
            "Not tested yet, external contributor",
            "N/A",
            "none",
        ):
            with self.subTest(value=value):
                code, output = self._run(
                    f"Fix scroll\n\nTest: ./gradlew test\nTested-internally: {value}",
                    [UI_SOURCE],
                )
                self.assertEqual(code, 0)
                self.assertEqual(output, "")

    def test_empty_value_fails(self):
        for bad in ("Tested-internally:", "Tested-internally:   "):
            with self.subTest(bad=bad):
                code, output = self._run(
                    f"Fix bug\n\n{bad}\nChange-Id: I1234567890", [UI_SOURCE]
                )
                self.assertEqual(code, 1)
                self.assertIn("Tested-internally is required", output)

    def test_non_colon_separators_fail(self):
        for bad in (
            "Tested-internally=2026-12-17",
            "Tested-internally; 2026-12-17",
        ):
            with self.subTest(bad=bad):
                code, output = self._run(f"Fix bug\n\n{bad}", [UI_SOURCE])
                self.assertEqual(code, 1)
                self.assertIn("Tested-internally is required", output)

    def test_tag_key_matches_in_any_casing(self):
        for line in (
            "Tested-internally: 2026-12-17",
            "tested-internally: 2026-12-17",
            "Tested-Internally: 2026-12-17",
            "TESTED-INTERNALLY: 2026-12-17",
            "Tested-internally:2026-12-17",
        ):
            with self.subTest(line=line):
                code, output = self._run(f"Fix modifier\n\n{line}", [UI_SOURCE])
                self.assertEqual(code, 0)
                self.assertEqual(output, "")

    def test_other_tag_names_fail(self):
        for bad in (
            "Test: 2026-12-17",
            "Tested: 2026-12-17",
            "Tested internally: 2026-12-17",
            "Not-Tested-internally: 2026-12-17",
            "  Tested-internally: 2026-12-17",
            "Te\u017fted-internally: 2026-12-17",
            "Tested-\u0130nternally: 2026-12-17",
            "Tested-\u0131nternally: 2026-12-17",
        ):
            with self.subTest(bad=bad):
                code, output = self._run(f"Fix modifier\n\n{bad}", [UI_SOURCE])
                self.assertEqual(code, 1)
                self.assertIn("Tested-internally is required", output)

    def test_every_main_source_set_requires_tag(self):
        for source_set in (
            "main",
            "commonMain",
            "androidMain",
            "jvmAndAndroidMain",
            "commonStubsMain",
            "linuxx64StubsMain",
            "someNewTargetMain",
        ):
            with self.subTest(source_set=source_set):
                code, output = self._run(
                    NO_TAG_MESSAGE,
                    [f"compose/ui/ui/src/{source_set}/kotlin/androidx/compose/ui/Foo.kt"],
                )
                self.assertEqual(code, 1)
                self.assertIn("Tested-internally is required", output)

    def test_test_source_sets_excluded(self):
        for source_set in (
            "test",
            "androidTest",
            "commonTest",
            "androidHostTest",
            "androidDeviceTest",
            "androidUnitTest",
            "mainTest",
            "Main",
        ):
            with self.subTest(source_set=source_set):
                code, output = self._run(
                    NO_TAG_MESSAGE,
                    [f"compose/ui/ui/src/{source_set}/kotlin/androidx/compose/ui/Foo.kt"],
                )
                self.assertEqual(code, 0)
                self.assertEqual(output, "")

    def test_samples_demos_benchmarks_and_resources_excluded(self):
        for path in (
            "compose/foundation/foundation/samples/src/main/java/androidx/compose/foundation/samples/ClickableSamples.kt",
            "compose/foundation/foundation/integration-tests/foundation-demos/src/main/java/androidx/compose/foundation/demos/FoundationDemos.kt",
            "compose/animation/animation-benchmark/macrobenchmark/src/main/java/androidx/compose/animation/macrobenchmark/Bench.kt",
            "compose/ui/ui/src/androidMain/res/values-af/strings.xml",
            "compose/ui/ui/src/commonMain/kotlin/androidx/compose/ui/compose-ui-documentation.md",
            "compose/ui/ui/src/commonMain/kotlin/androidx/compose/ui/Script.kts",
            "compose/ui/ui/src/commonMain/kotlin/androidx/compose/ui/Foo.kt.bak",
            "compose/ui/ui/src/commonMain/kotlin/androidx/compose/ui/Fooxkt",
        ):
            with self.subTest(path=path):
                code, output = self._run(NO_TAG_MESSAGE, [path])
                self.assertEqual(code, 0)
                self.assertEqual(output, "")

    def test_other_module_without_tag_passes(self):
        for path in (
            "compose/runtime/runtime/src/commonMain/kotlin/androidx/compose/runtime/Composer.kt",
            "wear/compose/ui/ui/src/commonMain/kotlin/androidx/wear/compose/ui/Foo.kt",
        ):
            with self.subTest(path=path):
                code, output = self._run(NO_TAG_MESSAGE, [path])
                self.assertEqual(code, 0)
                self.assertEqual(output, "")

    def test_modules_are_cleaned_before_use(self):
        code, output = self._run(
            NO_TAG_MESSAGE,
            [UI_SOURCE],
            modules=("/compose/ui/", "compose/ui", "", "compose/animation"),
        )
        self.assertEqual(code, 1)
        self.assertIn("\n  compose/ui, compose/animation\n", output)

    def test_no_usable_module_is_a_usage_error(self):
        for modules in (("",), ("/",), ("", "//")):
            with self.subTest(modules=modules):
                code, output = self._run(
                    NO_TAG_MESSAGE, [UI_SOURCE], modules=modules
                )
                self.assertEqual(code, 2)
                self.assertEqual(output, "")

    def test_file_name_that_looks_like_an_option_is_a_file(self):
        code, output = self._run(
            NO_TAG_MESSAGE, ["--sha=--output=evil", "-h", "--", UI_SOURCE]
        )
        self.assertEqual(code, 1)
        self.assertIn("Tested-internally is required", output)

    def test_commit_message_that_starts_with_a_dash(self):
        for subject in ("-f", "--sha=evil", "--commit=x y", "- Fix layout bug"):
            with self.subTest(subject=subject):
                code, output = self._run(subject, [UI_SOURCE])
                self.assertEqual(code, 1)
                self.assertIn("Tested-internally is required", output)
                code, output = self._run(
                    f"{subject}\n\nTested-internally: 2026-12-17", [UI_SOURCE]
                )
                self.assertEqual(code, 0)
                self.assertEqual(output, "")

    def test_option_abbreviations_are_rejected(self):
        with mock.patch("sys.stderr", io.StringIO()):
            with self.assertRaises(SystemExit) as cm:
                requiretestedinternally.main(
                    ["--module", *MODULES, "--commit=Fix", "--s=evil", "--"]
                )
        self.assertEqual(cm.exception.code, 2)

    def test_reverts_and_relands_need_the_line(self):
        this_reverts = "\n\nThis reverts commit abcdef1234."
        for subject in (
            'Revert "Fix layout bug"',
            'Revert^2 "Fix layout bug"',
            'Revert^3 "Fix layout bug"',
            'Reapply "Fix layout bug"',
            'Revert "Revert "Fix layout bug""',
        ):
            with self.subTest(subject=subject):
                code, output = self._run(subject + this_reverts, [UI_SOURCE])
                self.assertEqual(code, 1)
                self.assertIn("Tested-internally is required", output)
                code, output = self._run(
                    f"{subject}{this_reverts}\n\nTested-internally: N/A",
                    [UI_SOURCE],
                )
                self.assertEqual(code, 0)
                self.assertEqual(output, "")


if __name__ == "__main__":
    unittest.main()
