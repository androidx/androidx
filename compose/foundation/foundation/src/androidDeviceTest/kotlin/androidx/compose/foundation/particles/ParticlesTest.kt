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

package androidx.compose.foundation.particles

import android.os.Build
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReusableContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.TextureAtlas
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTestConfig
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.MediumTest
import androidx.test.filters.SdkSuppress
import kotlinx.coroutines.ExperimentalCoroutinesApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@MediumTest
@RunWith(AndroidJUnit4::class)
class ParticlesTest {

    private val motionDurationScale =
        object : MotionDurationScale {
            override var scaleFactor: Float by mutableFloatStateOf(1f)
        }

    @get:Rule val rule = createComposeRule(ComposeUiTestConfig(effectContext = motionDurationScale))

    @Test
    fun onRemeasured_updatesContainerSize() {
        val atlas = createTextureAtlas()
        lateinit var state: ParticlesState<Unit>
        var boxWidth by mutableStateOf(100.dp)
        var boxHeight by mutableStateOf(50.dp)

        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                state = remember { ParticlesState(maxParticles = 10) }
                Box(Modifier.size(boxWidth, boxHeight).particles(state, atlas) { _, _ -> })
            }
        }

        rule.runOnIdle { assertEquals(Size(100f, 50f), state.containerSize) }

        boxWidth = 200.dp
        boxHeight = 150.dp

        rule.runOnIdle { assertEquals(Size(200f, 150f), state.containerSize) }
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.Q)
    @Test
    fun onDensityChange_updatesParticleDensity() {
        rule.mainClock.autoAdvance = false
        val atlas = createTextureAtlas()
        val state = ParticlesState(maxParticles = 10).apply { spawn(1) { _, _ -> } }
        var currentDensity by mutableStateOf(Density(density = 2f, fontScale = 1.5f))
        var updatedWidth = 0f
        var updatedFontPx = 0f

        rule.setContent {
            CompositionLocalProvider(LocalDensity provides currentDensity) {
                Box(
                    Modifier.size(50.dp).particles(state, atlas) { _, _ ->
                        updatedWidth = 10.dp.toPx()
                        updatedFontPx = 10.sp.toPx()
                    }
                )
            }
        }

        rule.mainClock.advanceTimeByFrame() // Baseline frame
        rule.mainClock.advanceTimeByFrame()
        assertEquals(20f, updatedWidth, 0.001f)
        assertEquals(30f, updatedFontPx, 0.001f)

        currentDensity = Density(density = 3f, fontScale = 2f)
        rule.mainClock.advanceTimeByFrame() // Frame tick + recomposition applying new density
        rule.mainClock.advanceTimeByFrame() // Post-change frame stepping with new density
        assertEquals(30f, updatedWidth, 0.001f)
        assertEquals(60f, updatedFontPx, 0.001f)
    }

    @Test
    fun onDetach_resetsContainerSizeAndDensity() {
        val atlas = createTextureAtlas()
        val state = ParticlesState(maxParticles = 10)
        var attached by mutableStateOf(true)

        rule.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(density = 2f, fontScale = 1.5f)
            ) {
                if (attached) {
                    Box(Modifier.size(40.dp, 30.dp).particles(state, atlas) { _, _ -> })
                }
            }
        }

        rule.runOnIdle { assertEquals(Size(80f, 60f), state.containerSize) }

        attached = false
        rule.runOnIdle {
            assertEquals(Size.Zero, state.containerSize)
            state.spawn(1) { _, _ ->
                assertEquals(10f, 10.dp.toPx(), 0f)
                assertEquals(10f, 10.sp.toPx(), 0f)
            }
        }
    }

    @Test
    fun onReuse_withSameMeasuredSize_updatesNewStateContainerSize() {
        val atlas = createTextureAtlas()
        val firstState = ParticlesState(maxParticles = 10)
        val secondState = ParticlesState(maxParticles = 10)
        var useFirstItem by mutableStateOf(true)

        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                ReusableContent(useFirstItem) {
                    val state = if (useFirstItem) firstState else secondState
                    Box(Modifier.size(80.dp, 60.dp).particles(state, atlas) { _, _ -> })
                }
            }
        }

        rule.runOnIdle {
            assertEquals(Size(80f, 60f), firstState.containerSize)
            assertEquals(Size.Zero, secondState.containerSize)
        }

        useFirstItem = false
        rule.runOnIdle {
            assertEquals(Size.Zero, firstState.containerSize)
            assertEquals(Size(80f, 60f), secondState.containerSize)
        }
    }

    @Test
    fun onUpdate_whenChanged_doesNotRemeasureOrRedrawWhenIdle() {
        val atlas = createTextureAtlas()
        val state = ParticlesState(maxParticles = 10)
        var measureCount = 0
        var drawCount = 0
        var speed by mutableStateOf(10f)
        val trackingModifier =
            Modifier.layout { measurable, constraints ->
                    measureCount++
                    val placeable = measurable.measure(constraints)
                    layout(placeable.width, placeable.height) { placeable.place(0, 0) }
                }
                .size(50.dp)
                .drawBehind { drawCount++ }

        rule.setContent {
            val currentSpeed = speed
            Box(
                trackingModifier.particles(state, atlas) { particle, _ ->
                    particle.centerX += currentSpeed
                }
            )
        }

        rule.runOnIdle {
            assertEquals(1, measureCount)
            assertEquals(1, drawCount)
        }

        speed = 20f
        rule.runOnIdle {
            assertEquals(1, measureCount)
            assertEquals(1, drawCount)
        }
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.Q)
    @Test
    fun state_whenChanged_stopsPreviousStateAndUpdatesNewState() {
        rule.mainClock.autoAdvance = false
        val atlas = createTextureAtlas()
        val firstState = ParticlesState(maxParticles = 10).apply { spawn(1) { _, _ -> } }
        val secondState = ParticlesState(maxParticles = 10).apply { spawn(1) { _, _ -> } }
        var activeState by mutableStateOf(firstState)

        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                Box(
                    Modifier.size(50.dp).particles(activeState, atlas) { particle, _ ->
                        particle.centerX += 10f
                    }
                )
            }
        }

        rule.mainClock.advanceTimeByFrame() // Baseline frame
        rule.mainClock.advanceTimeByFrame() // Updates firstState (centerX = 10f)
        assertEquals(Size(50f, 50f), firstState.containerSize)

        activeState = secondState
        rule.mainClock.advanceTimeByFrame() // Recompose: detaches firstState, attaches secondState
        var firstCenterXAtHandoff = 0f
        rule.runOnUiThread {
            firstState.update(0L) { particle, _ -> firstCenterXAtHandoff = particle.centerX }
        }

        rule.mainClock.advanceTimeByFrame() // Baseline frame for secondState
        rule.mainClock.advanceTimeByFrame() // Updates secondState (centerX = 10f)

        assertEquals(Size.Zero, firstState.containerSize)
        assertEquals(Size(50f, 50f), secondState.containerSize)
        rule.runOnUiThread {
            firstState.update(0L) { particle, _ ->
                assertEquals(firstCenterXAtHandoff, particle.centerX, 0f)
            }
            secondState.update(0L) { particle, _ -> assertEquals(10f, particle.centerX, 0f) }
        }
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.Q)
    @Test
    fun textureAtlas_whenChanged_redrawsWithNewAtlas() {
        val redAtlas = createTextureAtlas(Color.Red)
        val greenAtlas = createTextureAtlas(Color.Green)
        var atlas by mutableStateOf(redAtlas)
        val state = ParticlesState(maxParticles = 1)
        state.spawn(1) { particle, _ ->
            particle.centerX = 10f
            particle.centerY = 10f
            particle.width = 20f
            particle.height = 20f
        }

        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                Box(Modifier.size(20.dp).testTag("particleBox").particles(state, atlas) { _, _ -> })
            }
        }

        assertEquals(
            Color.Red,
            rule.onNodeWithTag("particleBox").captureToImage().toPixelMap()[10, 10],
        )

        atlas = greenAtlas
        assertEquals(
            Color.Green,
            rule.onNodeWithTag("particleBox").captureToImage().toPixelMap()[10, 10],
        )
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.Q)
    @Test
    fun textureAtlas_whenChanged_doesNotResetFrameTiming() {
        rule.mainClock.autoAdvance = false
        val firstAtlas = createTextureAtlas(Color.Red)
        val secondAtlas = createTextureAtlas(Color.Green)
        var atlas by mutableStateOf(firstAtlas)
        val state = ParticlesState(maxParticles = 10)
        state.spawn(1) { _, _ -> }
        val observedDeltaTimes = mutableListOf<Long>()

        rule.setContent {
            Box(
                Modifier.size(50.dp).particles(state, atlas) { _, _ ->
                    observedDeltaTimes.add(deltaTimeNanos)
                }
            )
        }

        rule.mainClock.advanceTimeByFrame() // Baseline frame
        rule.mainClock.advanceTimeByFrame() // First simulation delta frame (16ms)
        assertEquals(1, observedDeltaTimes.size)
        assertEquals(16_000_000L, observedDeltaTimes[0])

        atlas = secondAtlas
        rule.mainClock.advanceTimeByFrame() // Frame tick + recomposition applying secondAtlas
        rule.mainClock.advanceTimeByFrame() // Post-swap frame: still 16ms delta, no new baseline
        assertEquals(3, observedDeltaTimes.size)
        assertEquals(16_000_000L, observedDeltaTimes[1])
        assertEquals(16_000_000L, observedDeltaTimes[2])
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.Q)
    @Test
    fun blendMode_whenChanged_redrawsWithNewBlendMode() {
        val redAtlas = createTextureAtlas(Color.Red)
        var blendMode by mutableStateOf(BlendMode.SrcOver)
        val state = ParticlesState(maxParticles = 1)
        state.spawn(1) { particle, _ ->
            particle.centerX = 10f
            particle.centerY = 10f
            particle.width = 20f
            particle.height = 20f
        }

        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                Box(
                    Modifier.size(20.dp).testTag("particleBox").background(Color.Green).particles(
                        state = state,
                        textureAtlas = redAtlas,
                        blendMode = blendMode,
                    ) { _, _ ->
                    }
                )
            }
        }

        assertEquals(
            Color.Red,
            rule.onNodeWithTag("particleBox").captureToImage().toPixelMap()[10, 10],
        )

        blendMode = BlendMode.Plus
        assertEquals(
            Color.Yellow,
            rule.onNodeWithTag("particleBox").captureToImage().toPixelMap()[10, 10],
        )
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.Q)
    @Test
    fun sharedState_acrossMultipleNodes_onlyActiveNodeRunsUpdate() {
        rule.mainClock.autoAdvance = false
        val atlas = createTextureAtlas()
        val state = ParticlesState(maxParticles = 10)
        state.spawn(1) { _, _ -> }
        var firstNodeUpdateCount = 0
        var secondNodeUpdateCount = 0

        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                Box(Modifier.size(50.dp).particles(state, atlas) { _, _ -> firstNodeUpdateCount++ })
                Box(
                    Modifier.size(80.dp).particles(state, atlas) { _, _ -> secondNodeUpdateCount++ }
                )
            }
        }

        rule.mainClock.advanceTimeByFrame() // Baseline frame
        repeat(3) { rule.mainClock.advanceTimeByFrame() }

        assertEquals(Size(80f, 80f), state.containerSize)
        assertEquals(0, firstNodeUpdateCount)
        assertEquals(3, secondNodeUpdateCount)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.Q)
    @Test
    fun sharedState_acrossMultipleNodes_onlyActiveNodeDrawsParticles() {
        val atlas = createTextureAtlas()
        val state = ParticlesState(maxParticles = 1)
        state.spawn(1) { particle, _ ->
            particle.centerX = 10f
            particle.centerY = 10f
            particle.width = 20f
            particle.height = 20f
            particle.color = Color.Red
        }
        var showSecondBox by mutableStateOf(true)

        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                Row {
                    Box(
                        Modifier.size(20.dp).testTag("firstBox").background(Color.Blue).particles(
                            state,
                            atlas,
                        ) { _, _ ->
                        }
                    )
                    if (showSecondBox) {
                        Box(
                            Modifier.size(20.dp)
                                .testTag("secondBox")
                                .background(Color.Blue)
                                .particles(state, atlas) { _, _ -> }
                        )
                    }
                }
            }
        }

        assertEquals(
            Color.Blue,
            rule.onNodeWithTag("firstBox").captureToImage().toPixelMap()[10, 10],
        )
        assertEquals(
            Color.Red,
            rule.onNodeWithTag("secondBox").captureToImage().toPixelMap()[10, 10],
        )

        showSecondBox = false
        assertEquals(
            Color.Red,
            rule.onNodeWithTag("firstBox").captureToImage().toPixelMap()[10, 10],
        )

        showSecondBox = true
        assertEquals(
            Color.Blue,
            rule.onNodeWithTag("firstBox").captureToImage().toPixelMap()[10, 10],
        )
        assertEquals(
            Color.Red,
            rule.onNodeWithTag("secondBox").captureToImage().toPixelMap()[10, 10],
        )
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.Q)
    @Test
    fun sharedState_whenActiveNodeDetaches_previousNodeTakesOver() {
        rule.mainClock.autoAdvance = false
        val atlas = createTextureAtlas()
        val state = ParticlesState(maxParticles = 10)
        state.spawn(1) { _, _ -> }
        var showSecondBox by mutableStateOf(true)
        var firstNodeUpdateCount = 0
        var secondNodeUpdateCount = 0

        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                Box(Modifier.size(50.dp).particles(state, atlas) { _, _ -> firstNodeUpdateCount++ })
                if (showSecondBox) {
                    Box(
                        Modifier.size(80.dp).particles(state, atlas) { _, _ ->
                            secondNodeUpdateCount++
                        }
                    )
                }
            }
        }

        rule.mainClock.advanceTimeByFrame() // Baseline frame for second node
        rule.mainClock.advanceTimeByFrame()
        assertEquals(Size(80f, 80f), state.containerSize)
        assertEquals(0, firstNodeUpdateCount)
        assertEquals(1, secondNodeUpdateCount)

        showSecondBox = false
        rule.mainClock
            .advanceTimeByFrame() // Recompose: second node detaches, first node becomes active
        val secondNodeUpdatesAtHandoff = secondNodeUpdateCount
        rule.mainClock.advanceTimeByFrame() // Baseline frame for first node
        rule.mainClock.advanceTimeByFrame() // First simulation delta frame on first node
        assertEquals(Size(50f, 50f), state.containerSize)
        assertEquals(1, firstNodeUpdateCount)
        assertEquals(secondNodeUpdatesAtHandoff, secondNodeUpdateCount)
    }

    @Test
    fun sharedState_whenZeroSizedNodeRegainsOwnership_updatesContainerSize() {
        val atlas = createTextureAtlas()
        val state = ParticlesState(maxParticles = 10)
        var showSecondBox by mutableStateOf(true)

        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                Box(Modifier.size(0.dp).particles(state, atlas) { _, _ -> })
                if (showSecondBox) {
                    Box(Modifier.size(80.dp).particles(state, atlas) { _, _ -> })
                }
            }
        }

        rule.runOnIdle { assertEquals(Size(80f, 80f), state.containerSize) }

        showSecondBox = false
        rule.runOnIdle { assertEquals(Size.Zero, state.containerSize) }
    }

    @Test
    fun sharedState_whenMovedBetweenNodes_rebindsWithoutThrowing() {
        val atlas = createTextureAtlas()
        val state = ParticlesState(maxParticles = 10)
        var useFirstBox by mutableStateOf(true)

        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                if (useFirstBox) {
                    Box(Modifier.size(50.dp).particles(state, atlas) { _, _ -> })
                } else {
                    Box(Modifier.size(80.dp).particles(state, atlas) { _, _ -> })
                }
            }
        }

        rule.runOnIdle { assertEquals(Size(50f, 50f), state.containerSize) }
        useFirstBox = false
        rule.runOnIdle { assertEquals(Size(80f, 80f), state.containerSize) }
    }

    @Test
    fun sharedState_acrossSharedElementTransition_doesNotThrow() {
        val atlas = createTextureAtlas()
        val state = ParticlesState(maxParticles = 10)
        var showDetails by mutableStateOf(false)

        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                SharedTransitionLayout {
                    AnimatedContent(targetState = showDetails) { details ->
                        Box(
                            Modifier.sharedElement(
                                    rememberSharedContentState(key = "particles"),
                                    animatedVisibilityScope = this@AnimatedContent,
                                )
                                .size(if (details) 80.dp else 50.dp)
                                .particles(state, atlas) { _, _ -> }
                        )
                    }
                }
            }
        }

        rule.mainClock.autoAdvance = false
        showDetails = true
        // Both the exiting and entering content stay attached while the transition runs.
        repeat(3) { rule.mainClock.advanceTimeByFrame() }
        rule.mainClock.autoAdvance = true

        rule.runOnIdle { assertEquals(Size(80f, 80f), state.containerSize) }
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.Q)
    @Test
    fun particles_eachFrame_invokesUpdateWithDeltaTime() {
        rule.mainClock.autoAdvance = false
        val atlas = createTextureAtlas()
        val state = ParticlesState(maxParticles = 10)
        state.spawn(1) { _, _ -> }
        val observedDeltaTimes = mutableListOf<Long>()

        rule.setContent {
            Box(
                Modifier.size(50.dp).particles(state, atlas) { _, _ ->
                    observedDeltaTimes.add(deltaTimeNanos)
                }
            )
        }

        // First frame establishes baseline timestamp without invoking onUpdate
        rule.mainClock.advanceTimeByFrame()
        assertEquals(0, observedDeltaTimes.size)

        // Second frame advances by 16ms (16_000_000 ns)
        rule.mainClock.advanceTimeByFrame()
        assertEquals(1, observedDeltaTimes.size)
        assertEquals(16_000_000L, observedDeltaTimes[0])

        // Third frame advances by another 16ms (16_000_000 ns)
        rule.mainClock.advanceTimeByFrame()
        assertEquals(2, observedDeltaTimes.size)
        assertEquals(16_000_000L, observedDeltaTimes[1])
    }

    @Test
    fun particles_whenEmpty_pausesUpdates() {
        rule.mainClock.autoAdvance = false
        val atlas = createTextureAtlas()
        val state = ParticlesState(maxParticles = 10)
        var updateCount = 0

        rule.setContent {
            Box(Modifier.size(50.dp).particles(state, atlas) { _, _ -> updateCount++ })
        }

        repeat(5) { rule.mainClock.advanceTimeByFrame() }
        assertEquals(0, updateCount)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.Q)
    @Test
    fun particles_whenParticlesSpawned_resumesUpdates() {
        rule.mainClock.autoAdvance = false
        val atlas = createTextureAtlas()
        val state = ParticlesState(maxParticles = 10)
        val observedDeltaTimes = mutableListOf<Long>()

        rule.setContent {
            Box(
                Modifier.size(50.dp).particles(state, atlas) { _, _ ->
                    observedDeltaTimes.add(deltaTimeNanos)
                }
            )
        }

        // Advance several frames while idle so virtual clock moves forward before spawn
        repeat(5) { rule.mainClock.advanceTimeByFrame() }

        // Spawn a particle: loop wakes up, establishes a fresh baseline frame, then updates
        rule.runOnUiThread { state.spawn(1) { _, _ -> } }
        rule.mainClock.advanceTimeByFrame() // Snapshot apply + baseline frame
        assertEquals(0, observedDeltaTimes.size)

        rule.mainClock.advanceTimeByFrame() // First simulation delta frame (16ms, not idle gap)
        assertEquals(1, observedDeltaTimes.size)
        assertEquals(16_000_000L, observedDeltaTimes[0])
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.Q)
    @Test
    fun particles_whenAllParticlesDeactivated_pausesUpdates() {
        rule.mainClock.autoAdvance = false
        val atlas = createTextureAtlas()
        val state = ParticlesState(maxParticles = 10)
        state.spawn(1) { _, _ -> }
        var updateCount = 0

        rule.setContent {
            Box(
                Modifier.size(50.dp).particles(state, atlas) { _, _ ->
                    updateCount++
                    deactivate()
                }
            )
        }

        rule.mainClock.advanceTimeByFrame() // Baseline frame
        rule.mainClock
            .advanceTimeByFrame() // Particle updates once and deactivates (activeCount = 0)
        assertEquals(0, state.activeCount)
        assertEquals(1, updateCount)

        repeat(5) { rule.mainClock.advanceTimeByFrame() }
        assertEquals(1, updateCount)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.Q)
    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun particles_withLargeFrameGap_clampsDeltaTime() {
        rule.mainClock.autoAdvance = false
        val atlas = createTextureAtlas()
        val state = ParticlesState(maxParticles = 10)
        state.spawn(1) { _, _ -> }
        val observedDeltaTimes = mutableListOf<Long>()
        var injectFrameGap = true

        rule.setContent {
            Box(
                Modifier.size(50.dp).particles(state, atlas) { _, _ ->
                    observedDeltaTimes.add(deltaTimeNanos)
                    if (injectFrameGap) {
                        injectFrameGap = false
                        // Advance virtual clock by 500ms before the next frame is scheduled
                        rule.mainClock.scheduler.advanceTimeBy(500L)
                    }
                }
            )
        }

        // Frame 1: establishes baseline timestamp
        rule.mainClock.advanceTimeByFrame()
        assertEquals(0, observedDeltaTimes.size)

        // Frame 2: normal 16ms frame; injects a 500ms gap before Frame 3 is scheduled
        rule.mainClock.advanceTimeByFrame()
        assertEquals(1, observedDeltaTimes.size)
        assertEquals(16_000_000L, observedDeltaTimes[0])

        // Frame 3: 516ms elapsed since Frame 2, clamped to 100_000_000L (MaxFrameDeltaTimeNanos)
        rule.mainClock.advanceTimeByFrame()
        assertEquals(2, observedDeltaTimes.size)
        assertEquals(100_000_000L, observedDeltaTimes[1])
    }

    @Test
    fun particleEmitter_negativeParticlesPerSecond_throws() {
        assertThrows(IllegalArgumentException::class.java) {
            ParticleEmitter<Unit>(particlesPerSecond = -1f) { _, _ -> }
        }
    }

    @Test
    fun particleEmitter_nonFiniteParticlesPerSecond_throws() {
        assertThrows(IllegalArgumentException::class.java) {
            ParticleEmitter<Unit>(particlesPerSecond = Float.NaN) { _, _ -> }
        }
        assertThrows(IllegalArgumentException::class.java) {
            ParticleEmitter<Unit>(particlesPerSecond = Float.POSITIVE_INFINITY) { _, _ -> }
        }
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.Q)
    @Test
    fun emitter_acrossFrames_accumulatesAndSpawnsParticles() {
        rule.mainClock.autoAdvance = false
        val atlas = createTextureAtlas()
        val state = ParticlesState(maxParticles = 10)
        var totalSpawned = 0

        // At 25 particles/sec and 16ms (0.016s) per frame, each frame earns 0.4 particles
        val emitter = ParticleEmitter<Unit>(particlesPerSecond = 25f) { _, _ -> totalSpawned++ }

        rule.setContent {
            Box(
                Modifier.size(50.dp).particles(
                    state = state,
                    textureAtlas = atlas,
                    emitter = emitter,
                ) { _, _ ->
                }
            )
        }

        // Frame 1: establishes baseline timestamp
        rule.mainClock.advanceTimeByFrame()
        assertEquals(0, state.activeCount)

        // Frame 2 (+16ms): accumulator = 0.4 -> spawns 0
        rule.mainClock.advanceTimeByFrame()
        assertEquals(0, state.activeCount)

        // Frame 3 (+16ms): accumulator = 0.8 -> spawns 0
        rule.mainClock.advanceTimeByFrame()
        assertEquals(0, state.activeCount)

        // Frame 4 (+16ms): accumulator = 1.2 -> spawns 1, retains 0.2
        rule.mainClock.advanceTimeByFrame()
        assertEquals(1, state.activeCount)
        assertEquals(1, totalSpawned)

        // Frame 5 (+16ms): accumulator = 0.6 -> spawns 0
        rule.mainClock.advanceTimeByFrame()
        assertEquals(1, state.activeCount)

        // Frame 6 (+16ms): accumulator = 1.0 -> spawns 1, retains 0.0
        rule.mainClock.advanceTimeByFrame()
        assertEquals(2, state.activeCount)
        assertEquals(2, totalSpawned)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.Q)
    @Test
    fun emitter_withLargeParticlesPerSecond_capsAtMaxParticles() {
        rule.mainClock.autoAdvance = false
        val atlas = createTextureAtlas()
        val state = ParticlesState(maxParticles = 10)
        var rate by mutableStateOf(Float.MAX_VALUE)

        rule.setContent {
            Box(
                Modifier.size(50.dp).particles(
                    state = state,
                    textureAtlas = atlas,
                    emitter = ParticleEmitter(particlesPerSecond = rate) { _, _ -> },
                ) { _, _ ->
                }
            )
        }

        rule.mainClock.advanceTimeByFrame() // Baseline frame
        rule.mainClock.advanceTimeByFrame() // Float.MAX_VALUE * 0.016f capped at maxParticles (10)
        rule.mainClock.advanceTimeByFrame() // Second frame does not overflow to Infinity
        assertEquals(10, state.activeCount)

        // Lower rate to 25/sec (0.4/frame) and clear: remainder was drained, so next frame spawns 0
        rate = 25f
        rule.mainClock.advanceTimeByFrame() // Frame tick + recomposition applying 25/sec emitter
        rule.runOnUiThread { state.clear() }
        rule.mainClock.advanceTimeByFrame() // Post-change frame: 0.4 earned -> 0 spawned
        assertEquals(0, state.activeCount)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.Q)
    @Test
    fun emitter_whenParticlesPerSecondZero_pausesEmission() {
        rule.mainClock.autoAdvance = false
        val atlas = createTextureAtlas()
        val state = ParticlesState(maxParticles = 10)
        state.spawn(1) { _, _ -> }
        var emittedCount = 0
        var updateCount = 0

        rule.setContent {
            Box(
                Modifier.size(50.dp).particles(
                    state = state,
                    textureAtlas = atlas,
                    emitter = ParticleEmitter(particlesPerSecond = 0f) { _, _ -> emittedCount++ },
                ) { _, _ ->
                    updateCount++
                }
            )
        }

        rule.mainClock.advanceTimeByFrame() // Baseline frame
        repeat(3) { rule.mainClock.advanceTimeByFrame() }

        assertEquals(0, emittedCount)
        assertEquals(3, updateCount)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.Q)
    @Test
    fun emitter_whenReEnabledWithActiveParticles_doesNotResetFrameTiming() {
        rule.mainClock.autoAdvance = false
        val atlas = createTextureAtlas()
        val state = ParticlesState(maxParticles = 10)
        state.spawn(1) { _, _ -> }
        var emitter by mutableStateOf<ParticleEmitter<Unit>?>(null)
        val observedDeltaTimes = mutableListOf<Long>()

        rule.setContent {
            Box(
                Modifier.size(50.dp).particles(
                    state = state,
                    textureAtlas = atlas,
                    emitter = emitter,
                ) { _, _ ->
                    observedDeltaTimes.add(deltaTimeNanos)
                }
            )
        }

        rule.mainClock.advanceTimeByFrame() // Baseline frame
        rule.mainClock.advanceTimeByFrame() // First simulation delta frame (16ms)
        assertEquals(1, observedDeltaTimes.size)
        assertEquals(16_000_000L, observedDeltaTimes[0])

        emitter = ParticleEmitter(particlesPerSecond = 25f) { _, _ -> }
        rule.mainClock.advanceTimeByFrame() // Frame tick + recomposition applying emitter
        rule.mainClock.advanceTimeByFrame() // Post-enable frame: still 16ms delta, no new baseline
        assertEquals(3, observedDeltaTimes.size)
        assertEquals(16_000_000L, observedDeltaTimes[1])
        assertEquals(16_000_000L, observedDeltaTimes[2])
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.Q)
    @Test
    fun emitter_whenEnabledWhileIdle_startsEmissionWithFreshBaseline() {
        rule.mainClock.autoAdvance = false
        val atlas = createTextureAtlas()
        val state = ParticlesState(maxParticles = 10)
        var emitter by mutableStateOf<ParticleEmitter<Unit>?>(null)

        rule.setContent {
            Box(
                Modifier.size(50.dp).particles(
                    state = state,
                    textureAtlas = atlas,
                    emitter = emitter,
                ) { _, _ ->
                }
            )
        }

        // Advance several frames while idle so virtual clock moves forward before enabling emitter
        repeat(5) { rule.mainClock.advanceTimeByFrame() }
        assertEquals(0, state.activeCount)

        // Enable emitter at 100 particles/sec: wakes loop with fresh baseline, then spawns 1
        // particle on the first 16ms delta (100 * 0.016 = 1.6 -> 1, not idle gap 100 * 0.1 = 10)
        emitter = ParticleEmitter(particlesPerSecond = 100f) { _, _ -> }
        rule.mainClock.advanceTimeByFrame() // Recomposition applying emitter
        rule.mainClock.advanceTimeByFrame() // Baseline frame
        assertEquals(0, state.activeCount)

        rule.mainClock.advanceTimeByFrame() // First 16ms delta frame
        assertEquals(1, state.activeCount)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.Q)
    @Test
    fun emitter_whenEmpty_skipsRedrawUntilParticleSpawns() {
        rule.mainClock.autoAdvance = false
        val atlas = createTextureAtlas()
        val state = ParticlesState(maxParticles = 10)
        var drawCount = 0

        // At 25 particles/sec and 16ms per frame, each frame earns 0.4 particles
        val emitter = ParticleEmitter<Unit>(particlesPerSecond = 25f) { _, _ -> }

        rule.setContent {
            Box(
                Modifier.size(50.dp)
                    .drawBehind { drawCount++ }
                    .particles(state = state, textureAtlas = atlas, emitter = emitter) { _, _ -> }
            )
        }
        rule.runOnIdle { assertEquals(1, drawCount) }

        // Frame 1 (baseline), Frame 2 (0.4), Frame 3 (0.8): 0 active particles -> no redraws
        repeat(3) {
            rule.mainClock.advanceTimeByFrame()
            rule.runOnIdle {
                assertEquals(0, state.activeCount)
                assertEquals(1, drawCount)
            }
        }

        // Frame 4 (1.2): spawns 1 particle -> redraws
        rule.mainClock.advanceTimeByFrame()
        rule.runOnIdle {
            assertEquals(1, state.activeCount)
            assertEquals(2, drawCount)
        }
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.Q)
    @Test
    fun emitter_whenLastParticleDeactivates_redrawsOnceToClear() {
        rule.mainClock.autoAdvance = false
        val atlas = createTextureAtlas()
        val state = ParticlesState(maxParticles = 10)
        state.spawn(1) { _, _ -> }
        var drawCount = 0

        val emitter = ParticleEmitter<Unit>(particlesPerSecond = 25f) { _, _ -> }

        rule.setContent {
            Box(
                Modifier.size(50.dp)
                    .drawBehind { drawCount++ }
                    .particles(state = state, textureAtlas = atlas, emitter = emitter) { _, _ ->
                        deactivate()
                    }
            )
        }

        rule.mainClock.advanceTimeByFrame() // Baseline frame
        val drawsBeforeDeactivate = rule.runOnIdle { drawCount }

        // Active particle deactivates (1 -> 0) and 0 new particles spawn (0.4) -> redraws to clear
        rule.mainClock.advanceTimeByFrame()
        rule.runOnIdle {
            assertEquals(0, state.activeCount)
            assertEquals(drawsBeforeDeactivate + 1, drawCount)
        }

        // Next frame still has 0 active particles (0.8) -> no redraw
        rule.mainClock.advanceTimeByFrame()
        rule.runOnIdle {
            assertEquals(0, state.activeCount)
            assertEquals(drawsBeforeDeactivate + 1, drawCount)
        }
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.Q)
    @Test
    fun motionDurationScale_scalesUpdateDeltaTime() {
        rule.mainClock.autoAdvance = false
        motionDurationScale.scaleFactor = 2f
        val atlas = createTextureAtlas()
        val state = ParticlesState(maxParticles = 10)
        state.spawn(1) { _, _ -> }
        val observedDeltaTimes = mutableListOf<Long>()

        rule.setContent {
            Box(
                Modifier.size(50.dp).particles(state, atlas) { _, _ ->
                    observedDeltaTimes.add(deltaTimeNanos)
                }
            )
        }

        rule.mainClock.advanceTimeByFrame() // Baseline frame
        rule.mainClock.advanceTimeByFrame() // 16ms at 2x duration scale -> 8ms
        assertEquals(1, observedDeltaTimes.size)
        assertEquals(8_000_000L, observedDeltaTimes[0])

        motionDurationScale.scaleFactor = 0.5f
        rule.mainClock.advanceTimeByFrame() // 16ms at 0.5x duration scale -> 32ms
        assertEquals(2, observedDeltaTimes.size)
        assertEquals(32_000_000L, observedDeltaTimes[1])
    }

    @Test
    fun motionDurationScale_whenZero_clearsParticlesWithoutUpdating() {
        rule.mainClock.autoAdvance = false
        motionDurationScale.scaleFactor = 0f
        val atlas = createTextureAtlas()
        val state = ParticlesState(maxParticles = 10)
        state.spawn(3) { _, _ -> }
        var updateCount = 0

        rule.setContent {
            Box(Modifier.size(50.dp).particles(state, atlas) { _, _ -> updateCount++ })
        }

        rule.mainClock.advanceTimeByFrame()
        assertEquals(0, state.activeCount)
        assertEquals(0, updateCount)

        // Particles spawned while motion is disabled are cleared on the next frame
        rule.runOnUiThread { state.spawn(2) { _, _ -> } }
        rule.mainClock.advanceTimeByFrame()
        assertEquals(0, state.activeCount)
        assertEquals(0, updateCount)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.Q)
    @Test
    fun motionDurationScale_whenRestoredFromZero_resumesEmitter() {
        rule.mainClock.autoAdvance = false
        motionDurationScale.scaleFactor = 0f
        val atlas = createTextureAtlas()
        val state = ParticlesState(maxParticles = 10)
        var emittedCount = 0
        val emitter = ParticleEmitter<Unit>(particlesPerSecond = 100f) { _, _ -> emittedCount++ }

        rule.setContent {
            Box(
                Modifier.size(50.dp).particles(
                    state = state,
                    textureAtlas = atlas,
                    emitter = emitter,
                ) { _, _ ->
                }
            )
        }

        repeat(5) { rule.mainClock.advanceTimeByFrame() }
        assertEquals(0, emittedCount)

        // Re-enabling wakes the loop with a fresh baseline, then spawns 1 particle on the first
        // 16ms delta (100 * 0.016 = 1.6 -> 1)
        motionDurationScale.scaleFactor = 1f
        rule.mainClock.advanceTimeByFrame() // Snapshot apply + baseline frame
        assertEquals(0, emittedCount)

        rule.mainClock.advanceTimeByFrame() // First 16ms delta frame
        assertEquals(1, emittedCount)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.Q)
    @Test
    fun particles_withChildContent_drawsAboveContent() {
        val atlas = createTextureAtlas()
        val state = ParticlesState(maxParticles = 1)
        state.spawn(1) { particle, _ ->
            particle.centerX = 10f
            particle.centerY = 10f
            particle.width = 10f
            particle.height = 10f
            particle.color = Color.Red
        }

        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                Box(
                    Modifier.size(20.dp).testTag("particleBox").particles(
                        state = state,
                        textureAtlas = atlas,
                    ) { _, _ ->
                    },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(Modifier.size(20.dp).background(Color.Blue))
                }
            }
        }

        val pixelMap = rule.onNodeWithTag("particleBox").captureToImage().toPixelMap()
        // Center [5..14, 5..14] shows the Red particle drawn on top of child content
        assertEquals(Color.Red, pixelMap[10, 10])
        // Outer region shows the Blue child content drawn underneath
        assertEquals(Color.Blue, pixelMap[2, 2])
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.Q)
    @Test
    fun spawn_redrawsImmediately() {
        rule.mainClock.autoAdvance = false
        val atlas = createTextureAtlas()
        val state = ParticlesState(maxParticles = 1)

        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                Box(
                    Modifier.size(20.dp).testTag("particleBox").background(Color.Blue).particles(
                        state = state,
                        textureAtlas = atlas,
                    ) { _, _ ->
                    }
                )
            }
        }

        assertEquals(
            Color.Blue,
            rule.onNodeWithTag("particleBox").captureToImage().toPixelMap()[10, 10],
        )

        rule.runOnIdle {
            state.spawn(1) { particle, _ ->
                particle.centerX = 10f
                particle.centerY = 10f
                particle.width = 20f
                particle.height = 20f
                particle.color = Color.Red
            }
        }
        assertEquals(
            Color.Red,
            rule.onNodeWithTag("particleBox").captureToImage().toPixelMap()[10, 10],
        )
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.Q)
    @Test
    fun clear_redrawsImmediately() {
        rule.mainClock.autoAdvance = false
        val atlas = createTextureAtlas()
        val state = ParticlesState(maxParticles = 1)
        state.spawn(1) { particle, _ ->
            particle.centerX = 10f
            particle.centerY = 10f
            particle.width = 20f
            particle.height = 20f
            particle.color = Color.Red
        }

        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                Box(
                    Modifier.size(20.dp).testTag("particleBox").background(Color.Blue).particles(
                        state = state,
                        textureAtlas = atlas,
                    ) { _, _ ->
                    }
                )
            }
        }

        assertEquals(
            Color.Red,
            rule.onNodeWithTag("particleBox").captureToImage().toPixelMap()[10, 10],
        )

        rule.runOnIdle { state.clear() }
        assertEquals(
            Color.Blue,
            rule.onNodeWithTag("particleBox").captureToImage().toPixelMap()[10, 10],
        )
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.Q)
    @Test
    fun drawParticles_whenUpdatedWithSameActiveCount_redraws() {
        val atlas = createTextureAtlas()
        val state = ParticlesState(maxParticles = 1)
        state.spawn(1) { particle, _ ->
            particle.centerX = 10f
            particle.centerY = 10f
            particle.width = 20f
            particle.height = 20f
            particle.color = Color.Red
        }

        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                Canvas(Modifier.size(20.dp).testTag("particleCanvas")) {
                    drawParticles(state = state, textureAtlas = atlas)
                }
            }
        }

        assertEquals(
            Color.Red,
            rule.onNodeWithTag("particleCanvas").captureToImage().toPixelMap()[10, 10],
        )

        rule.runOnIdle { state.update(16_000_000L) { particle, _ -> particle.color = Color.Blue } }

        assertEquals(
            Color.Blue,
            rule.onNodeWithTag("particleCanvas").captureToImage().toPixelMap()[10, 10],
        )
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.Q)
    @Test
    fun particles_withDrawParticles_redrawsBoth() {
        rule.mainClock.autoAdvance = false
        val atlas = createTextureAtlas()
        val state = ParticlesState(maxParticles = 1)
        state.spawn(1) { particle, _ ->
            particle.centerX = 10f
            particle.centerY = 10f
            particle.width = 20f
            particle.height = 20f
            particle.color = Color.Red
        }

        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                Row {
                    Box(
                        Modifier.size(20.dp).testTag("particleBox").particles(state, atlas) {
                            particle,
                            _ ->
                            particle.color = Color.Green
                        }
                    )
                    Canvas(Modifier.size(20.dp).testTag("mirrorCanvas")) {
                        drawParticles(state = state, textureAtlas = atlas)
                    }
                }
            }
        }

        rule.mainClock.advanceTimeByFrame() // Baseline frame
        assertEquals(
            Color.Red,
            rule.onNodeWithTag("particleBox").captureToImage().toPixelMap()[10, 10],
        )
        assertEquals(
            Color.Red,
            rule.onNodeWithTag("mirrorCanvas").captureToImage().toPixelMap()[10, 10],
        )

        rule.mainClock.advanceTimeByFrame() // Updates particle color to Green
        assertEquals(
            Color.Green,
            rule.onNodeWithTag("particleBox").captureToImage().toPixelMap()[10, 10],
        )
        assertEquals(
            Color.Green,
            rule.onNodeWithTag("mirrorCanvas").captureToImage().toPixelMap()[10, 10],
        )
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.Q)
    @Test
    fun simulateParticles_withDrawParticles_updatesAndDrawsInCustomOrder() {
        rule.mainClock.autoAdvance = false
        val atlas = createTextureAtlas()
        val state = ParticlesState(maxParticles = 1)
        state.spawn(1) { particle, _ ->
            particle.centerX = 10f
            particle.centerY = 10f
            particle.width = 12f
            particle.height = 12f
            particle.color = Color.Red
        }

        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                Canvas(
                    Modifier.size(20.dp).testTag("particleCanvas").simulateParticles(state) {
                        particle,
                        _ ->
                        particle.color = Color.Green
                    }
                ) {
                    drawRect(Color.Blue)
                    drawParticles(state = state, textureAtlas = atlas)
                    drawRect(color = Color.Yellow, size = Size(8f, 8f))
                }
            }
        }

        rule.mainClock.advanceTimeByFrame() // Baseline frame
        var pixelMap = rule.onNodeWithTag("particleCanvas").captureToImage().toPixelMap()
        assertEquals(Color.Blue, pixelMap[18, 18])
        assertEquals(Color.Red, pixelMap[10, 10])
        // Foreground drawn after drawParticles renders on top of the particle
        assertEquals(Color.Yellow, pixelMap[5, 5])

        rule.mainClock.advanceTimeByFrame() // Updates particle color to Green
        pixelMap = rule.onNodeWithTag("particleCanvas").captureToImage().toPixelMap()
        assertEquals(Color.Blue, pixelMap[18, 18])
        assertEquals(Color.Green, pixelMap[10, 10])
        assertEquals(Color.Yellow, pixelMap[5, 5])
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.Q)
    @Test
    fun simulateParticles_whenOnUpdateChanges_usesNewCallback() {
        rule.mainClock.autoAdvance = false
        val state = ParticlesState(maxParticles = 1).apply { spawn(1) { _, _ -> } }
        var stepX by mutableStateOf(10f)
        var lastCenterX = 0f

        rule.setContent {
            val currentStepX = stepX
            Box(
                Modifier.size(50.dp).simulateParticles(state) { particle, _ ->
                    particle.centerX += currentStepX
                    lastCenterX = particle.centerX
                }
            )
        }

        rule.mainClock.advanceTimeByFrame() // Baseline frame
        rule.mainClock.advanceTimeByFrame()
        assertEquals(10f, lastCenterX, 0f)

        stepX = 25f
        rule.mainClock.advanceTimeByFrame() // Frame tick + recomposition updating onUpdate
        rule.mainClock.advanceTimeByFrame() // Runs updated onUpdate (+25f)
        assertEquals(45f, lastCenterX, 0f)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.Q)
    @Test
    fun simulateParticles_sharedStateWithParticles_handsOffOwnership() {
        val atlas = createTextureAtlas()
        val state = ParticlesState(maxParticles = 1)
        state.spawn(1) { particle, _ ->
            particle.centerX = 10f
            particle.centerY = 10f
            particle.width = 20f
            particle.height = 20f
            particle.color = Color.Red
        }
        var showSimulateNode by mutableStateOf(true)

        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                Row {
                    Box(
                        Modifier.size(20.dp)
                            .testTag("particlesBox")
                            .background(Color.Blue)
                            .particles(state, atlas) { _, _ -> }
                    )
                    if (showSimulateNode) {
                        Box(Modifier.size(40.dp).simulateParticles(state) { _, _ -> })
                    }
                }
            }
        }

        // While simulateParticles is the most recently attached node, particlesBox does not draw
        rule.runOnIdle { assertEquals(Size(40f, 40f), state.containerSize) }
        assertEquals(
            Color.Blue,
            rule.onNodeWithTag("particlesBox").captureToImage().toPixelMap()[10, 10],
        )

        // When simulateParticles detaches, particlesBox regains ownership and draws
        showSimulateNode = false
        rule.runOnIdle { assertEquals(Size(20f, 20f), state.containerSize) }
        assertEquals(
            Color.Red,
            rule.onNodeWithTag("particlesBox").captureToImage().toPixelMap()[10, 10],
        )
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.Q)
    @Test
    fun simulateParticles_motionDurationScaleZero_doesNotFlashOnSpawn() {
        rule.mainClock.autoAdvance = false
        motionDurationScale.scaleFactor = 0f
        val atlas = createTextureAtlas()
        val state = ParticlesState(maxParticles = 1)

        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                Canvas(
                    Modifier.size(20.dp).testTag("particleCanvas").simulateParticles(state) { _, _
                        ->
                    }
                ) {
                    drawRect(Color.Blue)
                    drawParticles(state = state, textureAtlas = atlas)
                }
            }
        }

        // Spawn while MotionDurationScale == 0f: drawParticles must suppress drawing immediately,
        // before the next frame's stepFrame clears the state.
        rule.runOnIdle {
            state.spawn(1) { particle, _ ->
                particle.centerX = 10f
                particle.centerY = 10f
                particle.width = 20f
                particle.height = 20f
                particle.color = Color.Red
            }
        }
        assertEquals(1, state.activeCount)
        assertEquals(
            Color.Blue,
            rule.onNodeWithTag("particleCanvas").captureToImage().toPixelMap()[10, 10],
        )

        rule.mainClock.advanceTimeByFrame()
        assertEquals(0, state.activeCount)
    }

    @SdkSuppress(maxSdkVersion = Build.VERSION_CODES.P)
    @Test
    fun particles_whenRenderingNotSupported_clearsParticlesAndPausesSimulation() {
        rule.mainClock.autoAdvance = false
        val atlas = createTextureAtlas()
        val state = ParticlesState(maxParticles = 10)
        state.spawn(3) { _, _ -> }
        var emittedCount = 0
        var updateCount = 0
        val emitter = ParticleEmitter<Unit>(particlesPerSecond = 100f) { _, _ -> emittedCount++ }

        rule.setContent {
            Box(
                Modifier.size(50.dp).particles(
                    state = state,
                    textureAtlas = atlas,
                    emitter = emitter,
                ) { _, _ ->
                    updateCount++
                }
            )
        }

        repeat(3) { rule.mainClock.advanceTimeByFrame() }

        assertEquals(0, state.activeCount)
        assertEquals(0, emittedCount)
        assertEquals(0, updateCount)
    }

    private fun createTextureAtlas(color: Color = Color.White): TextureAtlas {
        val bitmap = ImageBitmap(32, 32)
        Canvas(bitmap).drawRect(0f, 0f, 32f, 32f, Paint().apply { this.color = color })
        return TextureAtlas(bitmap, listOf(IntRect(0, 0, 32, 32)))
    }
}
