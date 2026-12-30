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

package androidx.glance.adaptive.core.templates.track

import android.app.Activity
import androidx.glance.adaptive.core.action.GlanceAdaptiveAction
import androidx.glance.adaptive.core.templates.AdaptiveIcon
import androidx.glance.adaptive.core.templates.AdaptiveStatusTag
import androidx.glance.adaptive.core.templates.AdaptiveText
import androidx.glance.adaptive.core.templates.BarChart
import androidx.glance.adaptive.core.templates.ChartBar
import androidx.glance.adaptive.core.templates.ChartLabel
import androidx.glance.adaptive.core.templates.ProgressRing
import androidx.glance.adaptive.core.templates.SupportingScope
import com.google.common.truth.Truth.assertThat
import kotlin.test.assertFailsWith
import org.junit.Test

class TrackTemplateScopeTest {

    @Test
    fun trackTemplate_fullDsl_populatesAllSlotsAndComponents() {
        val stepsIcon = AdaptiveIcon.fromResource(101)
        val arrowUpIcon = AdaptiveIcon.fromResource(102)
        val weeklySteps =
            listOf(
                ChartBar(0.65f, "M"),
                ChartBar(1.0f, "T", isEmphasized = true),
                ChartBar(0.80f, "W"),
                ChartBar(1.0f, "T"),
                ChartBar(0.45f, "F"),
                ChartBar(1.0f, "S"),
                ChartBar(0.55f, "S"),
            )

        val customAction = GlanceAdaptiveAction.LaunchAction<TestActivity>()
        val template = trackTemplate {
            smallVisual(ProgressRing(progress = 0.55f, icon = stepsIcon))
            primary(AdaptiveText("11,056", redactedText = "--"))
            secondary(AdaptiveText("Steps"))
            heroVisual(
                BarChart(
                    bars = weeklySteps,
                    startLabel = ChartLabel(AdaptiveText("7 Day Avg", redactedText = "Avg")),
                    endLabel =
                        ChartLabel(AdaptiveText("13,843", redactedText = "--"), icon = arrowUpIcon),
                )
            )
            supporting {
                add(AdaptiveText("55%"))
                add(AdaptiveText("3,118 to go", redactedText = "--"))
                add(AdaptiveStatusTag("Z2"))
            }
            action(customAction)
        }

        assertThat(template.smallVisual).isEqualTo(ProgressRing(progress = 0.55f, icon = stepsIcon))
        assertThat(template.primary).isEqualTo(AdaptiveText("11,056", redactedText = "--"))
        assertThat(template.secondary).isEqualTo(AdaptiveText("Steps"))

        val hero = template.heroVisual as BarChart
        assertThat(hero.bars).isEqualTo(weeklySteps)
        assertThat(hero.startLabel)
            .isEqualTo(ChartLabel(AdaptiveText("7 Day Avg", redactedText = "Avg")))
        assertThat(hero.endLabel)
            .isEqualTo(ChartLabel(AdaptiveText("13,843", redactedText = "--"), icon = arrowUpIcon))

        assertThat(template.supporting)
            .containsExactly(
                AdaptiveText("55%"),
                AdaptiveText("3,118 to go", redactedText = "--"),
                AdaptiveStatusTag("Z2"),
            )
            .inOrder()
        assertThat(template.action).isEqualTo(customAction)
    }

    @Test
    fun trackTemplate_requiredSlotsOnly_succeeds() {
        val template = trackTemplate {
            smallVisual(ProgressRing(0.5f))
            primary(AdaptiveText("11,056"))
        }

        assertThat(template.smallVisual).isEqualTo(ProgressRing(0.5f))
        assertThat(template.primary).isEqualTo(AdaptiveText("11,056"))
        assertThat(template.secondary).isNull()
        assertThat(template.heroVisual).isNull()
        assertThat(template.supporting).isEmpty()
        assertThat(template.action).isNull()
    }

    @Test
    fun smallVisual_preservesOverflowProgressRingAndAdaptiveIcon() {
        val ring = ProgressRing(1.25f, AdaptiveIcon.fromResource(7))
        val withRing = trackTemplate {
            primary(AdaptiveText("12,500"))
            smallVisual(ring)
        }
        assertThat(withRing.smallVisual).isEqualTo(ring)
        assertThat((withRing.smallVisual as ProgressRing).progress).isEqualTo(1.25f)

        val icon = AdaptiveIcon.fromResource(9)
        val withIcon = trackTemplate {
            primary(AdaptiveText("12,500"))
            smallVisual(icon)
        }
        assertThat(withIcon.smallVisual).isEqualTo(icon)
    }

    @Test
    fun heroVisual_preservesBarChartAndSparseLabels() {
        val bars = listOf(ChartBar(0.3f, "Mon"), ChartBar(0.6f, isEmphasized = true))
        val template = trackTemplate {
            primary(AdaptiveText("42m"))
            smallVisual(ProgressRing(0.5f))
            heroVisual(BarChart(bars = bars))
        }

        val hero = template.heroVisual as BarChart
        assertThat(hero.bars).containsExactlyElementsIn(bars).inOrder()
        assertThat(hero.startLabel).isNull()
        assertThat(hero.endLabel).isNull()
    }

    @Test
    fun supporting_allowsEmptyBlockAndInlineControlFlow() {
        val empty = trackTemplate {
            primary(AdaptiveText("100"))
            smallVisual(ProgressRing(0.5f))
            supporting {}
        }
        assertThat(empty.supporting).isEmpty()

        val showHero = false
        val showTag = true
        val labels = listOf("55%", "3,118 to go")
        val dynamic = trackTemplate {
            primary(AdaptiveText("11,056"))
            smallVisual(ProgressRing(0.5f))
            if (showHero) heroVisual(BarChart(listOf(ChartBar(0.2f), ChartBar(0.8f))))
            supporting {
                for (label in labels) add(AdaptiveText(label))
                if (showTag) add(AdaptiveStatusTag("Z2"))
            }
        }
        assertThat(dynamic.heroVisual).isNull()
        assertThat(dynamic.supporting)
            .containsExactly(
                AdaptiveText("55%"),
                AdaptiveText("3,118 to go"),
                AdaptiveStatusTag("Z2"),
            )
            .inOrder()
    }

    @Test
    fun trackTemplate_missingPrimary_throwsIllegalArgumentException() {
        val emptyError = assertFailsWith<IllegalArgumentException> { trackTemplate {} }
        assertThat(emptyError.message).contains("primary")
        assertThat(emptyError.message).contains("smallVisual")

        val noPrimaryError =
            assertFailsWith<IllegalArgumentException> {
                trackTemplate {
                    smallVisual(ProgressRing(0.5f))
                    secondary(AdaptiveText("Steps"))
                }
            }
        assertThat(noPrimaryError.message).contains("primary")
        assertThat(noPrimaryError.message).doesNotContain("smallVisual")
    }

    @Test
    fun trackTemplate_missingSmallVisual_throwsIllegalArgumentException() {
        val error =
            assertFailsWith<IllegalArgumentException> {
                trackTemplate {
                    primary(AdaptiveText("11,056"))
                    heroVisual(BarChart(listOf(ChartBar(0.2f), ChartBar(0.8f))))
                }
            }
        assertThat(error.message).contains("smallVisual")
        assertThat(error.message).doesNotContain("primary")
    }

    @Test
    fun trackTemplate_moreThanThreeSupportingItems_throwsIllegalArgumentException() {
        val error =
            assertFailsWith<IllegalArgumentException> {
                trackTemplate {
                    primary(AdaptiveText("11,056"))
                    smallVisual(ProgressRing(0.5f))
                    supporting {
                        add(AdaptiveText("1"))
                        add(AdaptiveText("2"))
                        add(AdaptiveText("3"))
                        add(AdaptiveStatusTag("4"))
                    }
                }
            }

        assertThat(error.message).contains("at most 3 supporting items")
    }

    @Test
    fun duplicateSlots_throwIllegalStateException() {
        assertFailsWith<IllegalStateException> {
            trackTemplate {
                primary(AdaptiveText("1"))
                smallVisual(ProgressRing(0.5f))
                primary(AdaptiveText("2"))
            }
        }
        assertFailsWith<IllegalStateException> {
            trackTemplate {
                primary(AdaptiveText("1"))
                smallVisual(ProgressRing(0.5f))
                secondary(AdaptiveText("A"))
                secondary(AdaptiveText("B"))
            }
        }
        assertFailsWith<IllegalStateException> {
            trackTemplate {
                primary(AdaptiveText("1"))
                smallVisual(ProgressRing(0.4f))
                smallVisual(AdaptiveIcon.fromResource(1))
            }
        }
        assertFailsWith<IllegalStateException> {
            trackTemplate {
                primary(AdaptiveText("1"))
                smallVisual(ProgressRing(0.5f))
                heroVisual(BarChart(listOf(ChartBar(0.2f), ChartBar(0.8f))))
                heroVisual(BarChart(listOf(ChartBar(0.3f), ChartBar(0.7f))))
            }
        }
        assertFailsWith<IllegalStateException> {
            trackTemplate {
                primary(AdaptiveText("1"))
                smallVisual(ProgressRing(0.5f))
                action(GlanceAdaptiveAction.OpenAppAction)
                action(GlanceAdaptiveAction.LaunchAction<TestActivity>())
            }
        }

        // An empty first block still counts as a call.
        var secondRan = false
        assertFailsWith<IllegalStateException> {
            trackTemplate {
                primary(AdaptiveText("1"))
                smallVisual(ProgressRing(0.5f))
                supporting {}
                supporting {
                    secondRan = true
                    add(AdaptiveText("late"))
                }
            }
        }
        assertThat(secondRan).isFalse()

        assertFailsWith<IllegalStateException> {
            trackTemplate {
                primary(AdaptiveText("1"))
                smallVisual(ProgressRing(0.5f))
                supporting {}
                supporting {}
            }
        }
        assertFailsWith<IllegalStateException> {
            trackTemplate {
                primary(AdaptiveText("1"))
                smallVisual(ProgressRing(0.5f))
                supporting { add(AdaptiveText("55%")) }
                supporting {}
            }
        }

        var reentrantRan = false
        val reentrantCaught = trackTemplate {
            primary(AdaptiveText("1"))
            smallVisual(ProgressRing(0.5f))
            supporting {
                add(AdaptiveText("outer"))
                assertFailsWith<IllegalStateException> {
                    this@trackTemplate.supporting {
                        reentrantRan = true
                        add(AdaptiveText("inner"))
                    }
                }
            }
        }
        assertThat(reentrantRan).isFalse()
        assertThat(reentrantCaught.supporting).containsExactly(AdaptiveText("outer"))
    }

    @Test
    fun supporting_whenBlockThrows_closesScopeWithoutHalfCommitting() {
        lateinit var leaked: SupportingScope
        val template = trackTemplate {
            primary(AdaptiveText("100"))
            smallVisual(ProgressRing(0.5f))
            assertFailsWith<IllegalArgumentException> {
                supporting {
                    leaked = this
                    add(AdaptiveText("partial"))
                    throw IllegalArgumentException("boom")
                }
            }
            assertFailsWith<IllegalStateException> { leaked.add(AdaptiveText("after")) }
            supporting { add(AdaptiveStatusTag("Z2")) }
        }

        assertThat(template.supporting).containsExactly(AdaptiveStatusTag("Z2"))
    }

    @Test
    fun leakedScopes_throwIllegalStateExceptionAfterBlockCompletes() {
        lateinit var leakedTemplateScope: TrackTemplateScope
        lateinit var leakedSupportingScope: SupportingScope

        val template = trackTemplate {
            leakedTemplateScope = this
            primary(AdaptiveText("100"))
            smallVisual(ProgressRing(0.5f))
            supporting {
                leakedSupportingScope = this
                add(AdaptiveText("50%"))
            }
            assertFailsWith<IllegalStateException> {
                leakedSupportingScope.add(AdaptiveText("late"))
            }
            assertFailsWith<IllegalStateException> {
                leakedSupportingScope.add(AdaptiveStatusTag("Z2"))
            }
        }

        assertThat(template.supporting).hasSize(1)
        assertThat(
                assertFailsWith<IllegalStateException> {
                        leakedTemplateScope.primary(AdaptiveText("late"))
                    }
                    .message
            )
            .contains("after")
        assertThat(
                assertFailsWith<IllegalStateException> {
                        leakedTemplateScope.secondary(AdaptiveText("late"))
                    }
                    .message
            )
            .contains("after")
        assertThat(
                assertFailsWith<IllegalStateException> {
                        leakedTemplateScope.smallVisual(ProgressRing(0.5f))
                    }
                    .message
            )
            .contains("after")
        assertThat(
                assertFailsWith<IllegalStateException> {
                        leakedTemplateScope.heroVisual(
                            BarChart(listOf(ChartBar(0.2f), ChartBar(0.8f)))
                        )
                    }
                    .message
            )
            .contains("after")
        assertThat(
                assertFailsWith<IllegalStateException> { leakedTemplateScope.supporting {} }.message
            )
            .contains("after")
        assertThat(
                assertFailsWith<IllegalStateException> {
                        leakedTemplateScope.action(GlanceAdaptiveAction.OpenAppAction)
                    }
                    .message
            )
            .contains("after")

        lateinit var leakedOnFailure: TrackTemplateScope
        assertFailsWith<IllegalArgumentException> { trackTemplate { leakedOnFailure = this } }
        assertThat(
                assertFailsWith<IllegalStateException> {
                        leakedOnFailure.primary(AdaptiveText("late"))
                    }
                    .message
            )
            .contains("after")
    }

    @Test
    fun barChart_mutatingInputListAfterBuild_doesNotAffectTemplate() {
        val mutableBars = mutableListOf(ChartBar(0.4f, "M"), ChartBar(0.8f, "T"))
        val template = trackTemplate {
            primary(AdaptiveText("72 bpm"))
            smallVisual(ProgressRing(0.5f))
            heroVisual(BarChart(bars = mutableBars))
        }

        mutableBars.add(ChartBar(1.0f, "W"))
        mutableBars[0] = ChartBar(0.1f, "X")

        val hero = template.heroVisual as BarChart
        assertThat(hero.bars).containsExactly(ChartBar(0.4f, "M"), ChartBar(0.8f, "T")).inOrder()
    }

    private class TestActivity : Activity()
}
