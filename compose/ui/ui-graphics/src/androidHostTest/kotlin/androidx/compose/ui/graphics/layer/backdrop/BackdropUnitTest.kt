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

package androidx.compose.ui.graphics.layer.backdrop

import android.graphics.Canvas as NativeCanvas
import android.view.View
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.GraphicsContext
import androidx.compose.ui.graphics.OffsetEffect
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.decalBlurMarginPx
import androidx.compose.ui.graphics.withDrawPass
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(minSdk = 31)
class BackdropUnitTest {

    @Test
    fun backdropCaptureState_containsChecksSingleAndMultiBitFlags() {
        val sceneStale = BackdropCaptureState.SceneStale
        val captureStale = BackdropCaptureState.CaptureStale
        val blocked = BackdropCaptureState.Blocked
        val both = sceneStale + captureStale

        assertTrue(sceneStale in both)
        assertTrue(captureStale in both)
        assertTrue(both in both)
        assertFalse(blocked in both)

        // Multi-bit flag must require all bits, not just any overlapping bit.
        assertFalse(both in sceneStale)
        assertFalse((sceneStale + blocked) in both)

        val reduced = both - captureStale
        assertTrue(sceneStale in reduced)
        assertFalse(captureStale in reduced)
        assertFalse(both in reduced)
    }

    @Test
    fun backdropCaptureState_toStringListsActiveFlags() {
        assertEquals("BackdropCaptureState(None)", BackdropCaptureState(0).toString())
        assertEquals(
            "BackdropCaptureState(Blocked)",
            BackdropCaptureState.Blocked.toString(),
        )
        assertEquals(
            "BackdropCaptureState(SceneStale|Blocked)",
            (BackdropCaptureState.Blocked + BackdropCaptureState.SceneStale).toString(),
        )
    }

    @Test
    fun renderEffect_standaloneBlurEffect_marginAndAdaptation() {
        val clampBlur = BlurEffect(null, 20f, 20f, TileMode.Clamp)
        assertEquals(0, clampBlur.backdropCaptureMarginPx)
        assertSame(clampBlur, clampBlur.forBackdropCapture())

        val decalBlur = BlurEffect(null, 20f, 10f, TileMode.Decal)
        assertEquals(decalBlurMarginPx(20f), decalBlur.backdropCaptureMarginPx)
        assertTrue(decalBlur.backdropCaptureMarginPx > 0)
        assertSame(decalBlur, decalBlur.forBackdropCapture())

        val hugeDecalBlur = BlurEffect(null, 10_000f, 10_000f, TileMode.Decal)
        assertEquals(2048, hugeDecalBlur.backdropCaptureMarginPx)

        val zeroBlur = BlurEffect(null, 0f, 0f, TileMode.Decal)
        assertEquals(0, zeroBlur.backdropCaptureMarginPx)
        assertFalse(zeroBlur.isBackdropCaptureRequired)

        val nanBlur = BlurEffect(null, Float.NaN, 0f, TileMode.Decal)
        assertEquals(0, nanBlur.backdropCaptureMarginPx)
        assertFalse(nanBlur.isBackdropCaptureRequired)
        assertEquals(0, decalBlurMarginPx(Float.NaN))
    }

    @Test
    fun renderEffect_chainedBlurEffect_marginCombinesAndRespectsOuterTileMode() {
        val innerDecal = BlurEffect(null, 10f, 10f, TileMode.Decal)
        val innerMargin = decalBlurMarginPx(10f)

        // Decal wrapping Decal combines margins and clamps to max.
        val decalOverDecal = BlurEffect(innerDecal, 20f, 20f, TileMode.Decal)
        assertEquals(
            innerMargin + decalBlurMarginPx(20f),
            decalOverDecal.backdropCaptureMarginPx,
        )
        assertSame(decalOverDecal, decalOverDecal.forBackdropCapture())

        val hugeDecalOverDecal =
            BlurEffect(BlurEffect(null, 5000f, 5000f, TileMode.Decal), 5000f, 5000f, TileMode.Decal)
        assertEquals(2048, hugeDecalOverDecal.backdropCaptureMarginPx)

        // Clamp wrapping Decal returns 0 margin.
        val clampOverDecal = BlurEffect(innerDecal, 20f, 20f, TileMode.Clamp)
        assertEquals(0, clampOverDecal.backdropCaptureMarginPx)

        // Decal wrapping Clamp uses outer Decal margin.
        val innerClamp = BlurEffect(null, 15f, 15f, TileMode.Clamp)
        val decalOverClamp = BlurEffect(innerClamp, 20f, 20f, TileMode.Decal)
        assertEquals(decalBlurMarginPx(20f), decalOverClamp.backdropCaptureMarginPx)

        // Zero-radius outer blur preserves inner Decal margin.
        val zeroOverDecal = BlurEffect(innerDecal, 0f, 0f, TileMode.Clamp)
        assertEquals(innerMargin, zeroOverDecal.backdropCaptureMarginPx)
        assertTrue(zeroOverDecal.isBackdropCaptureRequired)
    }

    @Test
    fun renderEffect_offsetEffect_marginAndForBackdropCapture() {
        val standalone = OffsetEffect(null, Offset(12f, -34f))
        assertEquals(0, standalone.backdropCaptureMarginPx)
        assertSame(standalone, standalone.forBackdropCapture())

        val innerClamp = BlurEffect(null, 10f, 10f, TileMode.Clamp)
        val offsetOverClamp = OffsetEffect(innerClamp, Offset(-15f, 8f))
        assertEquals(0, offsetOverClamp.backdropCaptureMarginPx)

        val innerDecal = BlurEffect(null, 10f, 10f, TileMode.Decal)
        val offsetOverDecal = OffsetEffect(innerDecal, Offset(-12.2f, 5f))
        assertEquals(
            decalBlurMarginPx(10f) + 13,
            offsetOverDecal.backdropCaptureMarginPx,
        )
        assertSame(offsetOverDecal, offsetOverDecal.forBackdropCapture())

        val hugeOffsetOverDecal = OffsetEffect(innerDecal, Offset(-5000f, 0f))
        assertEquals(2048, hugeOffsetOverDecal.backdropCaptureMarginPx)
    }

    @Test
    fun hostViewDrawPassTracker_nestedAndIgnoredPasses() {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        val container = FrameLayout(activity)
        val view = View(activity)
        container.addView(view)
        activity.setContentView(container)

        var active = true
        val tracker =
            HostViewDrawPassTracker(
                ownerView = view,
                isHostActive = { active },
                onDetached = {},
            )
        val hwCanvas = hardwareCanvas()
        val swCanvas = softwareCanvas()

        tracker.onActivate()

        // Without OnDrawListener signal while active, pass is ignored.
        assertFalse(tracker.beginDrawPass(hwCanvas, activeRecordingId = 0))
        assertFalse(tracker.isInPass)
        assertTrue(tracker.popIgnoredDrawPass())
        assertFalse(tracker.popIgnoredDrawPass())

        // Software canvas is ignored even after window draw signal.
        view.viewTreeObserver.dispatchOnDraw()
        assertFalse(tracker.beginDrawPass(swCanvas, activeRecordingId = 0))
        assertFalse(tracker.isInPass)
        assertTrue(tracker.popIgnoredDrawPass())

        // Non-zero activeRecordingId is ignored.
        view.viewTreeObserver.dispatchOnDraw()
        assertFalse(tracker.beginDrawPass(hwCanvas, activeRecordingId = 1))
        assertFalse(tracker.isInPass)
        assertTrue(tracker.popIgnoredDrawPass())

        // Valid window draw pass enters tracking; nested pass is ignored until popped.
        view.viewTreeObserver.dispatchOnDraw()
        assertTrue(tracker.beginDrawPass(hwCanvas, activeRecordingId = 0))
        assertTrue(tracker.isInPass)
        assertTrue(tracker.isPassCanvas(hwCanvas))

        assertFalse(tracker.beginDrawPass(hwCanvas, activeRecordingId = 0))
        assertTrue(tracker.isInPass)
        assertTrue(tracker.popIgnoredDrawPass())
        assertFalse(tracker.popIgnoredDrawPass())

        tracker.endDrawPass()
        assertFalse(tracker.isInPass)
        assertFalse(tracker.isPassCanvas(hwCanvas))

        tracker.onDeactivate()
        active = false
    }

    @Test
    fun hostViewDrawPassTracker_midPassActivationAndEpochTracking() {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        val view = View(activity)
        activity.setContentView(view)

        val tracker =
            HostViewDrawPassTracker(
                ownerView = view,
                isHostActive = { true },
                onDetached = {},
            )

        // Fresh activation has not observed a window pass yet, so pre-pass draws are not tainted.
        tracker.onActivate()
        assertFalse(tracker.isObservingWindowPass)
        assertFalse(tracker.hasObservedPassInEpoch)

        assertTrue(tracker.startObservingWindowPass())
        assertTrue(tracker.isObservingWindowPass)
        assertTrue(tracker.hasObservedPassInEpoch)
        assertFalse(tracker.startObservingWindowPass())

        // Stopping observation keeps hasObservedPassInEpoch true for the remainder of the epoch.
        tracker.stopObservingWindowPass()
        assertFalse(tracker.isObservingWindowPass)
        assertTrue(tracker.hasObservedPassInEpoch)

        // Deactivation resets the epoch flag.
        tracker.onDeactivate()
        assertFalse(tracker.isObservingWindowPass)
        assertFalse(tracker.hasObservedPassInEpoch)
    }

    @Test
    fun hostViewDrawPassTracker_detachAndReattachResetsPassState() {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        val container = FrameLayout(activity)
        val view = View(activity)
        container.addView(view)
        activity.setContentView(container)

        var detachCount = 0
        val tracker =
            HostViewDrawPassTracker(
                ownerView = view,
                isHostActive = { true },
                onDetached = { detachCount++ },
            )
        val hwCanvas = hardwareCanvas()

        tracker.onActivate()
        view.viewTreeObserver.dispatchOnDraw()
        assertTrue(tracker.beginDrawPass(hwCanvas, activeRecordingId = 0))
        assertTrue(tracker.startObservingWindowPass())
        // Push one ignored nested pass to verify detach resets ignoredDrawPassDepth too.
        assertFalse(tracker.beginDrawPass(hwCanvas, activeRecordingId = 0))

        // Detaching clears active pass state and invokes onDetached.
        container.removeView(view)
        assertEquals(1, detachCount)
        assertFalse(tracker.isInPass)
        assertFalse(tracker.isObservingWindowPass)
        assertFalse(tracker.popIgnoredDrawPass())

        // Detached view cannot start a draw pass.
        assertFalse(tracker.beginDrawPass(hwCanvas, activeRecordingId = 0))
        assertTrue(tracker.popIgnoredDrawPass())

        // Reattaching reinstalls the draw listener so subsequent passes succeed.
        container.addView(view)
        view.viewTreeObserver.dispatchOnDraw()
        assertTrue(tracker.beginDrawPass(hwCanvas, activeRecordingId = 0))
        assertTrue(tracker.isInPass)
        tracker.endDrawPass()
        tracker.onDeactivate()
    }

    @Test
    fun withDrawPass_nonLocalReturnCompletesAndExceptionAborts() {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        val container = FrameLayout(activity)
        activity.setContentView(container)

        val graphicsContext = GraphicsContext(container)
        val provider = graphicsContext as BackdropHostProvider
        val layer = graphicsContext.createGraphicsLayer()
        layer.backdropRenderEffect = BlurEffect(10f, 10f, TileMode.Clamp)
        assertTrue(provider.activeBackdropHost?.isActive == true)

        // Clearing the last effect defers deactivation until a draw pass completes normally.
        layer.backdropRenderEffect = null
        assertTrue(provider.activeBackdropHost?.isActive == true)

        val hwCanvas = hardwareCanvas()

        // An exception inside block aborts the pass and leaves deactivation pending.
        container.viewTreeObserver.dispatchOnDraw()
        var threw = false
        try {
            graphicsContext.withDrawPass(hwCanvas) { throw IllegalStateException("boom") }
        } catch (_: IllegalStateException) {
            threw = true
        }
        assertTrue(threw)
        assertTrue(provider.activeBackdropHost?.isActive == true)

        // A non-local return inside inline withDrawPass is a normal exit and completes the pass.
        fun drawWithEarlyReturn() {
            graphicsContext.withDrawPass(hwCanvas) {
                return
            }
        }
        container.viewTreeObserver.dispatchOnDraw()
        drawWithEarlyReturn()
        assertTrue(provider.activeBackdropHost == null)

        graphicsContext.releaseGraphicsLayer(layer)
    }

    private fun hardwareCanvas(): NativeCanvas =
        object : NativeCanvas() {
            override fun isHardwareAccelerated(): Boolean = true
        }

    private fun softwareCanvas(): NativeCanvas =
        object : NativeCanvas() {
            override fun isHardwareAccelerated(): Boolean = false
        }
}
