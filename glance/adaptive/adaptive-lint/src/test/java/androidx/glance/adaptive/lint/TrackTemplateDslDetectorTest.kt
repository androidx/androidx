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

package androidx.glance.adaptive.lint

import com.android.tools.lint.checks.infrastructure.LintDetectorTest
import com.android.tools.lint.checks.infrastructure.TestLintResult
import com.android.tools.lint.detector.api.Detector
import com.android.tools.lint.detector.api.Issue
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

@RunWith(JUnit4::class)
class TrackTemplateDslDetectorTest : LintDetectorTest() {

    override fun getDetector(): Detector = TrackTemplateDslDetector()

    override fun getIssues(): List<Issue> =
        listOf(
            TrackTemplateDslDetector.MISSING_SLOT,
            TrackTemplateDslDetector.DUPLICATE_SLOT,
            TrackTemplateDslDetector.TOO_MANY_SUPPORTING_ITEMS,
        )

    @Test
    fun validTemplates_clean() {
        check(
                """
                fun valid(flag: Boolean) {
                    trackTemplate {
                        smallVisual(ProgressRing(0.5f))
                        primary(AdaptiveText("11,056"))
                        secondary(AdaptiveText("Steps"))
                        supporting {
                            add(AdaptiveText("1"))
                            add(AdaptiveText("2"))
                            add(AdaptiveText("3"))
                        }
                    }
                    trackTemplate {
                        smallVisual(ProgressRing(0.5f))
                        if (flag) primary(AdaptiveText("a")) else primary(AdaptiveText("b"))
                        supporting {
                            if (flag) {
                                add(AdaptiveText("1"))
                                add(AdaptiveText("2"))
                            } else {
                                add(AdaptiveText("3"))
                                add(AdaptiveText("4"))
                            }
                        }
                    }
                }
                """
            )
            .expectClean()
    }

    /**
     * These can fail at runtime, but the detector leaves conditional calls to the runtime checks.
     */
    @Test
    fun conditionalMistakes_notReported() {
        check(
                """
                fun mayFail(flag: Boolean, text: AdaptiveText?, items: List<String>) {
                    trackTemplate {
                        if (flag) primary(AdaptiveText("1"))
                        smallVisual(ProgressRing(0.5f))
                    }
                    trackTemplate {
                        text?.let(::primary)
                        smallVisual(ProgressRing(0.5f))
                    }
                    trackTemplate {
                        primary(AdaptiveText("1"))
                        if (flag) primary(AdaptiveText("2"))
                        smallVisual(ProgressRing(0.5f))
                        supporting { items.forEach { add(AdaptiveText(it)) } }
                    }
                }
                """
            )
            .expectClean()
    }

    /** The detector can't see what the other code sets, so it assumes nothing is missing. */
    @Test
    fun scopePassedToOtherCode_missingSlotNotReported() {
        check(
                """
                fun TrackTemplateScope.fillSlots() {
                    primary(AdaptiveText("1"))
                    smallVisual(ProgressRing(0.5f))
                }

                fun configure(scope: TrackTemplateScope) = scope.fillSlots()

                fun delegates(block: TrackTemplateScope.() -> Unit) {
                    trackTemplate { fillSlots() }
                    trackTemplate { configure(this) }
                    trackTemplate { also { configure(it) } }
                    trackTemplate { block() }
                    trackTemplate { apply(block) }
                    trackTemplate(block)
                    trackTemplate {
                        fun TrackTemplateScope.local() = fillSlots()
                        local()
                    }
                }
                """
            )
            .expectClean()
    }

    @Test
    fun missingSlot_reported() {
        check(
                """
                fun primary(text: String) {}

                fun invalid() {
                    trackTemplate {}
                    trackTemplate { smallVisual(ProgressRing(0.5f)) }
                    trackTemplate {
                        primary("not the slot")
                        smallVisual(ProgressRing(0.5f))
                        supporting { add(AdaptiveText("1")) }
                    }
                    trackTemplate { primary(AdaptiveText("1")) }
                }
                """
            )
            .expect(
                """
                src/com/example/test.kt:11: Error: trackTemplate must set primary and smallVisual [MissingTrackTemplateSlot]
                    trackTemplate {}
                    ~~~~~~~~~~~~~
                src/com/example/test.kt:12: Error: trackTemplate must set primary [MissingTrackTemplateSlot]
                    trackTemplate { smallVisual(ProgressRing(0.5f)) }
                    ~~~~~~~~~~~~~
                src/com/example/test.kt:13: Error: trackTemplate must set primary [MissingTrackTemplateSlot]
                    trackTemplate {
                    ~~~~~~~~~~~~~
                src/com/example/test.kt:18: Error: trackTemplate must set smallVisual [MissingTrackTemplateSlot]
                    trackTemplate { primary(AdaptiveText("1")) }
                    ~~~~~~~~~~~~~
                4 errors
                """
                    .trimIndent()
            )
    }

    @Test
    fun duplicateSlot_reported() {
        check(
                """
                fun invalid() {
                    trackTemplate {
                        primary(AdaptiveText("1"))
                        smallVisual(ProgressRing(0.5f))
                        supporting {}
                        primary(AdaptiveText("2"))
                        supporting {}
                    }
                }
                """
            )
            .expect(
                """
                src/com/example/test.kt:13: Error: primary can only be set once per trackTemplate [DuplicateTrackTemplateSlot]
                        primary(AdaptiveText("2"))
                        ~~~~~~~
                src/com/example/test.kt:14: Error: supporting can only be set once per trackTemplate [DuplicateTrackTemplateSlot]
                        supporting {}
                        ~~~~~~~~~~
                2 errors
                """
                    .trimIndent()
            )
    }

    @Test
    fun tooManySupportingItems_reported() {
        check(
                """
                fun invalid() {
                    trackTemplate {
                        primary(AdaptiveText("1"))
                        smallVisual(ProgressRing(0.5f))
                        supporting {
                            add(AdaptiveText("1"))
                            add(AdaptiveStatusTag("2"))
                            add(AdaptiveText("3"))
                            add(AdaptiveText("4"))
                            add(AdaptiveText("5"))
                        }
                    }
                }
                """
            )
            .expect(
                """
                src/com/example/test.kt:16: Error: supporting accepts at most 3 items [TooManyTrackTemplateSupportingItems]
                            add(AdaptiveText("4"))
                            ~~~
                1 error
                """
                    .trimIndent()
            )
    }

    private fun check(source: String): TestLintResult =
        lint()
            .files(
                TEMPLATES_STUB,
                TRACK_STUB,
                kotlin(
                    """
                    package com.example

                    import androidx.glance.adaptive.core.templates.AdaptiveStatusTag
                    import androidx.glance.adaptive.core.templates.AdaptiveText
                    import androidx.glance.adaptive.core.templates.ProgressRing
                    import androidx.glance.adaptive.core.templates.track.TrackTemplateScope
                    import androidx.glance.adaptive.core.templates.track.trackTemplate

                    """
                        .trimIndent() + source.trimIndent()
                ),
            )
            .run()

    private companion object {
        val TEMPLATES_STUB =
            kotlin(
                    """
                    package androidx.glance.adaptive.core.templates

                    @DslMarker annotation class GlanceAdaptiveDsl

                    class AdaptiveText(val text: String)
                    class AdaptiveStatusTag(val label: String)
                    class ProgressRing(val progress: Float)

                    @GlanceAdaptiveDsl
                    class SupportingScope {
                        fun add(text: AdaptiveText) {}
                        fun add(tag: AdaptiveStatusTag) {}
                    }
                    """
                )
                .indented()

        val TRACK_STUB =
            kotlin(
                    """
                    package androidx.glance.adaptive.core.templates.track

                    import androidx.glance.adaptive.core.templates.*

                    class TrackTemplate

                    fun trackTemplate(block: TrackTemplateScope.() -> Unit) = TrackTemplate()

                    @GlanceAdaptiveDsl
                    class TrackTemplateScope {
                        fun primary(text: AdaptiveText) {}
                        fun secondary(text: AdaptiveText) {}
                        fun smallVisual(visual: ProgressRing) {}
                        fun supporting(block: SupportingScope.() -> Unit) {}
                    }
                    """
                )
                .indented()
    }
}
