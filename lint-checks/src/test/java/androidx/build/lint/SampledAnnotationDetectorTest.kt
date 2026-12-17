/*
 * Copyright 2019 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

@file:Suppress("KDocUnresolvedReference", "UnstableApiUsage")

package androidx.build.lint

import com.android.tools.lint.checks.infrastructure.LintDetectorTest
import com.android.tools.lint.checks.infrastructure.ProjectDescription
import com.android.tools.lint.checks.infrastructure.TestFile
import com.android.tools.lint.checks.infrastructure.TestMode
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

/**
 * Test for [SampledAnnotationDetector]
 *
 * This tests the following module setup:
 *
 * Module 'foo', which lives in foo Module 'foo:samples', which lives in foo/samples, and depends on
 * 'foo'
 */
@RunWith(JUnit4::class)
class SampledAnnotationDetectorTest : LintDetectorTest() {

    override fun getDetector() = SampledAnnotationDetector()

    override fun getIssues() =
        mutableListOf(
            SampledAnnotationDetector.OBSOLETE_SAMPLED_ANNOTATION,
            SampledAnnotationDetector.UNRESOLVED_SAMPLE_LINK,
            SampledAnnotationDetector.MULTIPLE_FUNCTIONS_FOUND,
            SampledAnnotationDetector.INVALID_SAMPLES_LOCATION,
            SampledAnnotationDetector.EXPECT_ACTUAL_SAMPLE,
            SampledAnnotationDetector.MISSING_SAMPLE_PREVIEW,
            SampledAnnotationDetector.INVALID_PREVIEW_SAMPLE,
            SampledAnnotationDetector.REDUNDANT_UNPREVIEWABLE_SAMPLE,
            SampledAnnotationDetector.MISSING_PREVIEW_DEVICE,
        )

    private val fooModuleName = "foo"
    private val sampleModuleName = "samples"

    private val barFilePath = "src/foo/Bar.kt"
    private val sampleFilePath = "samples/src/foo/samples/test.kt"

    private val sampledStub =
        compiled(
            "libs/sampled.jar",
            kotlin(
                    """
            package androidx.annotation

            @Target(AnnotationTarget.FUNCTION)
            @Retention(AnnotationRetention.SOURCE)
            annotation class Sampled
        """
                )
                .to("androidx/annotation/Sampled.kt"),
            0x9dd4162c,
            """
        META-INF/main.kotlin_module:
        H4sIAAAAAAAAAGNgYGBmYGBgBGJWKM3AJcrFnZafr1ecmFuQk1osxBaSWlzi
        XaLEoMUAAClM+YMvAAAA
        """,
            """
        androidx/annotation/Sampled.class:
        H4sIAAAAAAAAAIVSyU4CQRB9NYggbriDuGv0Jki8cXLBSKJiEL1wapmOGWlm
        CNOg3rj5Tx4M8ehHGatdgMNE+1D9qvq96qrqfv94eQWwj01CSrh203Psx7Rw
        XU8L7Xhu+krUG0raERAhfi/aIq2Ee5cu3t7Lqo4gRFjtRwd0Bz0YQZiweFbz
        tHLcQUpZNO+kzhEmhFLeg7S/Az5hK4DdT9jTRU+uL47KheIFYTlAUZJaugYx
        NdwWqiUJO39mHlQMXxWvS0d5wtpZYIOD3O1/KJeecqpPOVNmILHX0UbweV7J
        OmcqPzWkqew8Xz4tHhOmfps5l1rYQgs+tOrtED8oGcNzpxqHHh3jZRjZe4Rk
        txONWQkrZsVT0bdnK9HtZK0MHXY7hpA1Rf7xEfgKEGI/3m5NG8drNavyxFE8
        4GSpxS3X5Y3jO7dK9mfrb3N6DLF4GGZZWP+ya9jgvYow+I8hWgFJjCCGUfbG
        JMYxgclvGGc4ZeAXZxozmGXVXAWhAuYLWGCLhDHJAhaRYpaPJSxXYPlY8bH6
        CeBn7eLsAgAA
        """,
        )

    private val emptySampleFile =
        kotlin(
            """
            package foo.samples
        """
        )

    private val unannotatedSampleFile =
        kotlin(
            """
            package foo.samples

            fun sampleBar() {}
        """
        )

    private val multipleMatchingSampleFile =
        kotlin(
            """
            package foo.samples

            import androidx.annotation.Sampled

            @Sampled
            fun sampleBar() {}

            @Sampled
            fun sampleBar(param: Boolean = false) {}
        """
        )

    private val correctlyAnnotatedSampleFile =
        kotlin(
            """
            package foo.samples

            import androidx.annotation.Sampled

            @Sampled
            fun sampleBar() {}
        """
        )

    private fun checkKotlin(
        fooFile: TestFile,
        sampleFile: TestFile,
        expectedText: String? = null,
        requiresPartialAnalysis: Boolean = true,
    ) {
        val projectDescriptions = mutableListOf<ProjectDescription>()
        val fooProject =
            ProjectDescription().apply {
                name = fooModuleName
                type = ProjectDescription.Type.LIBRARY
                addFile(fooFile)
            }
        projectDescriptions += fooProject

        val sampleProject =
            ProjectDescription().apply {
                name = sampleModuleName
                type = ProjectDescription.Type.LIBRARY
                under = fooProject
                files = arrayOf(sampleFile, sampledStub)
                dependsOn(fooProject)
            }
        projectDescriptions += sampleProject

        lint().run {
            projects(*projectDescriptions.toTypedArray())
            if (requiresPartialAnalysis) {
                // The lint check will only work in partial analysis, so we expect non-partial
                // test modes to have no errors. This has to be called before run().
                expectIdenticalTestModeOutput(false)
            }
            run().run {
                if (expectedText == null) {
                    expectClean()
                } else {
                    if (requiresPartialAnalysis) {
                        // expectClean doesn't accept a testMode param
                        expect("No warnings.", testMode = TestMode.DEFAULT)
                        expect(expectedText, testMode = TestMode.PARTIAL)
                    } else {
                        expect(expectedText)
                    }
                }
            }
        }
    }

    @Test
    fun unresolvedSampleLink_Function() {
        val fooFile =
            kotlin(
                """
            package foo

            class Bar {
              /**
               * @sample foo.samples.sampleBar
               */
              fun bar() {}
            }
        """
            )

        val sampleFile = emptySampleFile

        val expected =
            """$barFilePath:6: Error: Couldn't find a valid @Sampled function matching foo.samples.sampleBar [UnresolvedSampleLink]
               * @sample foo.samples.sampleBar
                 ~~~~~~~~~~~~~~~~~~~~~~~~~~~~~
1 errors, 0 warnings
        """

        checkKotlin(fooFile = fooFile, sampleFile = sampleFile, expectedText = expected)
    }

    @Test
    fun unannotatedSampleFunction_Function() {
        val fooFile =
            kotlin(
                """
            package foo

            class Bar {
              /**
               * @sample foo.samples.sampleBar
               */
              fun bar() {}
            }
        """
            )

        val sampleFile = unannotatedSampleFile

        val expected =
            """$barFilePath:6: Error: Couldn't find a valid @Sampled function matching foo.samples.sampleBar [UnresolvedSampleLink]
               * @sample foo.samples.sampleBar
                 ~~~~~~~~~~~~~~~~~~~~~~~~~~~~~
1 errors, 0 warnings
        """

        checkKotlin(fooFile = fooFile, sampleFile = sampleFile, expectedText = expected)
    }

    @Test
    fun multipleMatchingSampleFunctions_Function() {
        val fooFile =
            kotlin(
                """
            package foo

            class Bar {
              /**
               * @sample foo.samples.sampleBar
               */
              fun bar() {}
            }
        """
            )

        val sampleFile = multipleMatchingSampleFile

        val expected =
            """$sampleFilePath:10: Error: Found multiple functions matching foo.samples.sampleBar [MultipleSampledFunctions]
            fun sampleBar(param: Boolean = false) {}
                ~~~~~~~~~
1 errors, 0 warnings
        """

        checkKotlin(
            fooFile = fooFile,
            sampleFile = sampleFile,
            expectedText = expected,
            // Since this particular is all done inside the same module, partial analysis isn't
            // required so it will still work in global analysis
            requiresPartialAnalysis = false,
        )
    }

    @Test
    fun correctlyAnnotatedSampleFunction_Function() {
        val fooFile =
            kotlin(
                """
            package foo

            class Bar {
              /**
               * @sample foo.samples.sampleBar
               */
              fun bar() {}
            }
        """
            )

        val sampleFile = correctlyAnnotatedSampleFile

        checkKotlin(fooFile = fooFile, sampleFile = sampleFile, expectedText = null)
    }

    @Test
    fun unresolvedSampleLink_Class() {
        val fooFile =
            kotlin(
                """
            package foo

            /**
             * @sample foo.samples.sampleBar
             */
            class Bar
        """
            )

        val sampleFile = emptySampleFile

        val expected =
            """$barFilePath:5: Error: Couldn't find a valid @Sampled function matching foo.samples.sampleBar [UnresolvedSampleLink]
             * @sample foo.samples.sampleBar
               ~~~~~~~~~~~~~~~~~~~~~~~~~~~~~
1 errors, 0 warnings
        """

        checkKotlin(fooFile = fooFile, sampleFile = sampleFile, expectedText = expected)
    }

    @Test
    fun unannotatedSampleFunction_Class() {
        val fooFile =
            kotlin(
                """
            package foo

            /**
             * @sample foo.samples.sampleBar
             */
            class Bar
        """
            )

        val sampleFile = unannotatedSampleFile

        val expected =
            """$barFilePath:5: Error: Couldn't find a valid @Sampled function matching foo.samples.sampleBar [UnresolvedSampleLink]
             * @sample foo.samples.sampleBar
               ~~~~~~~~~~~~~~~~~~~~~~~~~~~~~
1 errors, 0 warnings
        """

        checkKotlin(fooFile = fooFile, sampleFile = sampleFile, expectedText = expected)
    }

    @Test
    fun multipleMatchingSampleFunctions_Class() {
        val fooFile =
            kotlin(
                """
            package foo

            /**
             * @sample foo.samples.sampleBar
             */
            class Bar
        """
            )

        val sampleFile = multipleMatchingSampleFile

        val expected =
            """$sampleFilePath:10: Error: Found multiple functions matching foo.samples.sampleBar [MultipleSampledFunctions]
            fun sampleBar(param: Boolean = false) {}
                ~~~~~~~~~
1 errors, 0 warnings
        """

        checkKotlin(
            fooFile = fooFile,
            sampleFile = sampleFile,
            expectedText = expected,
            // Since this particular is all done inside the same module, partial analysis isn't
            // required so it will still work in global analysis
            requiresPartialAnalysis = false,
        )
    }

    @Test
    fun correctlyAnnotatedSampleFunction_Class() {
        val fooFile =
            kotlin(
                """
            package foo

            /**
             * @sample foo.samples.sampleBar
             */
            class Bar
        """
            )

        val sampleFile = correctlyAnnotatedSampleFile

        checkKotlin(fooFile = fooFile, sampleFile = sampleFile, expectedText = null)
    }

    @Test
    fun unresolvedSampleLink_Field() {
        val fooFile =
            kotlin(
                """
            package foo

            class Bar {
              /**
               * @sample foo.samples.sampleBar
               */
              const val bar = 0
            }
        """
            )

        val sampleFile = emptySampleFile

        val expected =
            """$barFilePath:6: Error: Couldn't find a valid @Sampled function matching foo.samples.sampleBar [UnresolvedSampleLink]
               * @sample foo.samples.sampleBar
                 ~~~~~~~~~~~~~~~~~~~~~~~~~~~~~
1 errors, 0 warnings
        """

        checkKotlin(fooFile = fooFile, sampleFile = sampleFile, expectedText = expected)
    }

    @Test
    fun unannotatedSampleFunction_Field() {
        val fooFile =
            kotlin(
                """
            package foo

            class Bar {
              /**
               * @sample foo.samples.sampleBar
               */
              const val bar = 0
            }
        """
            )

        val sampleFile = unannotatedSampleFile

        val expected =
            """$barFilePath:6: Error: Couldn't find a valid @Sampled function matching foo.samples.sampleBar [UnresolvedSampleLink]
               * @sample foo.samples.sampleBar
                 ~~~~~~~~~~~~~~~~~~~~~~~~~~~~~
1 errors, 0 warnings
        """

        checkKotlin(fooFile = fooFile, sampleFile = sampleFile, expectedText = expected)
    }

    @Test
    fun multipleMatchingSampleFunctions_Field() {
        val fooFile =
            kotlin(
                """
            package foo

            class Bar {
              /**
               * @sample foo.samples.sampleBar
               */
              const val bar = 0
            }
        """
            )

        val sampleFile = multipleMatchingSampleFile

        val expected =
            """$sampleFilePath:10: Error: Found multiple functions matching foo.samples.sampleBar [MultipleSampledFunctions]
            fun sampleBar(param: Boolean = false) {}
                ~~~~~~~~~
1 errors, 0 warnings
        """

        checkKotlin(
            fooFile = fooFile,
            sampleFile = sampleFile,
            expectedText = expected,
            // Since this particular is all done inside the same module, partial analysis isn't
            // required so it will still work in global analysis
            requiresPartialAnalysis = false,
        )
    }

    @Test
    fun correctlyAnnotatedSampleFunction_Field() {
        val fooFile =
            kotlin(
                """
            package foo

            class Bar {
              /**
               * @sample foo.samples.sampleBar
               */
              const val bar = 0
            }
        """
            )

        val sampleFile = correctlyAnnotatedSampleFile

        checkKotlin(fooFile = fooFile, sampleFile = sampleFile, expectedText = null)
    }

    @Test
    fun unresolvedSampleLink_PropertyWithGetter() {
        val fooFile =
            kotlin(
                """
            package foo

            class Bar {
              /**
               * @sample foo.samples.sampleBar
               */
              val bar get() = 0
            }
        """
            )

        val sampleFile = emptySampleFile

        val expected =
            """$barFilePath:6: Error: Couldn't find a valid @Sampled function matching foo.samples.sampleBar [UnresolvedSampleLink]
               * @sample foo.samples.sampleBar
                 ~~~~~~~~~~~~~~~~~~~~~~~~~~~~~
1 errors, 0 warnings
        """

        checkKotlin(fooFile = fooFile, sampleFile = sampleFile, expectedText = expected)
    }

    @Test
    fun unannotatedSampleFunction_PropertyWithGetter() {
        val fooFile =
            kotlin(
                """
            package foo

            class Bar {
              /**
               * @sample foo.samples.sampleBar
               */
              val bar get() = 0
            }
        """
            )

        val sampleFile = unannotatedSampleFile

        val expected =
            """$barFilePath:6: Error: Couldn't find a valid @Sampled function matching foo.samples.sampleBar [UnresolvedSampleLink]
               * @sample foo.samples.sampleBar
                 ~~~~~~~~~~~~~~~~~~~~~~~~~~~~~
1 errors, 0 warnings
        """

        checkKotlin(fooFile = fooFile, sampleFile = sampleFile, expectedText = expected)
    }

    @Test
    fun multipleMatchingSampleFunctions_PropertyWithGetter() {
        val fooFile =
            kotlin(
                """
            package foo

            class Bar {
              /**
               * @sample foo.samples.sampleBar
               */
              val bar get() = 0
            }
        """
            )

        val sampleFile = multipleMatchingSampleFile

        val expected =
            """$sampleFilePath:10: Error: Found multiple functions matching foo.samples.sampleBar [MultipleSampledFunctions]
            fun sampleBar(param: Boolean = false) {}
                ~~~~~~~~~
1 errors, 0 warnings
        """

        checkKotlin(
            fooFile = fooFile,
            sampleFile = sampleFile,
            expectedText = expected,
            // Since this particular is all done inside the same module, partial analysis isn't
            // required so it will still work in global analysis
            requiresPartialAnalysis = false,
        )
    }

    @Test
    fun correctlyAnnotatedSampleFunction_PropertyWithGetter() {
        val fooFile =
            kotlin(
                """
            package foo

            class Bar {
              /**
               * @sample foo.samples.sampleBar
               */
              val bar get() = 0
            }
        """
            )

        val sampleFile = correctlyAnnotatedSampleFile

        checkKotlin(fooFile = fooFile, sampleFile = sampleFile, expectedText = null)
    }

    @Test
    fun obsoleteSampledFunction() {
        val fooFile =
            kotlin(
                """
            package foo

            class Bar {
              fun bar() {}
            }
        """
            )

        val sampleFile = correctlyAnnotatedSampleFile

        val expected =
            """$sampleFilePath:7: Error: foo.samples.sampleBar is annotated with @Sampled, but is not linked to from a @sample tag. [ObsoleteSampledAnnotation]
            fun sampleBar() {}
                ~~~~~~~~~
1 errors, 0 warnings

        """

        checkKotlin(fooFile = fooFile, sampleFile = sampleFile, expectedText = expected)
    }

    @Test
    fun invalidSampleLocation() {
        val sampleFile =
            kotlin(
                """
            package foo.wrong.location

            import androidx.annotation.Sampled

            @Sampled
            fun sampleBar() {}
        """
            )

        val sampleProject =
            ProjectDescription().apply {
                name = "wrongmodulenaming"
                type = ProjectDescription.Type.LIBRARY
                files = arrayOf(sampleFile, sampledStub)
            }

        val expected =
            """src/foo/wrong/location/test.kt:7: Error: sampleBar is annotated with @Sampled, but is not inside a project/directory named samples. [InvalidSamplesLocation]
            fun sampleBar() {}
                ~~~~~~~~~
1 error

        """

        lint().projects(sampleProject).run().expect(expected)
    }

    @Test // b/496863565
    fun unresolvedSampleLink_ExpectInterfaceMethod() {
        val commonFile =
            kotlin(
                "src/commonMain/kotlin/foo/Bar.kt",
                """
            package foo

            expect sealed interface Bar {
              /**
               * @sample foo.samples.sampleBar
               */
              fun bar()
            }
            """,
            )

        val actualFile =
            kotlin(
                "src/androidMain/kotlin/foo/Bar.kt",
                """
            package foo

            actual sealed interface Bar {
              actual fun bar()
            }
            """,
            )

        val commonProject =
            ProjectDescription().apply {
                name = "common"
                type = ProjectDescription.Type.LIBRARY
                addFile(commonFile)
            }

        val actualProject =
            ProjectDescription().apply {
                name = "android"
                type = ProjectDescription.Type.LIBRARY
                dependsOn(commonProject)
                addFile(actualFile)
            }

        val sampleProject =
            ProjectDescription().apply {
                name = sampleModuleName
                type = ProjectDescription.Type.LIBRARY
                files = arrayOf(emptySampleFile, sampledStub)
            }

        val expected =
            """src/commonMain/kotlin/foo/Bar.kt:6: Error: Couldn't find a valid @Sampled function matching foo.samples.sampleBar [UnresolvedSampleLink]
               * @sample foo.samples.sampleBar
                 ~~~~~~~~~~~~~~~~~~~~~~~~~~~~~
1 error
        """

        lint()
            .projects(commonProject, actualProject, sampleProject)
            .testModes(TestMode.PARTIAL)
            .run()
            .expect(expected)
    }

    @Test // b/496863565
    fun correctlyAnnotatedSampleFunction_ExpectInterfaceMethod() {
        val commonFile =
            kotlin(
                    "src/commonMain/kotlin/foo/Bar.kt",
                    """
            package foo

            expect sealed interface Bar {
              /**
               * @sample foo.samples.sampleBar
               */
              fun bar()
            }
            """,
                )
                .indented()

        val actualFile =
            kotlin(
                    "src/androidMain/kotlin/foo/Bar.kt",
                    """
            package foo

            actual sealed interface Bar {
              actual fun bar()
            }
            """,
                )
                .indented()

        val commonProject =
            ProjectDescription().apply {
                name = "common"
                type = ProjectDescription.Type.LIBRARY
                addFile(commonFile)
            }

        val actualProject =
            ProjectDescription().apply {
                name = "android"
                type = ProjectDescription.Type.LIBRARY
                dependsOn(commonProject)
                addFile(actualFile)
            }

        val sampleProject =
            ProjectDescription().apply {
                name = sampleModuleName
                type = ProjectDescription.Type.LIBRARY
                files = arrayOf(correctlyAnnotatedSampleFile, sampledStub)
            }

        lint().projects(commonProject, actualProject, sampleProject).run().expectClean()
    }

    @Test
    fun expectActualSamples() {
        val sourceFile =
            kotlin(
                """
                package foo
                /** @sample foo.samples.sampleBar */
                class Bar
                """
            )
        val sourceProject =
            ProjectDescription().apply {
                name = fooModuleName
                type = ProjectDescription.Type.LIBRARY
                addFile(sourceFile)
            }

        val expectSampleFile =
            kotlin(
                """
                package foo.samples
                import androidx.annotation.Sampled
                @Sampled
                expect fun sampleBar()
                """
            )
        val expectSampleProject =
            ProjectDescription().apply {
                name = sampleModuleName + "Expect"
                type = ProjectDescription.Type.LIBRARY
                files = arrayOf(expectSampleFile, sampledStub)
            }

        val actualSampleFile =
            kotlin(
                """
                package foo.samples
                import androidx.annotation.Sampled
                @Sampled
                actual fun sampleBar() = Unit
                """
            )
        val actualSampleProject =
            ProjectDescription().apply {
                name = sampleModuleName + "Actual"
                type = ProjectDescription.Type.LIBRARY
                dependsOn(expectSampleProject)
                files = arrayOf(actualSampleFile, sampledStub)
            }

        val expected =
            """
            ../samplesActual/src/foo/samples/test.kt:5: Error: sampleBar cannot be expect/actual @Sampled function [ExpectActualSample]
                            actual fun sampleBar() = Unit
                                       ~~~~~~~~~
            ../samplesExpect/src/foo/samples/test.kt:5: Error: sampleBar cannot be expect/actual @Sampled function [ExpectActualSample]
                            expect fun sampleBar()
                                       ~~~~~~~~~
            2 errors
            """
                .trimIndent()

        lint()
            .projects(sourceProject, expectSampleProject, actualSampleProject)
            .run()
            .expect(expected)
    }

    private val unpreviewableStub =
        kotlin(
            """
            package androidx.annotation

            @Target(AnnotationTarget.FUNCTION)
            @Retention(AnnotationRetention.SOURCE)
            annotation class Unpreviewable
            """
        )

    private val composableStub =
        kotlin(
            """
            package androidx.compose.runtime

            @Target(AnnotationTarget.FUNCTION, AnnotationTarget.TYPE)
            @Retention(AnnotationRetention.BINARY)
            annotation class Composable
            """
        )

    private val previewStub =
        kotlin(
            """
            package androidx.compose.ui.tooling.preview

            @Target(AnnotationTarget.ANNOTATION_CLASS, AnnotationTarget.FUNCTION)
            @Retention(AnnotationRetention.BINARY)
            @Repeatable
            annotation class Preview(
                val name: String = "",
                val device: String = "",
            )

            @Target(AnnotationTarget.VALUE_PARAMETER)
            annotation class PreviewParameter(val provider: kotlin.reflect.KClass<*>)
            """
        )

    private fun checkComposeSample(
        sampleFile: TestFile,
        extraSampleFiles: Array<TestFile> = emptyArray(),
        expectedText: String? = null,
        expectedFixDiffs: String? = null,
    ) {
        val sampleProject =
            ProjectDescription().apply {
                name = sampleModuleName
                type = ProjectDescription.Type.LIBRARY
                files =
                    arrayOf(
                        sampleFile,
                        sampledStub,
                        unpreviewableStub,
                        composableStub,
                        previewStub,
                        *extraSampleFiles,
                    )
            }

        lint()
            .projects(sampleProject)
            .issues(
                SampledAnnotationDetector.MISSING_SAMPLE_PREVIEW,
                SampledAnnotationDetector.INVALID_PREVIEW_SAMPLE,
                SampledAnnotationDetector.REDUNDANT_UNPREVIEWABLE_SAMPLE,
                SampledAnnotationDetector.MISSING_PREVIEW_DEVICE,
            )
            .run()
            .run {
                if (expectedText == null) {
                    expectClean()
                } else {
                    expect(expectedText)
                }
                if (expectedFixDiffs != null) {
                    expectFixDiffs(expectedFixDiffs)
                }
            }
    }

    @Test
    fun composeSample_missingPreview_reportsError() {
        val sampleFile =
            kotlin(
                """
                package foo.samples

                import androidx.annotation.Sampled
                import androidx.compose.runtime.Composable

                @Sampled
                @Composable
                fun ButtonSample() {}

                @Sampled
                @Composable
                fun ButtonWithDefaultSample(enabled: Boolean = true) {}

                @Sampled
                @Composable
                fun ButtonWithRequiredParamSample(onClick: () -> Unit) {}
                """
            )

        val expected =
            """
            src/foo/samples/test.kt:9: Error: ButtonSample looks like a previewable @Sampled @Composable function, but is missing @Preview (or @Unpreviewable if previewing it does not make sense). [MissingSamplePreview]
                            fun ButtonSample() {}
                                ~~~~~~~~~~~~
            src/foo/samples/test.kt:13: Error: ButtonWithDefaultSample looks like a previewable @Sampled @Composable function, but is missing @Preview (or @Unpreviewable if previewing it does not make sense). [MissingSamplePreview]
                            fun ButtonWithDefaultSample(enabled: Boolean = true) {}
                                ~~~~~~~~~~~~~~~~~~~~~~~
            src/foo/samples/test.kt:17: Error: ButtonWithRequiredParamSample is a @Sampled @Composable function, but is missing @Preview (add default parameter values or @PreviewParameter to make it previewable, or annotate with @Unpreviewable if previewing it does not make sense). [MissingSamplePreview]
                            fun ButtonWithRequiredParamSample(onClick: () -> Unit) {}
                                ~~~~~~~~~~~~~~~~~~~~~~~~~~~~~
            3 errors
            """
                .trimIndent()

        checkComposeSample(sampleFile, expectedText = expected)
    }

    @Test
    fun composeSample_withPreviewOrUnpreviewable_isClean() {
        val sampleFile =
            kotlin(
                """
                package foo.samples

                import androidx.annotation.Sampled
                import androidx.annotation.Unpreviewable
                import androidx.compose.runtime.Composable
                import androidx.compose.ui.tooling.preview.Preview
                import androidx.compose.ui.tooling.preview.PreviewParameter

                class MyProvider

                @Preview
                @Sampled
                @Composable
                fun ButtonSample() {}

                @Preview
                @Sampled
                @Composable
                fun ButtonWithPreviewParam(@PreviewParameter(MyProvider::class) text: String) {}

                @Unpreviewable
                @Sampled
                @Composable
                fun FocusableSample() {}

                @Unpreviewable
                @Sampled
                @Composable
                fun RequiredParamUnpreviewableSample(value: String) {}
                """
            )

        checkComposeSample(sampleFile, expectedText = null)
    }

    @Test
    fun composeSample_nonPreviewableSignatures_withoutAnnotations_areClean() {
        val sampleFile =
            kotlin(
                """
                package foo.samples

                import androidx.annotation.Sampled
                import androidx.compose.runtime.Composable

                interface Scope

                @Sampled
                fun NonComposableSample() {}

                @Sampled
                @Composable
                fun Scope.ExtensionSample() {}

                @Sampled
                @Composable
                fun <T> GenericSample(): T = TODO()

                @Sampled
                @Composable
                fun ReturningSample(): Int = 42

                @Sampled
                @Composable
                inline fun InlineSample() {}
                """
            )

        checkComposeSample(sampleFile, expectedText = null)
    }

    @Test
    fun composeSample_invalidPreview_reportsError() {
        val sampleFile =
            kotlin(
                """
                package foo.samples

                import androidx.annotation.Sampled
                import androidx.compose.runtime.Composable
                import androidx.compose.ui.tooling.preview.Preview

                interface Scope

                @Preview
                @Sampled
                @Composable
                fun Scope.ExtensionSample() {}

                @Preview
                @Sampled
                @Composable
                fun <T> GenericReturningSample(): T = TODO()

                @Preview
                @Sampled
                @Composable
                fun RequiredParamSample(value: String) {}
                """
            )

        val expected =
            """
            src/foo/samples/Scope.kt:13: Error: ExtensionSample is annotated with @Preview, but cannot be invoked as a standalone preview because it has a receiver type. [InvalidPreviewSample]
                            fun Scope.ExtensionSample() {}
                                      ~~~~~~~~~~~~~~~
            src/foo/samples/Scope.kt:18: Error: GenericReturningSample is annotated with @Preview, but cannot be invoked as a standalone preview because it has generic type parameters, has a non-Unit return type. [InvalidPreviewSample]
                            fun <T> GenericReturningSample(): T = TODO()
                                    ~~~~~~~~~~~~~~~~~~~~~~
            src/foo/samples/Scope.kt:23: Error: RequiredParamSample is annotated with @Preview, but cannot be invoked as a standalone preview because it has required parameters without default values or @PreviewParameter. [InvalidPreviewSample]
                            fun RequiredParamSample(value: String) {}
                                ~~~~~~~~~~~~~~~~~~~
            3 errors
            """
                .trimIndent()

        checkComposeSample(sampleFile, expectedText = expected)
    }

    @Test
    fun composeSample_redundantUnpreviewable_reportsError() {
        val sampleFile =
            kotlin(
                """
                package foo.samples

                import androidx.annotation.Sampled
                import androidx.annotation.Unpreviewable
                import androidx.compose.runtime.Composable
                import androidx.compose.ui.tooling.preview.Preview

                @Unpreviewable
                @Sampled
                fun NonComposableSample() {}

                @Unpreviewable
                @Sampled
                @Composable
                fun ReturningSample(): Int = 42

                @Preview
                @Unpreviewable
                @Sampled
                @Composable
                fun BothAnnotatedSample() {}
                """
            )

        val expected =
            """
            src/foo/samples/test.kt:9: Error: NonComposableSample is annotated with @Unpreviewable, which is unnecessary because it cannot be invoked as a standalone preview (is not @Composable). [RedundantUnpreviewableSample]
                            @Unpreviewable
                            ~~~~~~~~~~~~~~
            src/foo/samples/test.kt:13: Error: ReturningSample is annotated with @Unpreviewable, which is unnecessary because it cannot be invoked as a standalone preview (has a non-Unit return type). [RedundantUnpreviewableSample]
                            @Unpreviewable
                            ~~~~~~~~~~~~~~
            src/foo/samples/test.kt:19: Error: BothAnnotatedSample is annotated with both @Preview and @Unpreviewable. [RedundantUnpreviewableSample]
                            @Unpreviewable
                            ~~~~~~~~~~~~~~
            3 errors
            """
                .trimIndent()

        checkComposeSample(sampleFile, expectedText = expected)
    }

    @Test
    fun composeSample_formFactorDeviceCheck() {
        val devicesStub =
            kotlin(
                """
                package androidx.compose.ui.tooling.preview

                object Devices {
                    const val DEFAULT = ""
                }
                """
            )

        val wearMultipreviewStub =
            kotlin(
                """
                package androidx.wear.compose.ui.tooling.preview

                import androidx.compose.ui.tooling.preview.Preview

                @Preview(device = "id:wearos_small_round")
                annotation class WearPreviewSmallRound
                """
            )

        val sampleFile =
            kotlin(
                """
                package androidx.wear.compose.material3.samples

                import androidx.annotation.Sampled
                import androidx.compose.runtime.Composable
                import androidx.compose.ui.tooling.preview.Devices
                import androidx.compose.ui.tooling.preview.Preview
                import androidx.wear.compose.ui.tooling.preview.WearPreviewSmallRound

                @Preview
                @Sampled
                @Composable
                fun BarePreviewSample() {}

                @Preview(device = "")
                @Sampled
                @Composable
                fun BlankDeviceSample() {}

                @Preview(device = Devices.DEFAULT)
                @Sampled
                @Composable
                fun DefaultDeviceSample() {}

                @Preview(device = "id:wearos_small_round")
                @Sampled
                @Composable
                fun ExplicitDeviceSample() {}

                @WearPreviewSmallRound
                @Sampled
                @Composable
                fun MultipreviewSample() {}
                """
            )

        val expected =
            """
            src/androidx/wear/compose/material3/samples/test.kt:10: Error: BarePreviewSample is in androidx.wear.compose.material3.samples and annotated with @Preview, but does not specify a device parameter (or use a form-factor preview annotation). [MissingPreviewDevice]
                            @Preview
                            ~~~~~~~~
            src/androidx/wear/compose/material3/samples/test.kt:15: Error: BlankDeviceSample is in androidx.wear.compose.material3.samples and annotated with @Preview, but does not specify a device parameter (or use a form-factor preview annotation). [MissingPreviewDevice]
                            @Preview(device = "")
                            ~~~~~~~~~~~~~~~~~~~~~
            src/androidx/wear/compose/material3/samples/test.kt:20: Error: DefaultDeviceSample is in androidx.wear.compose.material3.samples and annotated with @Preview, but does not specify a device parameter (or use a form-factor preview annotation). [MissingPreviewDevice]
                            @Preview(device = Devices.DEFAULT)
                            ~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~
            3 errors
            """
                .trimIndent()

        checkComposeSample(
            sampleFile,
            extraSampleFiles = arrayOf(devicesStub, wearMultipreviewStub),
            expectedText = expected,
        )
    }
}
