/*
 * Copyright 2025 The Android Open Source Project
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

package androidx.compose.animation.lint

import androidx.compose.lint.test.Stubs
import com.android.tools.lint.checks.infrastructure.LintDetectorTest
import com.android.tools.lint.detector.api.Detector
import com.android.tools.lint.detector.api.Issue
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

@RunWith(JUnit4::class)
class LookaheadAnimationVisualDebuggingDetectorTest : LintDetectorTest() {
    override fun getDetector(): Detector = LookaheadAnimationVisualDebuggingDetector()

    override fun getIssues(): MutableList<Issue> =
        mutableListOf(
            LookaheadAnimationVisualDebuggingDetector.DisallowLookaheadAnimationVisualDebug
        )

    private val RuntimeStubs =
        kotlin(
            "src/androidx/compose/runtime/CompositionLocal.kt",
            """
            package androidx.compose.runtime

            class ProvidedValue<T>(val compositionLocal: CompositionLocal<T>, val value: T)

            abstract class CompositionLocal<T> {
                val current: T
                    @Composable get() = error("stub")
            }

            abstract class ProvidableCompositionLocal<T> : CompositionLocal<T>() {
                infix fun provides(value: T): ProvidedValue<T> = ProvidedValue(this, value)
            }

            private class DynamicProvidableCompositionLocal<T> : ProvidableCompositionLocal<T>()

            fun <T> compositionLocalOf(defaultFactory: () -> T): ProvidableCompositionLocal<T> =
                DynamicProvidableCompositionLocal()

            @Composable
            fun CompositionLocalProvider(
                vararg values: ProvidedValue<*>,
                content: @Composable () -> Unit,
            ) {
                content()
            }

            @Composable
            fun CompositionLocalProvider(
                value: ProvidedValue<*>,
                content: @Composable () -> Unit,
            ) {
                content()
            }
            """,
        )

    private val AnimationStubs =
        kotlin(
            "src/androidx/compose/animation/LookaheadAnimationVisualDebugConfig.kt",
            """
            package androidx.compose.animation

            import androidx.compose.runtime.ProvidableCompositionLocal
            import androidx.compose.runtime.compositionLocalOf
            import androidx.compose.ui.graphics.Color

            public class LookaheadAnimationVisualDebugConfig(
                public val showKeyLabels: Boolean = false,
                public val activeElementColor: Color = Color.Transparent,
            ) {
                public fun copy(
                    showKeyLabels: Boolean = this.showKeyLabels,
                    activeElementColor: Color = this.activeElementColor,
                ): LookaheadAnimationVisualDebugConfig =
                    LookaheadAnimationVisualDebugConfig(showKeyLabels, activeElementColor)
            }

            public val LocalLookaheadAnimationVisualDebugConfig:
                ProvidableCompositionLocal<LookaheadAnimationVisualDebugConfig?> =
                compositionLocalOf { null }
            """,
        )

    @Test
    fun providerUsageIsFlagged_withQuickFix() {
        lint()
            .files(
                kotlin(
                    "src/foo/test.kt",
                    """
                    package foo

                    import androidx.compose.animation.LocalLookaheadAnimationVisualDebugConfig
                    import androidx.compose.animation.LookaheadAnimationVisualDebugConfig
                    import androidx.compose.runtime.Composable
                    import androidx.compose.runtime.CompositionLocalProvider

                    @Composable
                    fun MyScreen() {
                        CompositionLocalProvider(
                            LocalLookaheadAnimationVisualDebugConfig provides
                                LookaheadAnimationVisualDebugConfig()
                        ) {
                            MyComposableContent()
                        }
                    }

                    @Composable
                    fun MyComposableContent() {
                        // Content goes here
                    }
                    """,
                ),
                RuntimeStubs,
                AnimationStubs,
                Stubs.Composable,
                Stubs.Color,
            )
            .run()
            .expect(
                """
src/foo/test.kt:11: Error: LocalLookaheadAnimationVisualDebugConfig is disallowed in production code. [DisallowLookaheadAnimationVisualDebug]
                        CompositionLocalProvider(
                        ^
1 error
"""
            )
            .expectFixDiffs(
                """
Fix for src/foo/test.kt line 11: Remove LocalLookaheadAnimationVisualDebugConfig provider:
@@ -11,6 +11 @@
-                        CompositionLocalProvider(
-                            LocalLookaheadAnimationVisualDebugConfig provides
-                                LookaheadAnimationVisualDebugConfig()
-                        ) {
-                            MyComposableContent()
-                        }
+                        MyComposableContent()
"""
            )
    }

    @Test
    fun providerUsageWithOptions_isFlaggedWithQuickFix() {
        lint()
            .files(
                kotlin(
                    "src/foo/test.kt",
                    """
                    package foo

                    import androidx.compose.animation.LocalLookaheadAnimationVisualDebugConfig
                    import androidx.compose.animation.LookaheadAnimationVisualDebugConfig
                    import androidx.compose.runtime.Composable
                    import androidx.compose.runtime.CompositionLocalProvider
                    import androidx.compose.ui.graphics.Color

                    @Composable
                    fun MyScreen() {
                        CompositionLocalProvider(
                            LocalLookaheadAnimationVisualDebugConfig provides
                                LookaheadAnimationVisualDebugConfig(
                                    showKeyLabels = true,
                                    activeElementColor = Color.Blue,
                                )
                        ) {
                            MyComposableContent()
                        }
                    }

                    @Composable
                    fun MyComposableContent() {}
                    """,
                ),
                RuntimeStubs,
                AnimationStubs,
                Stubs.Composable,
                Stubs.Color,
            )
            .run()
            .expect(
                """
src/foo/test.kt:12: Error: LocalLookaheadAnimationVisualDebugConfig is disallowed in production code. [DisallowLookaheadAnimationVisualDebug]
                        CompositionLocalProvider(
                        ^
1 error
"""
            )
            .expectFixDiffs(
                """
Fix for src/foo/test.kt line 12: Remove LocalLookaheadAnimationVisualDebugConfig provider:
@@ -12,9 +12 @@
-                        CompositionLocalProvider(
-                            LocalLookaheadAnimationVisualDebugConfig provides
-                                LookaheadAnimationVisualDebugConfig(
-                                    showKeyLabels = true,
-                                    activeElementColor = Color.Blue,
-                                )
-                        ) {
-                            MyComposableContent()
-                        }
+                        MyComposableContent()
"""
            )
    }

    @Test
    fun subtreeColorOverride_reportedOnceWithQuickFix() {
        lint()
            .files(
                kotlin(
                    "src/foo/test.kt",
                    """
                    package foo

                    import androidx.compose.animation.LocalLookaheadAnimationVisualDebugConfig
                    import androidx.compose.runtime.Composable
                    import androidx.compose.runtime.CompositionLocalProvider
                    import androidx.compose.ui.graphics.Color

                    @Composable
                    fun MyScreen() {
                        CompositionLocalProvider(
                            LocalLookaheadAnimationVisualDebugConfig provides
                                LocalLookaheadAnimationVisualDebugConfig.current?.copy(
                                    activeElementColor = Color.Blue
                                )
                        ) {
                            MyComposableContent()
                        }
                    }

                    @Composable
                    fun MyComposableContent() {}
                    """,
                ),
                RuntimeStubs,
                AnimationStubs,
                Stubs.Composable,
                Stubs.Color,
            )
            .run()
            .expect(
                """
src/foo/test.kt:11: Error: LocalLookaheadAnimationVisualDebugConfig is disallowed in production code. [DisallowLookaheadAnimationVisualDebug]
                        CompositionLocalProvider(
                        ^
1 error
"""
            )
            .expectFixDiffs(
                """
Fix for src/foo/test.kt line 11: Remove LocalLookaheadAnimationVisualDebugConfig provider:
@@ -11,8 +11 @@
-                        CompositionLocalProvider(
-                            LocalLookaheadAnimationVisualDebugConfig provides
-                                LocalLookaheadAnimationVisualDebugConfig.current?.copy(
-                                    activeElementColor = Color.Blue
-                                )
-                        ) {
-                            MyComposableContent()
-                        }
+                        MyComposableContent()
"""
            )
    }

    @Test
    fun namedArgumentsInReversedOrder_isFlaggedWithQuickFix() {
        lint()
            .files(
                kotlin(
                    "src/foo/test.kt",
                    """
                    package foo

                    import androidx.compose.animation.LocalLookaheadAnimationVisualDebugConfig
                    import androidx.compose.animation.LookaheadAnimationVisualDebugConfig
                    import androidx.compose.runtime.Composable
                    import androidx.compose.runtime.CompositionLocalProvider

                    @Composable
                    fun MyScreen() {
                        CompositionLocalProvider(
                            content = { MyComposableContent() },
                            value = LocalLookaheadAnimationVisualDebugConfig provides
                                LookaheadAnimationVisualDebugConfig(),
                        )
                    }

                    @Composable
                    fun MyComposableContent() {}
                    """,
                ),
                RuntimeStubs,
                AnimationStubs,
                Stubs.Composable,
                Stubs.Color,
            )
            .run()
            .expect(
                """
src/foo/test.kt:11: Error: LocalLookaheadAnimationVisualDebugConfig is disallowed in production code. [DisallowLookaheadAnimationVisualDebug]
                        CompositionLocalProvider(
                        ^
1 error
"""
            )
            .expectFixDiffs(
                """
Fix for src/foo/test.kt line 11: Remove LocalLookaheadAnimationVisualDebugConfig provider:
@@ -11,5 +11 @@
-                        CompositionLocalProvider(
-                            content = { MyComposableContent() },
-                            value = LocalLookaheadAnimationVisualDebugConfig provides
-                                LookaheadAnimationVisualDebugConfig(),
-                        )
+                        MyComposableContent()
"""
            )
    }

    @Test
    fun nonLambdaContent_isFlaggedWithoutQuickFix() {
        lint()
            .files(
                kotlin(
                    "src/foo/test.kt",
                    """
                    package foo

                    import androidx.compose.animation.LocalLookaheadAnimationVisualDebugConfig
                    import androidx.compose.animation.LookaheadAnimationVisualDebugConfig
                    import androidx.compose.runtime.Composable
                    import androidx.compose.runtime.CompositionLocalProvider

                    @Composable
                    fun MyScreen(myContent: @Composable () -> Unit) {
                        CompositionLocalProvider(
                            LocalLookaheadAnimationVisualDebugConfig provides
                                LookaheadAnimationVisualDebugConfig(),
                            content = myContent,
                        )
                    }
                    """,
                ),
                RuntimeStubs,
                AnimationStubs,
                Stubs.Composable,
                Stubs.Color,
            )
            .run()
            .expect(
                """
src/foo/test.kt:11: Error: LocalLookaheadAnimationVisualDebugConfig is disallowed in production code. [DisallowLookaheadAnimationVisualDebug]
                        CompositionLocalProvider(
                        ^
1 error
"""
            )
            .expectFixDiffs("")
    }

    @Test
    fun expressionBodyWithMultipleStatements_isFlaggedWithoutQuickFix() {
        lint()
            .files(
                kotlin(
                    "src/foo/test.kt",
                    """
                    package foo

                    import androidx.compose.animation.LocalLookaheadAnimationVisualDebugConfig
                    import androidx.compose.animation.LookaheadAnimationVisualDebugConfig
                    import androidx.compose.runtime.Composable
                    import androidx.compose.runtime.CompositionLocalProvider

                    @Composable
                    fun MyScreen() =
                        CompositionLocalProvider(
                            LocalLookaheadAnimationVisualDebugConfig provides
                                LookaheadAnimationVisualDebugConfig()
                        ) {
                            MyComposableContent()
                            MyComposableContent()
                        }

                    @Composable
                    fun MyComposableContent() {}
                    """,
                ),
                RuntimeStubs,
                AnimationStubs,
                Stubs.Composable,
                Stubs.Color,
            )
            .run()
            .expect(
                """
src/foo/test.kt:11: Error: LocalLookaheadAnimationVisualDebugConfig is disallowed in production code. [DisallowLookaheadAnimationVisualDebug]
                        CompositionLocalProvider(
                        ^
1 error
"""
            )
            .expectFixDiffs("")
    }

    @Test
    fun expressionBodyWithSingleStatement_isFlaggedWithQuickFix() {
        lint()
            .files(
                kotlin(
                    "src/foo/test.kt",
                    """
                    package foo

                    import androidx.compose.animation.LocalLookaheadAnimationVisualDebugConfig
                    import androidx.compose.animation.LookaheadAnimationVisualDebugConfig
                    import androidx.compose.runtime.Composable
                    import androidx.compose.runtime.CompositionLocalProvider

                    @Composable
                    fun MyScreen() =
                        CompositionLocalProvider(
                            LocalLookaheadAnimationVisualDebugConfig provides
                                LookaheadAnimationVisualDebugConfig()
                        ) {
                            MyComposableContent()
                        }

                    @Composable
                    fun MyComposableContent() {}
                    """,
                ),
                RuntimeStubs,
                AnimationStubs,
                Stubs.Composable,
                Stubs.Color,
            )
            .run()
            .expect(
                """
src/foo/test.kt:11: Error: LocalLookaheadAnimationVisualDebugConfig is disallowed in production code. [DisallowLookaheadAnimationVisualDebug]
                        CompositionLocalProvider(
                        ^
1 error
"""
            )
            .expectFixDiffs(
                """
Fix for src/foo/test.kt line 11: Remove LocalLookaheadAnimationVisualDebugConfig provider:
@@ -11,6 +11 @@
-                        CompositionLocalProvider(
-                            LocalLookaheadAnimationVisualDebugConfig provides
-                                LookaheadAnimationVisualDebugConfig()
-                        ) {
-                            MyComposableContent()
-                        }
+                        MyComposableContent()
"""
            )
    }

    @Test
    fun otherLocalProvidedFromDebugConfig_isFlaggedWithoutRemovingWrapper() {
        lint()
            .files(
                kotlin(
                    "src/foo/test.kt",
                    """
                    package foo

                    import androidx.compose.animation.LocalLookaheadAnimationVisualDebugConfig
                    import androidx.compose.runtime.Composable
                    import androidx.compose.runtime.CompositionLocalProvider
                    import androidx.compose.runtime.compositionLocalOf

                    val LocalOther = compositionLocalOf { false }

                    @Composable
                    fun MyScreen() {
                        CompositionLocalProvider(
                            LocalOther provides (LocalLookaheadAnimationVisualDebugConfig.current != null)
                        ) {
                            MyComposableContent()
                        }
                    }

                    @Composable
                    fun MyComposableContent() {}
                    """,
                ),
                RuntimeStubs,
                AnimationStubs,
                Stubs.Composable,
                Stubs.Color,
            )
            .run()
            .expect(
                """
src/foo/test.kt:14: Error: LocalLookaheadAnimationVisualDebugConfig is disallowed in production code. [DisallowLookaheadAnimationVisualDebug]
                            LocalOther provides (LocalLookaheadAnimationVisualDebugConfig.current != null)
                                                 ~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~
1 error
"""
            )
            .expectFixDiffs("")
    }

    @Test
    fun multiLocalProvider_isFlaggedWithoutRemovingWrapper() {
        lint()
            .files(
                kotlin(
                    "src/foo/test.kt",
                    """
                    package foo

                    import androidx.compose.animation.LocalLookaheadAnimationVisualDebugConfig
                    import androidx.compose.animation.LookaheadAnimationVisualDebugConfig
                    import androidx.compose.runtime.Composable
                    import androidx.compose.runtime.CompositionLocalProvider
                    import androidx.compose.runtime.compositionLocalOf

                    val LocalOther = compositionLocalOf { 0 }

                    @Composable
                    fun MyScreen() {
                        CompositionLocalProvider(
                            LocalOther provides 1,
                            LocalLookaheadAnimationVisualDebugConfig provides
                                LookaheadAnimationVisualDebugConfig(),
                        ) {
                            MyComposableContent()
                        }
                    }

                    @Composable
                    fun MyComposableContent() {}
                    """,
                ),
                RuntimeStubs,
                AnimationStubs,
                Stubs.Composable,
                Stubs.Color,
            )
            .run()
            .expect(
                """
src/foo/test.kt:16: Error: LocalLookaheadAnimationVisualDebugConfig is disallowed in production code. [DisallowLookaheadAnimationVisualDebug]
                            LocalLookaheadAnimationVisualDebugConfig provides
                            ~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~
1 error
"""
            )
            .expectFixDiffs("")
    }

    @Test
    fun standaloneRead_isFlagged() {
        lint()
            .files(
                kotlin(
                    "src/foo/test.kt",
                    """
                    package foo

                    import androidx.compose.animation.LocalLookaheadAnimationVisualDebugConfig
                    import androidx.compose.runtime.Composable

                    @Composable
                    fun MyScreen() {
                        val config = LocalLookaheadAnimationVisualDebugConfig.current
                        println(config)
                    }
                    """,
                ),
                RuntimeStubs,
                AnimationStubs,
                Stubs.Composable,
                Stubs.Color,
            )
            .run()
            .expect(
                """
src/foo/test.kt:9: Error: LocalLookaheadAnimationVisualDebugConfig is disallowed in production code. [DisallowLookaheadAnimationVisualDebug]
                        val config = LocalLookaheadAnimationVisualDebugConfig.current
                                     ~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~
1 error
"""
            )
            .expectFixDiffs("")
    }

    @Test
    fun importAlias_isFlagged() {
        lint()
            .files(
                kotlin(
                    "src/foo/test.kt",
                    """
                    package foo

                    import androidx.compose.animation.LocalLookaheadAnimationVisualDebugConfig as DebugConfig
                    import androidx.compose.animation.LookaheadAnimationVisualDebugConfig
                    import androidx.compose.runtime.Composable
                    import androidx.compose.runtime.CompositionLocalProvider

                    @Composable
                    fun MyScreen() {
                        CompositionLocalProvider(
                            DebugConfig provides LookaheadAnimationVisualDebugConfig()
                        ) {
                            MyComposableContent()
                        }
                    }

                    @Composable
                    fun MyComposableContent() {}
                    """,
                ),
                RuntimeStubs,
                AnimationStubs,
                Stubs.Composable,
                Stubs.Color,
            )
            .run()
            .expect(
                """
src/foo/test.kt:11: Error: LocalLookaheadAnimationVisualDebugConfig is disallowed in production code. [DisallowLookaheadAnimationVisualDebug]
                        CompositionLocalProvider(
                        ^
1 error
"""
            )
    }

    @Test
    fun noUsage_isClean() {
        lint()
            .files(
                kotlin(
                    "src/foo/test.kt",
                    """
                    package foo

                    import androidx.compose.runtime.Composable
                    import androidx.compose.runtime.CompositionLocalProvider
                    import androidx.compose.runtime.compositionLocalOf

                    val LocalLookaheadAnimationVisualDebugConfig = compositionLocalOf<Any?> { null }

                    @Composable
                    fun MyScreen() {
                        CompositionLocalProvider(
                            LocalLookaheadAnimationVisualDebugConfig provides null
                        ) {
                            MyComposableContent()
                        }
                    }

                    @Composable
                    fun MyComposableContent() {
                        // Content goes here
                    }
                    """,
                ),
                RuntimeStubs,
                AnimationStubs,
                Stubs.Composable,
                Stubs.Color,
            )
            .run()
            .expectClean()
    }
}
