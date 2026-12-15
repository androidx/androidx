/*
 * Copyright 2026 The Android Open Source Project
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

@file:Suppress("UnstableApiUsage")

package androidx.compose.animation.lint

import androidx.compose.lint.test.Stubs
import com.android.tools.lint.checks.infrastructure.LintDetectorTest
import com.android.tools.lint.detector.api.Detector
import com.android.tools.lint.detector.api.Issue
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

@RunWith(JUnit4::class)
class HoldSizeModifierOrderDetectorTest : LintDetectorTest() {
    override fun getDetector(): Detector = HoldSizeModifierOrderDetector()

    override fun getIssues(): MutableList<Issue> =
        mutableListOf(HoldSizeModifierOrderDetector.HoldSizeModifierOrder)

    private val HoldSizeStub =
        kotlin(
                "src/androidx/compose/foundation/layout/HoldSize.kt",
                """
                package androidx.compose.foundation.layout

                import androidx.compose.ui.Modifier

                fun Modifier.holdSize(enabled: Boolean): Modifier = this

                fun Modifier.padding(all: Int): Modifier = this
                """,
            )
            .indented()

    private val AnimationStubs =
        kotlin(
                "src/androidx/compose/animation/SharedTransitionScope.kt",
                """
                package androidx.compose.animation

                import androidx.compose.ui.Modifier

                interface AnimatedVisibilityScope
                class SharedContentState

                interface SharedTransitionScope {
                    fun Modifier.sharedElement(
                        sharedContentState: SharedContentState,
                        animatedVisibilityScope: AnimatedVisibilityScope,
                    ): Modifier = this

                    fun Modifier.sharedBounds(
                        sharedContentState: SharedContentState,
                        animatedVisibilityScope: AnimatedVisibilityScope,
                    ): Modifier = this

                    fun Modifier.sharedElementWithCallerManagedVisibility(
                        sharedContentState: SharedContentState,
                        visible: Boolean,
                    ): Modifier = this
                }

                fun Modifier.animateBounds(lookaheadScope: Any): Modifier = this

                fun Modifier.animateContentSize(): Modifier = this
                """,
            )
            .indented()

    @Test
    fun holdSizeBeforeSharedElement_warnsWithQuickFix() {
        lint()
            .files(
                kotlin(
                        "src/foo/Test.kt",
                        """
                        package foo

                        import androidx.compose.animation.AnimatedVisibilityScope
                        import androidx.compose.animation.SharedContentState
                        import androidx.compose.animation.SharedTransitionScope
                        import androidx.compose.foundation.layout.holdSize
                        import androidx.compose.ui.Modifier

                        fun SharedTransitionScope.test(
                            state: SharedContentState,
                            scope: AnimatedVisibilityScope,
                            isOwner: Boolean,
                        ): Modifier =
                            Modifier
                                .holdSize(enabled = !isOwner)
                                .sharedElement(state, scope)
                        """,
                    )
                    .indented(),
                HoldSizeStub,
                AnimationStubs,
                Stubs.Modifier,
            )
            .run()
            .expect(
                """
src/foo/Test.kt:15: Warning: Modifier.holdSize should be placed after sharedElement so animated bounds are not clamped. [HoldSizeModifierOrder]
        .holdSize(enabled = !isOwner)
         ~~~~~~~~~~~~~~~~~~~~~~~~~~~~
0 errors, 1 warning
"""
            )
            .expectFixDiffs(
                """
Fix for src/foo/Test.kt line 15: Move `holdSize` after `sharedElement`:
@@ -15,2 +15,2 @@
-        .holdSize(enabled = !isOwner)
-        .sharedElement(state, scope)
+        .sharedElement(state, scope)
+        .holdSize(enabled = !isOwner)
"""
            )
    }

    @Test
    fun holdSizeBeforeIntermediateAndSharedBounds_warnsWithQuickFix() {
        lint()
            .files(
                kotlin(
                        "src/foo/Test.kt",
                        """
                        package foo

                        import androidx.compose.animation.AnimatedVisibilityScope
                        import androidx.compose.animation.SharedContentState
                        import androidx.compose.animation.SharedTransitionScope
                        import androidx.compose.foundation.layout.padding
                        import androidx.compose.foundation.layout.holdSize
                        import androidx.compose.ui.Modifier

                        fun SharedTransitionScope.test(
                            state: SharedContentState,
                            scope: AnimatedVisibilityScope,
                            isOwner: Boolean,
                        ): Modifier =
                            Modifier.holdSize(!isOwner).padding(8).sharedBounds(state, scope)
                        """,
                    )
                    .indented(),
                HoldSizeStub,
                AnimationStubs,
                Stubs.Modifier,
            )
            .run()
            .expect(
                """
src/foo/Test.kt:15: Warning: Modifier.holdSize should be placed after sharedBounds so animated bounds are not clamped. [HoldSizeModifierOrder]
    Modifier.holdSize(!isOwner).padding(8).sharedBounds(state, scope)
             ~~~~~~~~~~~~~~~~~~
0 errors, 1 warning
"""
            )
            .expectFixDiffs(
                """
Fix for src/foo/Test.kt line 15: Move `holdSize` after `sharedBounds`:
@@ -15 +15 @@
-    Modifier.holdSize(!isOwner).padding(8).sharedBounds(state, scope)
+    Modifier.padding(8).sharedBounds(state, scope).holdSize(!isOwner)
"""
            )
    }

    @Test
    fun holdSizeBeforeCallerManagedVisibility_warnsWithQuickFix() {
        lint()
            .files(
                kotlin(
                        "src/foo/Test.kt",
                        """
                        package foo

                        import androidx.compose.animation.SharedContentState
                        import androidx.compose.animation.SharedTransitionScope
                        import androidx.compose.foundation.layout.holdSize
                        import androidx.compose.ui.Modifier

                        fun SharedTransitionScope.test(
                            state: SharedContentState,
                            visible: Boolean,
                        ): Modifier =
                            Modifier
                                .holdSize(enabled = !visible)
                                .sharedElementWithCallerManagedVisibility(state, visible)
                        """,
                    )
                    .indented(),
                HoldSizeStub,
                AnimationStubs,
                Stubs.Modifier,
            )
            .run()
            .expect(
                """
src/foo/Test.kt:13: Warning: Modifier.holdSize should be placed after sharedElementWithCallerManagedVisibility so animated bounds are not clamped. [HoldSizeModifierOrder]
        .holdSize(enabled = !visible)
         ~~~~~~~~~~~~~~~~~~~~~~~~~~~~
0 errors, 1 warning
"""
            )
            .expectFixDiffs(
                """
Fix for src/foo/Test.kt line 13: Move `holdSize` after `sharedElementWithCallerManagedVisibility`:
@@ -13,2 +13,2 @@
-        .holdSize(enabled = !visible)
-        .sharedElementWithCallerManagedVisibility(state, visible)
+        .sharedElementWithCallerManagedVisibility(state, visible)
+        .holdSize(enabled = !visible)
"""
            )
    }

    @Test
    fun holdSizeBeforeAnimateBounds_warnsWithQuickFix() {
        lint()
            .files(
                kotlin(
                        "src/foo/Test.kt",
                        """
                        package foo

                        import androidx.compose.animation.animateBounds
                        import androidx.compose.foundation.layout.holdSize
                        import androidx.compose.ui.Modifier

                        fun test(scope: Any, isOwner: Boolean): Modifier =
                            Modifier.holdSize(!isOwner).animateBounds(scope)
                        """,
                    )
                    .indented(),
                HoldSizeStub,
                AnimationStubs,
                Stubs.Modifier,
            )
            .run()
            .expect(
                """
src/foo/Test.kt:8: Warning: Modifier.holdSize should be placed after animateBounds so animated bounds are not clamped. [HoldSizeModifierOrder]
    Modifier.holdSize(!isOwner).animateBounds(scope)
             ~~~~~~~~~~~~~~~~~~
0 errors, 1 warning
"""
            )
            .expectFixDiffs(
                """
Fix for src/foo/Test.kt line 8: Move `holdSize` after `animateBounds`:
@@ -8 +8 @@
-    Modifier.holdSize(!isOwner).animateBounds(scope)
+    Modifier.animateBounds(scope).holdSize(!isOwner)
"""
            )
    }

    @Test
    fun holdSizeBeforeAnimateContentSize_warnsWithQuickFix() {
        lint()
            .files(
                kotlin(
                        "src/foo/Test.kt",
                        """
                        package foo

                        import androidx.compose.animation.animateContentSize
                        import androidx.compose.foundation.layout.holdSize
                        import androidx.compose.ui.Modifier

                        fun test(isOwner: Boolean): Modifier =
                            Modifier.holdSize(!isOwner).animateContentSize()
                        """,
                    )
                    .indented(),
                HoldSizeStub,
                AnimationStubs,
                Stubs.Modifier,
            )
            .run()
            .expect(
                """
src/foo/Test.kt:8: Warning: Modifier.holdSize should be placed after animateContentSize so animated sizes are not clamped. [HoldSizeModifierOrder]
    Modifier.holdSize(!isOwner).animateContentSize()
             ~~~~~~~~~~~~~~~~~~
0 errors, 1 warning
"""
            )
            .expectFixDiffs(
                """
Fix for src/foo/Test.kt line 8: Move `holdSize` after `animateContentSize`:
@@ -8 +8 @@
-    Modifier.holdSize(!isOwner).animateContentSize()
+    Modifier.animateContentSize().holdSize(!isOwner)
"""
            )
    }

    @Test
    fun holdSizeBeforeMultipleAnimatingModifiers_movesAfterLast() {
        lint()
            .files(
                kotlin(
                        "src/foo/Test.kt",
                        """
                        package foo

                        import androidx.compose.animation.AnimatedVisibilityScope
                        import androidx.compose.animation.SharedContentState
                        import androidx.compose.animation.SharedTransitionScope
                        import androidx.compose.animation.animateBounds
                        import androidx.compose.foundation.layout.holdSize
                        import androidx.compose.ui.Modifier

                        fun SharedTransitionScope.test(
                            state: SharedContentState,
                            scope: AnimatedVisibilityScope,
                            isOwner: Boolean,
                        ): Modifier =
                            Modifier
                                .holdSize(!isOwner)
                                .sharedElement(state, scope)
                                .animateBounds(scope)
                        """,
                    )
                    .indented(),
                HoldSizeStub,
                AnimationStubs,
                Stubs.Modifier,
            )
            .run()
            .expect(
                """
src/foo/Test.kt:16: Warning: Modifier.holdSize should be placed after animateBounds so animated bounds are not clamped. [HoldSizeModifierOrder]
        .holdSize(!isOwner)
         ~~~~~~~~~~~~~~~~~~
0 errors, 1 warning
"""
            )
            .expectFixDiffs(
                """
Fix for src/foo/Test.kt line 16: Move `holdSize` after `animateBounds`:
@@ -16 +15,0 @@
-        .holdSize(!isOwner)
@@ -18 +17,2 @@
-        .animateBounds(scope)
+        .animateBounds(scope)
+        .holdSize(!isOwner)
"""
            )
    }

    @Test
    fun holdSizeBeforeThenSharedElement_warnsWithoutQuickFix() {
        lint()
            .files(
                kotlin(
                        "src/foo/Test.kt",
                        """
                        package foo

                        import androidx.compose.animation.AnimatedVisibilityScope
                        import androidx.compose.animation.SharedContentState
                        import androidx.compose.animation.SharedTransitionScope
                        import androidx.compose.foundation.layout.holdSize
                        import androidx.compose.ui.Modifier

                        fun SharedTransitionScope.test(
                            state: SharedContentState,
                            scope: AnimatedVisibilityScope,
                            isOwner: Boolean,
                        ): Modifier =
                            Modifier
                                .holdSize(!isOwner)
                                .then(Modifier.sharedElement(state, scope))
                        """,
                    )
                    .indented(),
                HoldSizeStub,
                AnimationStubs,
                Stubs.Modifier,
            )
            .run()
            .expect(
                """
src/foo/Test.kt:15: Warning: Modifier.holdSize should be placed after sharedElement so animated bounds are not clamped. [HoldSizeModifierOrder]
        .holdSize(!isOwner)
         ~~~~~~~~~~~~~~~~~~
0 errors, 1 warning
"""
            )
            .expectFixDiffs("")
    }

    @Test
    fun holdSizeBeforeInfixThenSharedElement_warnsWithoutQuickFix() {
        lint()
            .files(
                kotlin(
                        "src/foo/Test.kt",
                        """
                        package foo

                        import androidx.compose.animation.AnimatedVisibilityScope
                        import androidx.compose.animation.SharedContentState
                        import androidx.compose.animation.SharedTransitionScope
                        import androidx.compose.foundation.layout.padding
                        import androidx.compose.foundation.layout.holdSize
                        import androidx.compose.ui.Modifier

                        fun SharedTransitionScope.test(
                            state: SharedContentState,
                            scope: AnimatedVisibilityScope,
                            isOwner: Boolean,
                        ): Modifier =
                            Modifier.padding(8) then
                                Modifier.holdSize(!isOwner) then
                                (Modifier.padding(8) then Modifier.sharedElement(state, scope))
                        """,
                    )
                    .indented(),
                HoldSizeStub,
                AnimationStubs,
                Stubs.Modifier,
            )
            .run()
            .expect(
                """
src/foo/Test.kt:16: Warning: Modifier.holdSize should be placed after sharedElement so animated bounds are not clamped. [HoldSizeModifierOrder]
        Modifier.holdSize(!isOwner) then
                 ~~~~~~~~~~~~~~~~~~
0 errors, 1 warning
"""
            )
            .expectFixDiffs("")
    }

    @Test
    fun holdSizeInsideDotThenBeforeSharedElement_warnsWithoutQuickFix() {
        lint()
            .files(
                kotlin(
                        "src/foo/Test.kt",
                        """
                        package foo

                        import androidx.compose.animation.AnimatedVisibilityScope
                        import androidx.compose.animation.SharedContentState
                        import androidx.compose.animation.SharedTransitionScope
                        import androidx.compose.foundation.layout.padding
                        import androidx.compose.foundation.layout.holdSize
                        import androidx.compose.ui.Modifier

                        fun SharedTransitionScope.test(
                            state: SharedContentState,
                            scope: AnimatedVisibilityScope,
                            isOwner: Boolean,
                        ): Modifier =
                            Modifier.padding(8)
                                .then(Modifier.holdSize(!isOwner))
                                .sharedElement(state, scope)
                        """,
                    )
                    .indented(),
                HoldSizeStub,
                AnimationStubs,
                Stubs.Modifier,
            )
            .run()
            .expect(
                """
src/foo/Test.kt:16: Warning: Modifier.holdSize should be placed after sharedElement so animated bounds are not clamped. [HoldSizeModifierOrder]
        .then(Modifier.holdSize(!isOwner))
                       ~~~~~~~~~~~~~~~~~~
0 errors, 1 warning
"""
            )
            .expectFixDiffs("")
    }

    @Test
    fun holdSizeInInfixThenBeforeDotSharedElement_warnsWithoutQuickFix() {
        lint()
            .files(
                kotlin(
                        "src/foo/Test.kt",
                        """
                        package foo

                        import androidx.compose.animation.AnimatedVisibilityScope
                        import androidx.compose.animation.SharedContentState
                        import androidx.compose.animation.SharedTransitionScope
                        import androidx.compose.foundation.layout.padding
                        import androidx.compose.foundation.layout.holdSize
                        import androidx.compose.ui.Modifier

                        fun SharedTransitionScope.test(
                            state: SharedContentState,
                            scope: AnimatedVisibilityScope,
                            isOwner: Boolean,
                        ): Modifier =
                            (Modifier.padding(8) then Modifier.holdSize(!isOwner))
                                .sharedElement(state, scope)
                        """,
                    )
                    .indented(),
                HoldSizeStub,
                AnimationStubs,
                Stubs.Modifier,
            )
            .run()
            .expect(
                """
src/foo/Test.kt:15: Warning: Modifier.holdSize should be placed after sharedElement so animated bounds are not clamped. [HoldSizeModifierOrder]
    (Modifier.padding(8) then Modifier.holdSize(!isOwner))
                                       ~~~~~~~~~~~~~~~~~~
0 errors, 1 warning
"""
            )
            .expectFixDiffs("")
    }

    @Test
    fun holdSizeBeforeSafeCallSharedElement_warnsWithoutQuickFix() {
        lint()
            .files(
                kotlin(
                        "src/foo/Test.kt",
                        """
                        package foo

                        import androidx.compose.animation.AnimatedVisibilityScope
                        import androidx.compose.animation.SharedContentState
                        import androidx.compose.animation.SharedTransitionScope
                        import androidx.compose.foundation.layout.holdSize
                        import androidx.compose.ui.Modifier

                        fun SharedTransitionScope.test(
                            state: SharedContentState,
                            scope: AnimatedVisibilityScope,
                            isOwner: Boolean,
                            cond: Boolean,
                        ): Modifier? =
                            Modifier
                                .holdSize(!isOwner)
                                .takeIf { cond }
                                ?.sharedElement(state, scope)
                        """,
                    )
                    .indented(),
                HoldSizeStub,
                AnimationStubs,
                Stubs.Modifier,
            )
            .run()
            .expect(
                """
src/foo/Test.kt:16: Warning: Modifier.holdSize should be placed after sharedElement so animated bounds are not clamped. [HoldSizeModifierOrder]
        .holdSize(!isOwner)
         ~~~~~~~~~~~~~~~~~~
0 errors, 1 warning
"""
            )
            .expectFixDiffs("")
    }

    @Test
    fun holdSizeBeforeScopeFunctions_preservesSemantics() {
        lint()
            .files(
                kotlin(
                        "src/foo/Test.kt",
                        """
                        package foo

                        import androidx.compose.animation.AnimatedVisibilityScope
                        import androidx.compose.animation.SharedContentState
                        import androidx.compose.animation.SharedTransitionScope
                        import androidx.compose.foundation.layout.padding
                        import androidx.compose.foundation.layout.holdSize
                        import androidx.compose.ui.Modifier

                        fun SharedTransitionScope.test(
                            state: SharedContentState,
                            scope: AnimatedVisibilityScope,
                            isOwner: Boolean,
                            cond: Boolean,
                        ) {
                            Modifier
                                .holdSize(!isOwner)
                                .also { }
                                .sharedElement(state, scope)
                            Modifier
                                .holdSize(!isOwner)
                                .let { if (cond) it.padding(8) else Modifier }
                                .sharedElement(state, scope)
                            Modifier
                                .holdSize(!isOwner)
                                .then(
                                    Modifier.sharedElement(state, scope).let { Modifier.padding(8) }
                                )
                        }
                        """,
                    )
                    .indented(),
                HoldSizeStub,
                AnimationStubs,
                Stubs.Modifier,
            )
            .run()
            .expect(
                """
src/foo/Test.kt:17: Warning: Modifier.holdSize should be placed after sharedElement so animated bounds are not clamped. [HoldSizeModifierOrder]
        .holdSize(!isOwner)
         ~~~~~~~~~~~~~~~~~~
0 errors, 1 warning
"""
            )
            .expectFixDiffs("")
    }

    @Test
    fun holdSizeWithImplicitReceiverBeforeSharedElement_warnsWithoutQuickFix() {
        lint()
            .files(
                kotlin(
                        "src/foo/Test.kt",
                        """
                        package foo

                        import androidx.compose.animation.AnimatedVisibilityScope
                        import androidx.compose.animation.SharedContentState
                        import androidx.compose.animation.SharedTransitionScope
                        import androidx.compose.foundation.layout.holdSize
                        import androidx.compose.ui.Modifier

                        fun SharedTransitionScope.test(
                            modifier: Modifier,
                            state: SharedContentState,
                            scope: AnimatedVisibilityScope,
                            isOwner: Boolean,
                        ): Modifier = with(modifier) {
                            holdSize(!isOwner).sharedElement(state, scope)
                        }
                        """,
                    )
                    .indented(),
                HoldSizeStub,
                AnimationStubs,
                Stubs.Modifier,
            )
            .run()
            .expect(
                """
src/foo/Test.kt:15: Warning: Modifier.holdSize should be placed after sharedElement so animated bounds are not clamped. [HoldSizeModifierOrder]
    holdSize(!isOwner).sharedElement(state, scope)
    ~~~~~~~~~~~~~~~~~~
0 errors, 1 warning
"""
            )
            .expectFixDiffs("")
    }

    @Test
    fun holdSizeDirectlyOnSafeCallBeforeSharedElement_warnsWithoutQuickFix() {
        lint()
            .files(
                kotlin(
                        "src/foo/Test.kt",
                        """
                        package foo

                        import androidx.compose.animation.AnimatedVisibilityScope
                        import androidx.compose.animation.SharedContentState
                        import androidx.compose.animation.SharedTransitionScope
                        import androidx.compose.foundation.layout.holdSize
                        import androidx.compose.ui.Modifier

                        fun SharedTransitionScope.test(
                            modifier: Modifier?,
                            state: SharedContentState,
                            scope: AnimatedVisibilityScope,
                            isOwner: Boolean,
                        ): Modifier? =
                            modifier
                                ?.holdSize(!isOwner)
                                ?.sharedElement(state, scope)
                        """,
                    )
                    .indented(),
                HoldSizeStub,
                AnimationStubs,
                Stubs.Modifier,
            )
            .run()
            .expect(
                """
src/foo/Test.kt:16: Warning: Modifier.holdSize should be placed after sharedElement so animated bounds are not clamped. [HoldSizeModifierOrder]
        ?.holdSize(!isOwner)
          ~~~~~~~~~~~~~~~~~~
0 errors, 1 warning
"""
            )
            .expectFixDiffs("")
    }

    @Test
    fun holdSizeAfterSharedElementOrStandalone_clean() {
        lint()
            .files(
                kotlin(
                        "src/foo/Test.kt",
                        """
                        package foo

                        import androidx.compose.animation.AnimatedVisibilityScope
                        import androidx.compose.animation.SharedContentState
                        import androidx.compose.animation.SharedTransitionScope
                        import androidx.compose.animation.animateBounds
                        import androidx.compose.animation.animateContentSize
                        import androidx.compose.foundation.layout.holdSize
                        import androidx.compose.foundation.layout.padding
                        import androidx.compose.ui.Modifier

                        fun SharedTransitionScope.test(
                            state: SharedContentState,
                            scope: AnimatedVisibilityScope,
                            isOwner: Boolean,
                        ) {
                            Modifier.sharedElement(state, scope).holdSize(enabled = !isOwner)
                            Modifier.sharedBounds(state, scope).padding(8).holdSize(!isOwner)
                            Modifier
                                .sharedElementWithCallerManagedVisibility(state, isOwner)
                                .holdSize(!isOwner)
                            Modifier.animateBounds(scope).holdSize(!isOwner)
                            Modifier.animateContentSize().holdSize(!isOwner)
                            Modifier.padding(8).holdSize(!isOwner)
                        }
                        """,
                    )
                    .indented(),
                HoldSizeStub,
                AnimationStubs,
                Stubs.Modifier,
            )
            .run()
            .expectClean()
    }

    @Test
    fun unrelatedHoldSizeOrSharedElement_clean() {
        lint()
            .files(
                kotlin(
                        "src/foo/Test.kt",
                        """
                        package foo

                        import androidx.compose.animation.AnimatedVisibilityScope
                        import androidx.compose.animation.SharedContentState
                        import androidx.compose.animation.SharedTransitionScope
                        import androidx.compose.foundation.layout.holdSize
                        import androidx.compose.ui.Modifier

                        fun Modifier.sharedElement(): Modifier = this

                        object Custom {
                            fun Modifier.holdSize(enabled: Boolean): Modifier = this
                        }

                        fun SharedTransitionScope.test(
                            state: SharedContentState,
                            scope: AnimatedVisibilityScope,
                            isOwner: Boolean,
                        ) {
                            Modifier.holdSize(!isOwner).sharedElement()
                            with(Custom) {
                                Modifier.holdSize(!isOwner).sharedElement(state, scope)
                            }
                        }
                        """,
                    )
                    .indented(),
                HoldSizeStub,
                AnimationStubs,
                Stubs.Modifier,
            )
            .run()
            .expectClean()
    }
}
