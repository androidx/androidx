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

package androidx.compose.animation.graphics.vector

import android.animation.ObjectAnimator as PlatformObjectAnimator
import android.util.Property
import androidx.compose.animation.core.AnimationVector2D
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.InternalAnimationApi
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Transition
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.repeatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.vector.VectorProperty
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.core.graphics.PathParser
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import kotlin.math.hypot
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@LargeTest
@RunWith(AndroidJUnit4::class)
class Animator2DTest {

    @get:Rule val rule = createComposeRule()

    private val tolerance = 0.01f

    private fun pathAnimator(
        pathData: String,
        duration: Int,
        startDelay: Int = 0,
        repeatCount: Int = 0,
        repeatMode: RepeatMode = RepeatMode.Restart,
        easing: Easing = LinearEasing,
        xPropertyName: String? = "translateX",
        yPropertyName: String? = "translateY",
    ): ObjectAnimator {
        return ObjectAnimator(
            duration,
            startDelay,
            repeatCount,
            repeatMode,
            listOf(
                PropertyValuesHolder2D(
                    xPropertyName,
                    yPropertyName,
                    addPathNodes(pathData),
                    easing,
                )
            ),
        )
    }

    private fun StateVectorConfig.translate(): Offset =
        Offset(
            getOrDefault(VectorProperty.TranslateX, Float.NaN),
            getOrDefault(VectorProperty.TranslateY, Float.NaN),
        )

    /** Runs [animator] forward and back, asserting translateX/Y match [expected] each frame. */
    @OptIn(InternalAnimationApi::class)
    private fun verifyPathAnimator(
        animator: Animator,
        overallDuration: Int,
        expectedStart: Offset,
        expectedEnd: Offset,
        expected: (timeMillis: Float) -> Offset,
    ) {
        val isAtEnd = mutableStateOf(false)
        val config = StateVectorConfig()
        var framesInMiddle = 0
        rule.setContent {
            val transition = updateTransition(isAtEnd.value, label = "path")
            animator.Configure(transition, config, overallDuration)
            if (transition.isRunning) {
                val playTimeMillis = transition.playTimeNanos / 1000f / 1000f
                if (playTimeMillis > 0f && playTimeMillis < overallDuration) framesInMiddle++
                val timeMillis =
                    if (transition.targetState) playTimeMillis else overallDuration - playTimeMillis
                val value = expected(timeMillis)
                assertWithMessage("translateX at $timeMillis ms")
                    .that(config.getOrDefault(VectorProperty.TranslateX, Float.NaN))
                    .isWithin(tolerance)
                    .of(value.x)
                assertWithMessage("translateY at $timeMillis ms")
                    .that(config.getOrDefault(VectorProperty.TranslateY, Float.NaN))
                    .isWithin(tolerance)
                    .of(value.y)
            }
        }
        assertThat(config.translate()).isEqualTo(expectedStart)
        // Start to end
        rule.runOnIdle { isAtEnd.value = true }
        rule.waitForIdle()
        assertThat(config.translate()).isEqualTo(expectedEnd)
        // Ensure the transition actually ran (matters for closed paths where start == end).
        assertThat(framesInMiddle).isGreaterThan(0)
        // End to start
        framesInMiddle = 0
        rule.runOnIdle { isAtEnd.value = false }
        rule.waitForIdle()
        assertThat(framesInMiddle).isGreaterThan(0)
        assertThat(config.translate()).isEqualTo(expectedStart)
    }

    @Test
    fun straightLine_isLinear() {
        verifyPathAnimator(
            animator = pathAnimator("M0,0 L1000,0", duration = 1000),
            overallDuration = 1000,
            expectedStart = Offset(0f, 0f),
            expectedEnd = Offset(1000f, 0f),
        ) { timeMillis ->
            Offset(timeMillis, 0f)
        }
    }

    @Test
    fun startAndEndValues_comeFromThePath() {
        verifyPathAnimator(
            animator = pathAnimator("M10,20 L110,220", duration = 500),
            overallDuration = 500,
            expectedStart = Offset(10f, 20f),
            expectedEnd = Offset(110f, 220f),
        ) { timeMillis ->
            val fraction = timeMillis / 500f
            Offset(10f + 100f * fraction, 20f + 200f * fraction)
        }
    }

    @Test
    fun polyline_isParameterizedByArcLength() {
        verifyPathAnimator(
            animator = pathAnimator("M0,0 L1000,0 L1000,1000", duration = 1000),
            overallDuration = 1000,
            expectedStart = Offset(0f, 0f),
            expectedEnd = Offset(1000f, 1000f),
        ) { timeMillis ->
            val distance = timeMillis / 1000f * 2000f
            if (distance <= 1000f) Offset(distance, 0f) else Offset(1000f, distance - 1000f)
        }
    }

    @Test
    fun unevenPolyline_isParameterizedByArcLength() {
        // Segment lengths are 300 and 100.
        verifyPathAnimator(
            animator = pathAnimator("M0,0 L300,0 L300,100", duration = 400),
            overallDuration = 400,
            expectedStart = Offset(0f, 0f),
            expectedEnd = Offset(300f, 100f),
        ) { timeMillis ->
            if (timeMillis <= 300f) Offset(timeMillis, 0f) else Offset(300f, timeMillis - 300f)
        }
    }

    @Test
    fun easing_isAppliedToTheFractionAlongThePath() {
        val easing = FastOutSlowInEasing
        verifyPathAnimator(
            animator = pathAnimator("M0,0 L1000,0", duration = 1000, easing = easing),
            overallDuration = 1000,
            expectedStart = Offset(0f, 0f),
            expectedEnd = Offset(1000f, 0f),
        ) { timeMillis ->
            Offset(1000f * easing.transform(timeMillis / 1000f), 0f)
        }
    }

    @OptIn(InternalAnimationApi::class)
    @Test
    fun arc_staysOnTheCircle() {
        // Semicircle from (0, 50) to (100, 50) around (50, 50).
        val animator = pathAnimator("M0,50 A50,50 0 1 1 100,50", duration = 1000)
        val isAtEnd = mutableStateOf(false)
        val config = StateVectorConfig()
        var frames = 0
        rule.setContent {
            val transition = updateTransition(isAtEnd.value, label = "arc")
            animator.Configure(transition, config, 1000)
            if (transition.isRunning) {
                frames++
                val (x, y) = config.translate()
                assertWithMessage("distance from center at ${transition.playTimeNanos}")
                    .that(hypot(x - 50f, y - 50f))
                    .isWithin(0.5f)
                    .of(50f)
            }
        }
        assertThat(config.translate().x).isWithin(tolerance).of(0f)
        assertThat(config.translate().y).isWithin(tolerance).of(50f)
        rule.runOnIdle { isAtEnd.value = true }
        rule.waitForIdle()
        assertThat(frames).isGreaterThan(0)
        assertThat(config.translate().x).isWithin(tolerance).of(100f)
        assertThat(config.translate().y).isWithin(tolerance).of(50f)
    }

    @Test
    fun startDelay() {
        verifyPathAnimator(
            animator = pathAnimator("M0,0 L400,400", duration = 400, startDelay = 100),
            overallDuration = 500,
            expectedStart = Offset(0f, 0f),
            expectedEnd = Offset(400f, 400f),
        ) { timeMillis ->
            val t = (timeMillis - 100f).coerceIn(0f, 400f)
            Offset(t, t)
        }
    }

    @OptIn(InternalAnimationApi::class)
    @Test
    fun repeat_reverse() {
        val animator =
            pathAnimator(
                "M0,0 L500,250",
                duration = 500,
                repeatCount = 3,
                repeatMode = RepeatMode.Reverse,
            )
        assertThat(animator.totalDuration).isEqualTo(2000)
        val isAtEnd = mutableStateOf(false)
        val config = StateVectorConfig()
        rule.setContent {
            val transition = updateTransition(isAtEnd.value, label = "repeat")
            val control =
                transition.animateFloat(
                    label = "control",
                    transitionSpec = {
                        repeatable(
                            iterations = 4,
                            tween(durationMillis = 500, easing = LinearEasing),
                            repeatMode = RepeatMode.Reverse,
                        )
                    },
                ) {
                    if (it) 500f else 0f
                }
            animator.Configure(transition, config, overallDuration = animator.totalDuration)
            if (transition.isRunning) {
                val (x, y) = config.translate()
                assertThat(x).isWithin(tolerance).of(control.value)
                assertThat(y).isWithin(tolerance).of(control.value / 2f)
            }
        }
        assertThat(config.translate()).isEqualTo(Offset(0f, 0f))
        rule.runOnIdle { isAtEnd.value = true }
        rule.waitForIdle()
        // Matches AnimatorTest.repeat_reverse: settles on targetValue after finishing.
        assertThat(config.translate()).isEqualTo(Offset(500f, 250f))
    }

    @Test
    fun sequentialPathAnimators_areCombined() {
        val animator =
            AnimatorSet(
                listOf(
                    pathAnimator("M0,0 L500,0", duration = 500),
                    pathAnimator("M500,0 L500,500", duration = 500),
                ),
                Ordering.Sequentially,
            )
        assertThat(animator.totalDuration).isEqualTo(1000)
        verifyPathAnimator(
            animator = animator,
            overallDuration = 1000,
            expectedStart = Offset(0f, 0f),
            expectedEnd = Offset(500f, 500f),
        ) { timeMillis ->
            if (timeMillis <= 500f) Offset(timeMillis, 0f) else Offset(500f, timeMillis - 500f)
        }
    }

    @OptIn(InternalAnimationApi::class)
    @Test
    fun runsTogetherWith1DAnimators() {
        val animator =
            AnimatorSet(
                listOf(
                    pathAnimator("M0,0 L1000,500", duration = 1000),
                    ObjectAnimator(
                        1000,
                        0,
                        0,
                        RepeatMode.Restart,
                        listOf(
                            PropertyValuesHolderFloat(
                                "rotation",
                                listOf(
                                    Keyframe(0f, 0f, LinearEasing),
                                    Keyframe(1f, 360f, LinearEasing),
                                ),
                            )
                        ),
                    ),
                ),
                Ordering.Together,
            )
        val isAtEnd = mutableStateOf(false)
        val config = StateVectorConfig()
        rule.setContent {
            val transition = updateTransition(isAtEnd.value, label = "together")
            animator.Configure(transition, config, 1000)
            if (transition.isRunning && transition.targetState) {
                val timeMillis = transition.playTimeNanos / 1000f / 1000f
                assertThat(config.getOrDefault(VectorProperty.TranslateX, Float.NaN))
                    .isWithin(tolerance)
                    .of(timeMillis)
                assertThat(config.getOrDefault(VectorProperty.TranslateY, Float.NaN))
                    .isWithin(tolerance)
                    .of(timeMillis / 2f)
                assertThat(config.getOrDefault(VectorProperty.Rotation, Float.NaN))
                    .isWithin(tolerance)
                    .of(timeMillis * 0.36f)
            }
        }
        rule.runOnIdle { isAtEnd.value = true }
        rule.waitForIdle()
        assertThat(config.translate()).isEqualTo(Offset(1000f, 500f))
        assertThat(config.getOrDefault(VectorProperty.Rotation, Float.NaN)).isEqualTo(360f)
    }

    @Test
    fun otherFloatProperties_canBeTargeted() {
        val animator =
            pathAnimator(
                "M0.5,1 L1,4",
                duration = 300,
                xPropertyName = "scaleX",
                yPropertyName = "strokeWidth",
            )
        val isAtEnd = mutableStateOf(false)
        val config = StateVectorConfig()
        rule.setContent {
            val transition = updateTransition(isAtEnd.value, label = "other")
            animator.Configure(transition, config, 300)
        }
        assertThat(config.getOrDefault(VectorProperty.ScaleX, Float.NaN)).isEqualTo(0.5f)
        assertThat(config.getOrDefault(VectorProperty.StrokeLineWidth, Float.NaN)).isEqualTo(1f)
        assertThat(config.getOrDefault(VectorProperty.TranslateX, -1f)).isEqualTo(-1f)
        rule.runOnIdle { isAtEnd.value = true }
        rule.waitForIdle()
        assertThat(config.getOrDefault(VectorProperty.ScaleX, Float.NaN)).isEqualTo(1f)
        assertThat(config.getOrDefault(VectorProperty.StrokeLineWidth, Float.NaN)).isEqualTo(4f)
    }

    @Test(expected = IllegalStateException::class)
    fun nonFloatProperty_isRejected() {
        val animator = pathAnimator("M0,0 L1,1", duration = 300, xPropertyName = "fillColor")
        rule.setContent {
            val transition = updateTransition(false, label = "invalid")
            animator.Configure(transition, StateVectorConfig(), 300)
        }
    }

    private fun spec(pathData: String, durationMillis: Int, easing: Easing = LinearEasing) =
        pathAnimation(PathPositions(addPathNodes(pathData)), durationMillis, easing)
            .vectorize(Offset.VectorConverter)

    private val zero = AnimationVector2D(0f, 0f)

    private fun AnimationVector2D.toPosition() = Offset.VectorConverter.convertFromVector(this)

    @Test
    fun spec_valueFollowsArcLength() {
        val vectorized = spec("M0,0 L100,0 L100,100", durationMillis = 1000)
        assertThat(vectorized.getDurationNanos(zero, zero, zero)).isEqualTo(1_000_000_000L)
        fun at(millis: Long) =
            vectorized.getValueFromNanos(millis * 1_000_000L, zero, zero, zero).toPosition()
        assertThat(at(0)).isEqualTo(Offset(0f, 0f))
        assertThat(at(250).x).isWithin(tolerance).of(50f)
        assertThat(at(250).y).isWithin(tolerance).of(0f)
        assertThat(at(500).x).isWithin(tolerance).of(100f)
        assertThat(at(500).y).isWithin(tolerance).of(0f)
        assertThat(at(750).x).isWithin(tolerance).of(100f)
        assertThat(at(750).y).isWithin(tolerance).of(50f)
        assertThat(at(1000)).isEqualTo(Offset(100f, 100f))
        assertThat(at(5000)).isEqualTo(Offset(100f, 100f))
        assertThat(at(-5)).isEqualTo(Offset(0f, 0f))
    }

    @Test
    fun spec_velocityIsInUnitsPerSecond() {
        val vectorized = spec("M0,0 L1000,0", durationMillis = 1000)
        val velocity = vectorized.getVelocityFromNanos(500_000_000L, zero, zero, zero).toPosition()
        assertThat(velocity.x).isWithin(1f).of(1000f)
        assertThat(velocity.y).isWithin(tolerance).of(0f)
    }

    @Test
    fun spec_overshootExtrapolatesAlongTheTangent() {
        val overshoot = Easing { x -> x * 2f - 0.5f }
        val vectorized = spec("M0,0 L100,0 L100,100", durationMillis = 1000, easing = overshoot)
        val atStart = vectorized.getValueFromNanos(0L, zero, zero, zero).toPosition()
        assertThat(atStart.x).isWithin(tolerance).of(-100f)
        assertThat(atStart.y).isWithin(tolerance).of(0f)
        val atEnd = vectorized.getValueFromNanos(1_000_000_000L, zero, zero, zero).toPosition()
        assertThat(atEnd.x).isWithin(tolerance).of(100f)
        assertThat(atEnd.y).isWithin(tolerance).of(200f)
    }

    @Test
    fun spec_nonPositiveDuration_returnsEndAndInitialVelocity() {
        val initialVelocity = AnimationVector2D(3f, 4f)
        for (duration in listOf(0, -10)) {
            val vectorized = spec("M0,0 L100,50", durationMillis = duration)
            val value = vectorized.getValueFromNanos(0L, zero, zero, initialVelocity).toPosition()
            assertThat(value).isEqualTo(Offset(100f, 50f))
            val velocity =
                vectorized.getVelocityFromNanos(0L, zero, zero, initialVelocity).toPosition()
            assertThat(velocity).isEqualTo(Offset(3f, 4f))
        }
    }

    @Test
    fun pathPositions_quadraticBezier_followsCurve() {
        // Symmetric curve: midpoint is B(0.5) = (50, 50).
        val positions = PathPositions(addPathNodes("M0,0 Q50,100 100,0"))
        assertThat(positions.start).isEqualTo(Offset(0f, 0f))
        assertThat(positions.end).isEqualTo(Offset(100f, 0f))

        val mid = positions.positionAt(0.5f)
        assertThat(mid.x).isWithin(0.1f).of(50f)
        assertThat(mid.y).isWithin(0.1f).of(50f)

        // Coincident control point.
        val degenerate = PathPositions(addPathNodes("M0,0 Q0,0 100,0"))
        assertThat(degenerate.positionAt(-0.5f).x).isWithin(tolerance).of(-50f)
        assertThat(degenerate.positionAt(-0.5f).y).isWithin(tolerance).of(0f)
        assertThat(degenerate.positionAt(1.5f).x).isWithin(tolerance).of(150f)
        assertThat(degenerate.positionAt(1.5f).y).isWithin(tolerance).of(0f)
    }

    @Test
    fun pathPositions_startAndEnd() {
        val positions = PathPositions(addPathNodes("M10,20 C10,20 30,40 50,60"))
        assertThat(positions.start).isEqualTo(Offset(10f, 20f))
        assertThat(positions.end.x).isWithin(tolerance).of(50f)
        assertThat(positions.end.y).isWithin(tolerance).of(60f)
    }

    @Test
    fun pathPositions_emptyPath() {
        val positions = PathPositions(addPathNodes(""))
        assertThat(positions.start).isEqualTo(Offset.Zero)
        assertThat(positions.end).isEqualTo(Offset.Zero)
        assertThat(positions.positionAt(0.5f)).isEqualTo(Offset.Zero)
    }

    @Test
    fun pathPositions_smallPath_movesAtSameSpeedAsLargePath() {
        // Without scaling, PathMeasure's ~0.5-unit tolerance skews speed on 0..1 paths.
        val small = PathPositions(addPathNodes("M0,0.5 C0,0 0.05,0 1,0.5"))
        val large = PathPositions(addPathNodes("M0,500 C0,0 50,0 1000,500"))
        for (fraction in listOf(0.1f, 0.25f, 0.5f, 0.75f, 0.9f)) {
            val expected = large.positionAt(fraction) / 1000f
            val actual = small.positionAt(fraction)
            assertWithMessage("at $fraction: expected $expected but was $actual")
                .that((actual - expected).getDistance())
                .isLessThan(0.002f)
        }
    }

    @Test
    fun pathPositions_multiContour() {
        for (pathData in listOf("M0,0 L50,0 M100,100 L150,100", "L50,0 M100,100 L150,100")) {
            val positions = PathPositions(addPathNodes(pathData))
            assertThat(positions.positionAt(0.25f).x).isWithin(tolerance).of(25f)
            assertThat(positions.positionAt(0.25f).y).isWithin(tolerance).of(0f)
            assertThat(positions.positionAt(0.75f).x).isWithin(tolerance).of(125f)
            assertThat(positions.positionAt(0.75f).y).isWithin(tolerance).of(100f)
            assertThat(positions.end.x).isWithin(tolerance).of(150f)
            assertThat(positions.end.y).isWithin(tolerance).of(100f)
        }
    }

    @Test
    fun pathPositions_coincidentControlPoints_extrapolatesAlongTangent() {
        val positions = PathPositions(addPathNodes("M0,0 C0,0 100,0 100,0"))
        assertThat(positions.positionAt(-0.5f).x).isWithin(tolerance).of(-50f)
        assertThat(positions.positionAt(-0.5f).y).isWithin(tolerance).of(0f)
        assertThat(positions.positionAt(1.5f).x).isWithin(tolerance).of(150f)
        assertThat(positions.positionAt(1.5f).y).isWithin(tolerance).of(0f)
    }

    @Test
    fun pathPositions_zeroLengthNonEmptyPath() {
        for (pathData in listOf("M10,20", "M10,20 L10,20")) {
            val positions = PathPositions(addPathNodes(pathData))
            assertThat(positions.start).isEqualTo(Offset(10f, 20f))
            assertThat(positions.end).isEqualTo(Offset(10f, 20f))
            assertThat(positions.positionAt(0f)).isEqualTo(Offset(10f, 20f))
            assertThat(positions.positionAt(0.5f)).isEqualTo(Offset(10f, 20f))
            assertThat(positions.positionAt(1f)).isEqualTo(Offset(10f, 20f))
        }
    }

    @Test
    fun closedLoopPath_animatesForwardAndReverse() {
        val animator = pathAnimator("M0,0 L100,0 L100,100 L0,100 Z", duration = 400)
        verifyPathAnimator(
            animator = animator,
            overallDuration = 400,
            expectedStart = Offset(0f, 0f),
            expectedEnd = Offset(0f, 0f),
        ) { timeMillis ->
            when {
                timeMillis <= 100f -> Offset(timeMillis, 0f)
                timeMillis <= 200f -> Offset(100f, timeMillis - 100f)
                timeMillis <= 300f -> Offset(100f - (timeMillis - 200f), 100f)
                else -> Offset(0f, 100f - (timeMillis - 300f))
            }
        }
    }

    @Test
    fun overshoot_matchesPlatform() {
        // Platform extrapolates along its first/last approximated line; we use the tangent.
        for (pathData in listOf("M0,0 Q50,100 100,0", "M0,0 C100,0 0,100 100,100", "M0,0 L30,90")) {
            val positions = PathPositions(addPathNodes(pathData))
            for (fraction in listOf(-0.1f, 0f, 0.25f, 0.5f, 0.75f, 1f, 1.1f)) {
                val expected = platformPositionAt(pathData, fraction)
                val actual = positions.positionAt(fraction)
                assertWithMessage("$pathData at $fraction: expected $expected but was $actual")
                    .that((actual - expected).getDistance())
                    .isLessThan(1f)
            }
        }
    }

    private fun platformPositionAt(pathData: String, fraction: Float): Offset {
        var x = Float.NaN
        var y = Float.NaN
        val xProperty =
            object : Property<Any, Float>(Float::class.java, "x") {
                override fun get(target: Any) = x

                override fun set(target: Any, value: Float) {
                    x = value
                }
            }
        val yProperty =
            object : Property<Any, Float>(Float::class.java, "y") {
                override fun get(target: Any) = y

                override fun set(target: Any, value: Float) {
                    y = value
                }
            }
        val path = PathParser.createPathFromPathData(pathData)
        rule.runOnUiThread {
            PlatformObjectAnimator.ofFloat(Any(), xProperty, yProperty, path).run {
                setInterpolator { fraction }
                setCurrentFraction(0.5f)
            }
        }
        return Offset(x, y)
    }

    @Test
    fun closedLoopPath_repeatsForever() {
        val animator =
            pathAnimator(
                "M0,0 L100,0 L100,100 L0,100 Z",
                duration = 400,
                repeatCount = RepeatCountInfinite,
            )
        val isAtEnd = mutableStateOf(false)
        val config = StateVectorConfig()
        lateinit var transition: Transition<Boolean>
        rule.setContent {
            transition = updateTransition(isAtEnd.value, label = "loop")
            animator.Configure(transition, config, animator.totalDuration)
        }
        rule.mainClock.autoAdvance = false
        rule.runOnUiThread { isAtEnd.value = true }
        val sides = mutableSetOf<Int>()
        repeat(60) {
            rule.mainClock.advanceTimeByFrame()
            rule.runOnUiThread {
                if (transition.isRunning) {
                    val time = transition.playTimeNanos / 1_000_000f % 400f
                    val expected =
                        when {
                            time <= 100f -> Offset(time, 0f)
                            time <= 200f -> Offset(100f, time - 100f)
                            time <= 300f -> Offset(300f - time, 100f)
                            else -> Offset(0f, 400f - time)
                        }
                    sides += (transition.playTimeNanos / 100_000_000L).toInt()
                    assertThat((config.translate() - expected).getDistance()).isLessThan(0.1f)
                }
            }
        }
        // > 4 sides confirms the animation wrapped into a second repetition.
        assertThat(sides.size).isGreaterThan(5)
    }

    @Test
    fun interruptedAnimation_returnsToStart() {
        val animator = pathAnimator("M0,0 L100,0 L100,100 L0,100 Z", duration = 400)
        val isAtEnd = mutableStateOf(false)
        val config = StateVectorConfig()
        rule.setContent {
            val transition = updateTransition(isAtEnd.value, label = "interrupted")
            animator.Configure(transition, config, 400)
        }
        rule.mainClock.autoAdvance = false
        rule.runOnUiThread { isAtEnd.value = true }
        rule.mainClock.advanceTimeBy(200)
        rule.runOnUiThread {
            assertThat(config.translate().getDistance()).isGreaterThan(50f)
            isAtEnd.value = false
        }
        // TODO(b/599670640): Check that it follows the path on its way back.
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        assertThat(config.translate()).isEqualTo(Offset.Zero)
    }

    @Test
    fun singleAxis_leavesOtherPropertyUntouched() {
        val animator = pathAnimator("M0,10 L100,50", duration = 300, yPropertyName = null)
        val isAtEnd = mutableStateOf(false)
        val config = StateVectorConfig()
        rule.setContent {
            val transition = updateTransition(isAtEnd.value, label = "single")
            animator.Configure(transition, config, 300)
        }
        assertThat(config.getOrDefault(VectorProperty.TranslateX, -1f)).isEqualTo(0f)
        assertThat(config.getOrDefault(VectorProperty.TranslateY, -1f)).isEqualTo(-1f)
        rule.runOnIdle { isAtEnd.value = true }
        rule.waitForIdle()
        assertThat(config.getOrDefault(VectorProperty.TranslateX, -1f)).isEqualTo(100f)
        assertThat(config.getOrDefault(VectorProperty.TranslateY, -1f)).isEqualTo(-1f)
    }

    @Test
    fun propertyWith1DAnimator_ignoresPath() {
        val animators = mutableListOf<Animator>()
        for (name in listOf("translateX", "translateY")) {
            val pathAnimator = pathAnimator("M0,0 L100,50", duration = 300)
            val floatAnimator =
                ObjectAnimator(
                    300,
                    0,
                    0,
                    RepeatMode.Restart,
                    listOf(
                        PropertyValuesHolderFloat(
                            name,
                            listOf(
                                Keyframe(0f, 500f, LinearEasing),
                                Keyframe(1f, 600f, LinearEasing),
                            ),
                        )
                    ),
                )
            animators += AnimatorSet(listOf(pathAnimator, floatAnimator), Ordering.Together)
        }
        val isAtEnd = mutableStateOf(false)
        val configs = animators.map { StateVectorConfig() }
        rule.setContent {
            val transition = updateTransition(isAtEnd.value, label = "overlap")
            animators.forEachIndexed { i, animator ->
                animator.Configure(transition, configs[i], 300)
            }
        }
        assertThat(configs.map { it.translate() })
            .containsExactly(Offset(500f, 0f), Offset(0f, 500f))
            .inOrder()
        rule.runOnIdle { isAtEnd.value = true }
        rule.waitForIdle()
        assertThat(configs.map { it.translate() })
            .containsExactly(Offset(600f, 50f), Offset(100f, 600f))
            .inOrder()
    }

    @Test
    fun pathPositions_smallPathFarFromOrigin_isAccurate() {
        val near = PathPositions(addPathNodes("M0,0.5 C0,0 0.05,0 1,0.5"))
        val far = PathPositions(addPathNodes("M1000,1000.5 C1000,1000 1000.05,1000 1001,1000.5"))
        val offset = Offset(1000f, 1000f)
        for (fraction in listOf(0f, 0.25f, 0.5f, 0.75f, 1f)) {
            val expected = near.positionAt(fraction) + offset
            val actual = far.positionAt(fraction)
            assertWithMessage("at $fraction: expected $expected but was $actual")
                .that((actual - expected).getDistance())
                .isLessThan(0.002f)
        }
    }

    @Test
    fun pathPositions_commandAfterClose_startsSecondContour() {
        val positions = PathPositions(addPathNodes("M0,0 L50,0 Z L0,100"))
        // Contour 1 has length 100 back to origin; contour 2 has length 100 to (0, 100).
        assertThat(positions.positionAt(0.25f).x).isWithin(tolerance).of(50f)
        assertThat(positions.positionAt(0.25f).y).isWithin(tolerance).of(0f)
        assertThat(positions.positionAt(0.75f).x).isWithin(tolerance).of(0f)
        assertThat(positions.positionAt(0.75f).y).isWithin(tolerance).of(50f)
        assertThat(positions.end.x).isWithin(tolerance).of(0f)
        assertThat(positions.end.y).isWithin(tolerance).of(100f)
    }

    @Test
    fun bothPropertiesWith1DAnimators_ignoresPath() {
        val animator =
            AnimatorSet(
                listOf(
                    pathAnimator("M0,0 L100,50", duration = 300),
                    ObjectAnimator(
                        300,
                        0,
                        0,
                        RepeatMode.Restart,
                        listOf(
                            PropertyValuesHolderFloat(
                                "translateX",
                                listOf(
                                    Keyframe(0f, 500f, LinearEasing),
                                    Keyframe(1f, 600f, LinearEasing),
                                ),
                            ),
                            PropertyValuesHolderFloat(
                                "translateY",
                                listOf(
                                    Keyframe(0f, 700f, LinearEasing),
                                    Keyframe(1f, 800f, LinearEasing),
                                ),
                            ),
                        ),
                    ),
                ),
                Ordering.Together,
            )
        val isAtEnd = mutableStateOf(false)
        val config = StateVectorConfig()
        rule.setContent {
            val transition = updateTransition(isAtEnd.value, label = "bothOverlap")
            animator.Configure(transition, config, 300)
        }
        assertThat(config.translate()).isEqualTo(Offset(500f, 700f))
        rule.runOnIdle { isAtEnd.value = true }
        rule.waitForIdle()
        assertThat(config.translate()).isEqualTo(Offset(600f, 800f))
    }
}
