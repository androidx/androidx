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

import android.content.Context
import android.graphics.Canvas as NativeCanvas
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.collection.MutableObjectList
import androidx.compose.testutils.captureToImage
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsContext
import androidx.compose.ui.graphics.OffsetEffect
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.TestActivity
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.graphics.withDrawPass
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.MediumTest
import androidx.test.filters.SdkSuppress
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@MediumTest
@SdkSuppress(minSdkVersion = 31)
@RunWith(AndroidJUnit4::class)
class BackdropRenderEffectGraphicsTest {

    @Test
    fun basicBackdropBlur_blursBehindLayerPixels() {
        runBackdropTest(width = 200, height = 200) { host ->
            host.runOnUiThread {
                val root = host.graphicsContext.createGraphicsLayer()
                val overlay =
                    host.graphicsContext.createGraphicsLayer().apply {
                        topLeft = IntOffset(40, 40)
                        backdropRenderEffect = BlurEffect(20f, 20f, TileMode.Clamp)
                        record(Density(1f), LayoutDirection.Ltr, IntSize(120, 120)) {}
                    }
                root.record(Density(1f), LayoutDirection.Ltr, IntSize(200, 200)) {
                    drawRect(Color.Red, size = Size(100f, 200f))
                    drawRect(Color.Blue, topLeft = Offset(100f, 0f), size = Size(100f, 200f))
                    drawLayer(overlay)
                }
                host.setRootLayerOnUiThread(root)
            }
            host.waitForSettledFrames()

            val pixels = host.capturePixels()
            assertColorNear(Color.Red, pixels[10, 100])
            assertColorNear(Color.Blue, pixels[190, 100])
            assertBlurredRedBlue(pixels[100, 100])
        }
    }

    @Test
    fun siblingBackdropLayersUnderSameParent_bothRenderBlurredBackdrops() {
        runBackdropTest(width = 200, height = 200) { host ->
            host.runOnUiThread {
                val root = host.graphicsContext.createGraphicsLayer()
                val topOverlay =
                    host.graphicsContext.createGraphicsLayer().apply {
                        topLeft = IntOffset(40, 20)
                        backdropRenderEffect = BlurEffect(20f, 20f, TileMode.Clamp)
                        record(Density(1f), LayoutDirection.Ltr, IntSize(120, 60)) {}
                    }
                val bottomOverlay =
                    host.graphicsContext.createGraphicsLayer().apply {
                        topLeft = IntOffset(40, 120)
                        backdropRenderEffect = BlurEffect(20f, 20f, TileMode.Clamp)
                        record(Density(1f), LayoutDirection.Ltr, IntSize(120, 60)) {}
                    }
                root.record(Density(1f), LayoutDirection.Ltr, IntSize(200, 200)) {
                    drawRect(Color.Red, size = Size(100f, 200f))
                    drawRect(Color.Blue, topLeft = Offset(100f, 0f), size = Size(100f, 200f))
                    drawLayer(topOverlay)
                    drawLayer(bottomOverlay)
                }
                host.setRootLayerOnUiThread(root)
            }
            host.waitForSettledFrames()

            val pixels = host.capturePixels()
            assertBlurredRedBlue(pixels[100, 50])
            assertBlurredRedBlue(pixels[100, 150])
        }
    }

    @Test
    fun ownerWithoutDisplayListDuringBindSpine_drawsVisiblyAfterSubsequentRecord() {
        runBackdropTest(width = 200, height = 200) { host ->
            lateinit var overlay: GraphicsLayer
            host.runOnUiThread {
                val root = host.graphicsContext.createGraphicsLayer()
                // Set backdropRenderEffect before recording so bindSpine runs with no display list.
                overlay =
                    host.graphicsContext.createGraphicsLayer().apply {
                        topLeft = IntOffset(40, 40)
                        backdropRenderEffect = BlurEffect(20f, 20f, TileMode.Clamp)
                    }
                root.record(Density(1f), LayoutDirection.Ltr, IntSize(200, 200)) {
                    drawRect(Color.Red, size = Size(100f, 200f))
                    drawRect(Color.Blue, topLeft = Offset(100f, 0f), size = Size(100f, 200f))
                    drawLayer(overlay)
                }
                host.setRootLayerOnUiThread(root)
            }
            host.waitForSettledFrames()

            // Now record the owner layer and verify both its own content and backdrop render.
            host.runOnUiThread {
                overlay.record(Density(1f), LayoutDirection.Ltr, IntSize(120, 120)) {
                    drawRect(Color.Green, topLeft = Offset(0f, 0f), size = Size(20f, 20f))
                }
                host.view.invalidate()
            }
            host.waitForSettledFrames()

            val pixels = host.capturePixels()
            assertColorNear(Color.Green, pixels[50, 50])
            assertBlurredRedBlue(pixels[100, 100])
        }
    }

    @Test
    fun releasingBackdropLayerWhileReferenced_releasesCaptureAndDeactivatesHost() {
        runBackdropTest(width = 200, height = 200) { host ->
            lateinit var overlay: GraphicsLayer
            host.runOnUiThread {
                val root = host.graphicsContext.createGraphicsLayer()
                overlay =
                    host.graphicsContext.createGraphicsLayer().apply {
                        topLeft = IntOffset(40, 40)
                        backdropRenderEffect = BlurEffect(20f, 20f, TileMode.Clamp)
                        record(Density(1f), LayoutDirection.Ltr, IntSize(120, 120)) {}
                    }
                root.record(Density(1f), LayoutDirection.Ltr, IntSize(200, 200)) {
                    drawRect(Color.Red, size = Size(100f, 200f))
                    drawRect(Color.Blue, topLeft = Offset(100f, 0f), size = Size(100f, 200f))
                    drawLayer(overlay)
                }
                host.setRootLayerOnUiThread(root)
            }
            host.waitForSettledFrames()

            val provider = host.graphicsContext as BackdropHostProvider
            host.runOnUiThread {
                assertNotNull(provider.activeBackdropHost)
                assertTrue("BackdropHost should be active", provider.activeBackdropHost!!.isActive)
                // Release overlay while root still references it (parentLayerUsages > 0).
                host.graphicsContext.releaseGraphicsLayer(overlay)
                assertNull((overlay.impl as? BackdropLayerImpl)?.capture)
            }
            host.waitForSettledFrames()

            host.runOnUiThread { assertNull(provider.activeBackdropHost) }
        }
    }

    @Test
    fun unwrappedOffSpineCulledLayer_hasNoPhantomSceneReferenceOrDuplicateCullEntry() {
        runBackdropTest(width = 600, height = 200) { host ->
            lateinit var root: GraphicsLayer
            lateinit var farLayer: GraphicsLayer
            lateinit var overlay: GraphicsLayer
            host.runOnUiThread {
                root = host.graphicsContext.createGraphicsLayer()
                // Positioned outside overlay's keptArea (0..80 + 256px cull margin = 336px).
                farLayer =
                    host.graphicsContext.createGraphicsLayer().apply {
                        topLeft = IntOffset(480, 0)
                        clip = true
                        record(Density(1f), LayoutDirection.Ltr, IntSize(60, 60)) {
                            drawRect(Color.Green)
                        }
                    }
                overlay =
                    host.graphicsContext.createGraphicsLayer().apply {
                        topLeft = IntOffset(0, 0)
                        backdropRenderEffect = BlurEffect(10f, 10f, TileMode.Clamp)
                        record(Density(1f), LayoutDirection.Ltr, IntSize(80, 80)) {}
                    }
                root.record(Density(1f), LayoutDirection.Ltr, IntSize(600, 200)) {
                    drawRect(Color.Red)
                    drawLayer(farLayer)
                    drawLayer(overlay)
                }
                host.setRootLayerOnUiThread(root)
            }
            host.waitForSettledFrames()

            // Trigger a second replay with cull active while farLayer is still unwrapped.
            host.runOnUiThread {
                root.record(Density(1f), LayoutDirection.Ltr, IntSize(600, 200)) {
                    drawRect(Color.Blue)
                    drawLayer(farLayer)
                    drawLayer(overlay)
                }
                host.view.invalidate()
            }
            host.waitForSettledFrames()

            host.runOnUiThread {
                val capture = (overlay.impl as BackdropLayerImpl).capture!!
                assertFalse(
                    "Culled layer should not be referenced by sceneLayer",
                    capture.sceneLayer.drawsChildLayer(farLayer),
                )
                var cullCount = 0
                for (i in 0 until capture.replayer.culledLayers.size) {
                    if (capture.replayer.culledLayers[i] === farLayer) cullCount++
                }
                assertTrue("Expected at most 1 cull entry, got $cullCount", cullCount <= 1)
            }
        }
    }

    @Test
    fun offSpineLayerWithRenderEffect_isNotFalselyCulled() {
        runBackdropTest(width = 600, height = 200) { host ->
            lateinit var root: GraphicsLayer
            lateinit var offsetLayer: GraphicsLayer
            lateinit var overlay: GraphicsLayer
            host.runOnUiThread {
                root = host.graphicsContext.createGraphicsLayer()
                // Clipped layer positioned outside keptArea, with a RenderEffect that can extend
                // outside its clipped bounds.
                offsetLayer =
                    host.graphicsContext.createGraphicsLayer().apply {
                        topLeft = IntOffset(480, 0)
                        clip = true
                        renderEffect = OffsetEffect(-440f, 0f)
                        record(Density(1f), LayoutDirection.Ltr, IntSize(60, 60)) {
                            drawRect(Color.Green)
                        }
                    }
                overlay =
                    host.graphicsContext.createGraphicsLayer().apply {
                        topLeft = IntOffset(0, 0)
                        backdropRenderEffect = BlurEffect(10f, 10f, TileMode.Clamp)
                        record(Density(1f), LayoutDirection.Ltr, IntSize(80, 80)) {}
                    }
                root.record(Density(1f), LayoutDirection.Ltr, IntSize(600, 200)) {
                    drawRect(Color.Red)
                    drawLayer(offsetLayer)
                    drawLayer(overlay)
                }
                host.setRootLayerOnUiThread(root)
            }
            host.waitForSettledFrames()

            // Trigger a culled replay and confirm offsetLayer is kept, not culled.
            host.runOnUiThread {
                root.record(Density(1f), LayoutDirection.Ltr, IntSize(600, 200)) {
                    drawRect(Color.Blue)
                    drawLayer(offsetLayer)
                    drawLayer(overlay)
                }
                host.view.invalidate()
            }
            host.waitForSettledFrames()

            host.runOnUiThread {
                val capture = (overlay.impl as BackdropLayerImpl).capture!!
                assertTrue("Expected cull to be active", capture.replayer.isCullActive)
                assertFalse(
                    "Layer with RenderEffect should not be culled",
                    capture.replayer.culledLayers.contains(offsetLayer),
                )
                assertTrue(
                    "Layer with RenderEffect should remain drawn by sceneLayer",
                    capture.sceneLayer.drawsChildLayer(offsetLayer),
                )
            }
        }
    }

    @Test
    fun clearingBackdropRenderEffectOnLiveLayer_deactivatesHostAndUnwrapsAndReleasesMirror() {
        runBackdropTest(width = 200, height = 200) { host ->
            lateinit var root: GraphicsLayer
            lateinit var overlay: GraphicsLayer
            lateinit var backdropHost: BackdropHost
            host.runOnUiThread {
                root = host.graphicsContext.createGraphicsLayer()
                // Set backdropRenderEffect BEFORE root.record { drawLayer(overlay) } so
                // isolatePathsToNewOwners resolves the pre-bind mirrored draw on overlay.
                overlay =
                    host.graphicsContext.createGraphicsLayer().apply {
                        topLeft = IntOffset(40, 40)
                        backdropRenderEffect = BlurEffect(20f, 20f, TileMode.Clamp)
                        record(Density(1f), LayoutDirection.Ltr, IntSize(120, 120)) {}
                    }
                root.record(Density(1f), LayoutDirection.Ltr, IntSize(200, 200)) {
                    drawRect(Color.Red, size = Size(100f, 200f))
                    drawRect(Color.Blue, topLeft = Offset(100f, 0f), size = Size(100f, 200f))
                    drawLayer(overlay)
                }
                host.setRootLayerOnUiThread(root)
            }
            host.waitForSettledFrames()

            val blurredPixels = host.capturePixels()
            assertBlurredRedBlue(blurredPixels[100, 100])

            host.runOnUiThread {
                backdropHost = overlay.backdropLayer?.backdropHost!!
                assertTrue("BackdropHost should be active", backdropHost.isActive)
                assertTrue("Overlay should be wrapped", overlay.impl is BackdropLayerImpl)
                overlay.backdropRenderEffect = null
                host.view.invalidate()
            }
            host.waitForSettledFrames()

            host.runOnUiThread {
                assertFalse("BackdropHost should deactivate", backdropHost.isActive)
                assertFalse("Overlay should unwrap", overlay.impl is BackdropLayerImpl)
                assertFalse("Root should unwrap", root.impl is BackdropLayerImpl)
                host.view.invalidate()
            }
            host.waitForSettledFrames()

            val clearedPixels = host.capturePixels()
            assertColorNear(Color.Red, clearedPixels[90, 100])
            assertColorNear(Color.Blue, clearedPixels[110, 100])
        }
    }

    @Test
    fun clearingSiblingBackdropRenderEffectsUnderSharedParent_deactivatesHostAndUnwrapsBoth() {
        runBackdropTest(width = 200, height = 200) { host ->
            lateinit var root: GraphicsLayer
            lateinit var overlayA: GraphicsLayer
            lateinit var overlayB: GraphicsLayer
            lateinit var backdropHost: BackdropHost
            host.runOnUiThread {
                root = host.graphicsContext.createGraphicsLayer()
                // Set backdropRenderEffect on both siblings BEFORE root.record so both hit
                // isolatePathsToNewOwners under the same shared ancestor.
                overlayA =
                    host.graphicsContext.createGraphicsLayer().apply {
                        topLeft = IntOffset(40, 20)
                        backdropRenderEffect = BlurEffect(20f, 20f, TileMode.Clamp)
                        record(Density(1f), LayoutDirection.Ltr, IntSize(120, 60)) {}
                    }
                overlayB =
                    host.graphicsContext.createGraphicsLayer().apply {
                        topLeft = IntOffset(40, 120)
                        backdropRenderEffect = BlurEffect(20f, 20f, TileMode.Clamp)
                        record(Density(1f), LayoutDirection.Ltr, IntSize(120, 60)) {}
                    }
                root.record(Density(1f), LayoutDirection.Ltr, IntSize(200, 200)) {
                    drawRect(Color.Red, size = Size(100f, 200f))
                    drawRect(Color.Blue, topLeft = Offset(100f, 0f), size = Size(100f, 200f))
                    drawLayer(overlayA)
                    drawLayer(overlayB)
                }
                host.setRootLayerOnUiThread(root)
            }
            host.waitForSettledFrames()

            val blurredPixels = host.capturePixels()
            assertBlurredRedBlue(blurredPixels[100, 50])
            assertBlurredRedBlue(blurredPixels[100, 150])

            host.runOnUiThread {
                backdropHost = overlayA.backdropLayer?.backdropHost!!
                assertTrue("BackdropHost should be active", backdropHost.isActive)
                overlayA.backdropRenderEffect = null
                overlayB.backdropRenderEffect = null
                host.view.invalidate()
            }
            host.waitForSettledFrames()

            host.runOnUiThread {
                assertFalse("BackdropHost should deactivate", backdropHost.isActive)
                assertFalse("overlayA should unwrap", overlayA.impl is BackdropLayerImpl)
                assertFalse("overlayB should unwrap", overlayB.impl is BackdropLayerImpl)
                assertFalse("Root should unwrap", root.impl is BackdropLayerImpl)
            }
        }
    }

    @Test
    fun subContainerBackdropUnderAlreadyIsolatedRoot_deactivatesHostAndUnwrapsOnClear() {
        runBackdropTest(width = 200, height = 200) { host ->
            lateinit var root: GraphicsLayer
            lateinit var overlay1: GraphicsLayer
            lateinit var subContainer: GraphicsLayer
            lateinit var overlay2: GraphicsLayer
            lateinit var backdropHost: BackdropHost
            host.runOnUiThread {
                root = host.graphicsContext.createGraphicsLayer()
                overlay1 =
                    host.graphicsContext.createGraphicsLayer().apply {
                        topLeft = IntOffset(40, 20)
                        backdropRenderEffect = BlurEffect(20f, 20f, TileMode.Clamp)
                        record(Density(1f), LayoutDirection.Ltr, IntSize(120, 60)) {}
                    }
                root.record(Density(1f), LayoutDirection.Ltr, IntSize(200, 200)) {
                    drawRect(Color.Red, size = Size(100f, 200f))
                    drawRect(Color.Blue, topLeft = Offset(100f, 0f), size = Size(100f, 200f))
                    drawLayer(overlay1)
                }
                host.setRootLayerOnUiThread(root)
            }
            host.waitForSettledFrames()
            assertBlurredRedBlue(host.capturePixels()[100, 50])

            // Root is now already isolated, so isolatePathsToNewOwners returns early for overlay2.
            // Recording overlay2 into subContainer mirrors overlay2 into subContainer's
            // recordingCanvas, which must remain identical across bindSpine()'s isolation of
            // subContainer so syncBoundSpine() clears the mirrored draw cleanly.
            host.runOnUiThread {
                assertTrue(
                    "Root should already be isolated",
                    (root.impl as BackdropLayerImpl).isIsolated,
                )
                overlay2 =
                    host.graphicsContext.createGraphicsLayer().apply {
                        topLeft = IntOffset(40, 120)
                        backdropRenderEffect = BlurEffect(20f, 20f, TileMode.Clamp)
                        record(Density(1f), LayoutDirection.Ltr, IntSize(120, 60)) {}
                    }
                subContainer =
                    host.graphicsContext.createGraphicsLayer().apply {
                        record(Density(1f), LayoutDirection.Ltr, IntSize(200, 200)) {
                            drawLayer(overlay2)
                        }
                    }
                root.record(Density(1f), LayoutDirection.Ltr, IntSize(200, 200)) {
                    drawRect(Color.Red, size = Size(100f, 200f))
                    drawRect(Color.Blue, topLeft = Offset(100f, 0f), size = Size(100f, 200f))
                    drawLayer(overlay1)
                    drawLayer(subContainer)
                }
                host.view.invalidate()
            }
            host.waitForSettledFrames()

            val blurredPixels = host.capturePixels()
            assertBlurredRedBlue(blurredPixels[100, 50])
            assertBlurredRedBlue(blurredPixels[100, 150])

            host.runOnUiThread {
                val wrapper2 = overlay2.impl as BackdropLayerImpl
                assertEquals(0, wrapper2.untrackedMirrorDraws)
                backdropHost = overlay1.backdropLayer?.backdropHost!!
                assertTrue("BackdropHost should be active", backdropHost.isActive)
                overlay1.backdropRenderEffect = null
                overlay2.backdropRenderEffect = null
                host.view.invalidate()
            }
            host.waitForSettledFrames()

            host.runOnUiThread {
                assertFalse("BackdropHost should deactivate", backdropHost.isActive)
                assertFalse("overlay1 should unwrap", overlay1.impl is BackdropLayerImpl)
                assertFalse("overlay2 should unwrap", overlay2.impl is BackdropLayerImpl)
                assertFalse("subContainer should unwrap", subContainer.impl is BackdropLayerImpl)
                assertFalse("Root should unwrap", root.impl is BackdropLayerImpl)
            }
        }
    }

    @Test
    fun reparentingBackdropLayerToRoot_keepsBackdropActiveAndUnwrapsOnClear() {
        runBackdropTest(width = 200, height = 200) { host ->
            lateinit var parent: GraphicsLayer
            lateinit var overlay: GraphicsLayer
            lateinit var backdropHost: BackdropHost
            host.runOnUiThread {
                parent = host.graphicsContext.createGraphicsLayer()
                overlay =
                    host.graphicsContext.createGraphicsLayer().apply {
                        topLeft = IntOffset(40, 40)
                        backdropRenderEffect = BlurEffect(20f, 20f, TileMode.Clamp)
                        record(Density(1f), LayoutDirection.Ltr, IntSize(120, 120)) {}
                    }
                parent.record(Density(1f), LayoutDirection.Ltr, IntSize(200, 200)) {
                    drawRect(Color.Red, size = Size(100f, 200f))
                    drawRect(Color.Blue, topLeft = Offset(100f, 0f), size = Size(100f, 200f))
                    drawLayer(overlay)
                }
                host.setRootLayerOnUiThread(parent)
            }
            host.waitForSettledFrames()
            assertBlurredRedBlue(host.capturePixels()[100, 100])

            // Reparent overlay out of parent and draw it directly as a host-view root.
            host.runOnUiThread {
                parent.record(Density(1f), LayoutDirection.Ltr, IntSize(200, 200)) {
                    drawRect(Color.Red, size = Size(100f, 200f))
                    drawRect(Color.Blue, topLeft = Offset(100f, 0f), size = Size(100f, 200f))
                }
                host.setRootLayersOnUiThread(listOf(parent, overlay))
            }
            host.waitForSettledFrames()

            host.runOnUiThread {
                val wrapper = overlay.impl as BackdropLayerImpl
                val capture = wrapper.capture!!
                assertFalse("Capture should not be undrawn", capture.isUndrawn)
                assertFalse("Capture should not be blocked", capture.isBlocked)
                assertNull(wrapper.expectedParent)
                assertEquals(0, wrapper.untrackedMirrorDraws)
            }
            assertBlurredRedBlue(host.capturePixels()[100, 100])

            host.runOnUiThread {
                backdropHost = overlay.backdropLayer?.backdropHost!!
                overlay.backdropRenderEffect = null
                host.view.invalidate()
            }
            host.waitForSettledFrames()

            host.runOnUiThread {
                assertFalse("BackdropHost should deactivate", backdropHost.isActive)
                assertFalse("Overlay should unwrap", overlay.impl is BackdropLayerImpl)
                assertFalse("Parent should unwrap", parent.impl is BackdropLayerImpl)
            }
        }
    }

    @Test
    fun releasedButStillReferencedLayer_remainsReachableInValidator() {
        runBackdropTest(width = 200, height = 200) { host ->
            host.runOnUiThread {
                val root = host.graphicsContext.createGraphicsLayer()
                val intermediate = host.graphicsContext.createGraphicsLayer()
                val owner = host.graphicsContext.createGraphicsLayer()
                owner.record(Density(1f), LayoutDirection.Ltr, IntSize(100, 100)) {}
                intermediate.record(Density(1f), LayoutDirection.Ltr, IntSize(100, 100)) {
                    drawLayer(owner)
                }
                root.record(Density(1f), LayoutDirection.Ltr, IntSize(100, 100)) {
                    drawLayer(intermediate)
                }

                // Release intermediate while root still references it (display list remains live).
                host.graphicsContext.releaseGraphicsLayer(intermediate)
                assertTrue("Intermediate should be released", intermediate.isReleased)
                assertEquals(1, intermediate.trackedParentCount)

                val validator = BackdropGraphValidator()
                val sources = MutableObjectList<GraphicsLayer>(1).apply { add(root) }
                assertTrue(
                    "Target layer should remain reachable through released intermediate",
                    validator.canReach(sources, owner),
                )

                val untracked = mutableSetOf(intermediate)
                val tainted = validator.collectUntrackedSubtrees(untracked)
                assertNotNull(tainted)
                assertTrue("Tainted set should include target layer", tainted!!.contains(owner))
                assertTrue(
                    "Referenced intermediate should remain in untracked set",
                    untracked.contains(intermediate),
                )

                // Once root stops referencing intermediate, trackedParentCount drops to 0 and
                // collectUntrackedSubtrees prunes it.
                root.record(Density(1f), LayoutDirection.Ltr, IntSize(100, 100)) {}
                assertEquals(0, intermediate.trackedParentCount)
                assertNull(validator.collectUntrackedSubtrees(untracked))
                assertTrue("Unreferenced intermediate should be pruned", untracked.isEmpty())

                host.graphicsContext.releaseGraphicsLayer(root)
                host.graphicsContext.releaseGraphicsLayer(owner)
            }
        }
    }

    private fun runBackdropTest(width: Int, height: Int, block: (BackdropTestHost) -> Unit) {
        var scenario: ActivityScenario<TestActivity>? = null
        var host: BackdropTestHost? = null
        try {
            scenario =
                ActivityScenario.launch(TestActivity::class.java).onActivity { activity ->
                    val container =
                        FrameLayout(activity).apply {
                            setBackgroundColor(Color.Black.toArgb())
                            clipChildren = false
                            clipToPadding = false
                        }
                    val drawView =
                        BackdropHostView(activity).apply {
                            layoutParams = FrameLayout.LayoutParams(width, height)
                            setWillNotDraw(false)
                        }
                    container.addView(drawView)
                    activity.setContentView(container)
                    host = BackdropTestHost(activity, container, drawView)
                }
            val resumed = CountDownLatch(1)
            scenario.moveToState(Lifecycle.State.RESUMED).onActivity { activity ->
                activity.runOnUiThread { resumed.countDown() }
            }
            assertTrue(
                "Timed out waiting for activity resume",
                resumed.await(3000, TimeUnit.MILLISECONDS),
            )

            block(host!!)
        } finally {
            val detachLatch = CountDownLatch(1)
            scenario?.onActivity { activity ->
                activity.runOnUiThread {
                    val container = host?.container
                    if (container != null) {
                        (container.parent as? ViewGroup)?.removeView(container)
                    }
                    detachLatch.countDown()
                }
            }
            assertTrue(
                "Timed out waiting for view detach",
                detachLatch.await(3000, TimeUnit.MILLISECONDS),
            )
            scenario?.moveToState(Lifecycle.State.DESTROYED)
        }
    }

    private class BackdropHostView(context: Context) : FrameLayout(context) {
        val graphicsContext: GraphicsContext = GraphicsContext(this)
        var rootLayers: List<GraphicsLayer> = emptyList()

        override fun onDraw(canvas: NativeCanvas) {
            super.onDraw(canvas)
            val layers = rootLayers
            if (layers.isEmpty()) return
            graphicsContext.withDrawPass(canvas) {
                val composeCanvas = Canvas(canvas)
                for (i in layers.indices) {
                    layers[i].draw(composeCanvas, null)
                }
            }
        }
    }

    private class BackdropTestHost(
        private val activity: TestActivity,
        val container: FrameLayout,
        val view: BackdropHostView,
    ) {
        val graphicsContext: GraphicsContext
            get() = view.graphicsContext

        fun setRootLayerOnUiThread(layer: GraphicsLayer) {
            setRootLayersOnUiThread(listOf(layer))
        }

        fun setRootLayersOnUiThread(layers: List<GraphicsLayer>) {
            view.rootLayers = layers
            view.invalidate()
        }

        fun runOnUiThread(block: () -> Unit) {
            val latch = CountDownLatch(1)
            var failure: Throwable? = null
            activity.runOnUiThread {
                try {
                    block()
                } catch (t: Throwable) {
                    failure = t
                } finally {
                    latch.countDown()
                }
            }
            assertTrue(
                "Timed out waiting for UI thread block",
                latch.await(3000, TimeUnit.MILLISECONDS),
            )
            failure?.let { throw it }
        }

        fun waitForSettledFrames(frames: Int = 4) {
            repeat(frames) {
                val latch = CountDownLatch(1)
                activity.runOnUiThread { view.postOnAnimation { latch.countDown() } }
                assertTrue(
                    "Timed out waiting for animation frame",
                    latch.await(3000, TimeUnit.MILLISECONDS),
                )
            }
        }

        fun capturePixels(): PixelMap = view.captureToImage().toPixelMap()
    }

    private fun assertColorNear(expected: Color, actual: Color, tolerance: Float = 0.05f) {
        assertEquals("red", expected.red, actual.red, tolerance)
        assertEquals("green", expected.green, actual.green, tolerance)
        assertEquals("blue", expected.blue, actual.blue, tolerance)
    }

    private fun assertBlurredRedBlue(color: Color) {
        assertTrue("Expected blended red > 0.25, got $color", color.red > 0.25f)
        assertTrue("Expected blended blue > 0.25, got $color", color.blue > 0.25f)
        assertTrue("Expected green < 0.1, got $color", color.green < 0.1f)
    }
}
