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

package androidx.compose.ui.draw

import android.graphics.Bitmap
import android.graphics.RenderNode
import android.os.Build
import android.view.View
import android.widget.FrameLayout
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.testutils.assertPixelColor
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsContext
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.LayerOutsets
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.draw
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.GraphicLayerInfo
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.AndroidComposeView
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.MediumTest
import androidx.test.filters.SdkSuppress
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import java.lang.ref.WeakReference
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@MediumTest
@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.S)
class BackdropLayerGraphTest {
    @get:Rule val rule = createComposeRule()
    private val scenes = BackdropTestScenes(rule)

    /** Sets up a split-background host drawing a blur panel and a bridge layer for cycle tests. */
    @Composable
    private fun rememberBridgeAndPanel(
        layered: Boolean = false,
        extra: GraphicsLayer? = null,
        onDraw: (runs: Int, bridge: GraphicsLayer, panel: GraphicsLayer) -> Unit = { _, _, _ -> },
    ): Pair<GraphicsLayer, GraphicsLayer> {
        val bridge = rememberGraphicsLayer()
        val panel = rememberGraphicsLayer()
        val runs = remember { intArrayOf(0) }
        Block(
            layer = if (layered) ({}) else null,
            modifier =
                SplitBackground.drawBehind {
                    val run = runs[0]++
                    if (run == 0) {
                        panel.recordBlurPanel()
                        bridge.recordScene()
                    }
                    onDraw(run, bridge, panel)
                    drawLayer(bridge)
                    drawLayer(panel)
                    if (extra != null) drawLayer(extra)
                },
        )
        return bridge to panel
    }

    @Test
    fun untrackedParentlessDraw_mirrorsForeignSitesAndShowsExpectedSiteWithoutCycle() {
        var runs = 0
        scenes.setContent {
            val earlyBridge = rememberGraphicsLayer()
            val earlyPanel = rememberGraphicsLayer()
            remember {
                earlyPanel.recordBlurPanel(IntOffset(50, 90), IntSize(100, 35))
                earlyBridge.recordScene {
                    drawIntoCanvas { canvas -> drawUnparented(canvas) { drawLayer(earlyPanel) } }
                }
                true
            }
            Block(modifier = Modifier.drawBehind { drawLayer(earlyBridge) })
            rememberBridgeAndPanel(extra = earlyPanel) { run, bridge, panel ->
                runs = run + 1
                if (run == 0) {
                    panel.record(Density(1f), LayoutDirection.Ltr, IntSize(100, 44)) {
                        drawRect(Color.Green, Offset(6f, 6f), Size(10f, 10f))
                    }
                } else {
                    bridge.recordScene {
                        translate(0f, 45f) {
                            drawIntoCanvas { canvas -> drawUnparented(canvas) { drawLayer(panel) } }
                        }
                    }
                }
            }
            Panel(BlurEffect(20f, 20f, TileMode.Clamp), 50, 135, 100, 50, layer = { clip = true })
        }
        val pixels = scenes.capture()
        rule.runOnIdle { assertThat(runs).isAtLeast(2) }
        pixels.assertPixelColor(Color.Green, 60, 10)
        pixels.assertMixedRedBlue(98, 40)
        pixels.assertPixelColor(Color.Green, 60, 55)
        pixels.assertSharpSplit(75)
        pixels.assertMixedRedBlue(98, 112)
        pixels.assertMixedRedBlue(98, 160)
    }

    @Test
    fun untrackedParentlessDraw_doesNotRetainDroppedGraphicsLayer() {
        lateinit var view: View
        scenes.setContent { view = LocalView.current }
        rule.waitForIdle()

        lateinit var droppedRef: WeakReference<GraphicsLayer>
        rule.runOnUiThread {
            val graphicsContext = GraphicsContext(FrameLayout(view.context))
            val sink = RenderNode("sink").apply { setPosition(0, 0, 100, 100) }
            fun createAndDrop(): WeakReference<GraphicsLayer> {
                val dropped = graphicsContext.createGraphicsLayer().apply { recordScene() }
                try {
                    drawUnparented(Canvas(sink.beginRecording()), Size(100f, 100f)) {
                        drawLayer(dropped)
                    }
                } finally {
                    sink.endRecording()
                    sink.discardDisplayList()
                }
                return WeakReference(dropped)
            }
            droppedRef = createAndDrop()
        }
        rule.waitUntil(5_000) {
            Runtime.getRuntime().gc()
            droppedRef.get() == null
        }
        assertThat(droppedRef.get()).isNull()
    }

    @Test
    fun cyclicReferenceRecordedBetweenPasses_emptiesSceneBeforeSnapshot_andSkipsReplaysWhileWithheld() {
        var spineRuns = 0
        var otherTick by mutableIntStateOf(0)
        lateinit var bridge: GraphicsLayer
        lateinit var panel: GraphicsLayer
        scenes.setContent {
            val pair = rememberBridgeAndPanel(layered = true) { _, _, _ -> spineRuns++ }
            bridge = pair.first
            panel = pair.second
            Box(
                Modifier.bounds(0, 160, 40, 40)
                    .graphicsLayer {}
                    .drawBehind {
                        drawRect(if (otherTick % 2 == 0) Color.Green else Color.Yellow)
                    }
            )
        }
        scenes.capture("initial").assertMixedRedBlue(98, 50)
        rule.runOnUiThread { bridge.recordScene { drawLayer(panel) } }
        assertThat(panel.snapshotOnMain().width).isEqualTo(100)
        scenes.capture("between passes").assertSharpSplit(50)

        val settledRuns = rule.runOnIdle { spineRuns }
        repeat(3) {
            rule.runOnIdle { otherTick++ }
            scenes.capture("unrelated $it")
        }
        rule.runOnIdle { assertThat(spineRuns).isEqualTo(settledRuns) }
    }

    @Test
    fun layerRecordedBeforeOrDuringFlush_thenToImageBitmap_completesAndRecovers() {
        val triggerInLayout = AtomicBoolean(false)
        val triggerMidFlush = AtomicBoolean(false)
        val runsSinceTrigger = AtomicInteger(0)
        val snapshotWidth = AtomicInteger(0)
        var x by mutableIntStateOf(50)
        var tick by mutableIntStateOf(0)
        lateinit var bridge: GraphicsLayer
        lateinit var panel: GraphicsLayer
        scenes.setContent {
            val pair = rememberBridgeAndPanel()
            bridge = pair.first
            panel = pair.second
            Box(
                Modifier.offset { IntOffset(x, 120) }
                    .size(20.dp)
                    .onPlaced {
                        if (triggerInLayout.compareAndSet(true, false)) {
                            bridge.recordScene { drawLayer(panel) }
                            // Intentionally synchronous on the UI thread to exercise mid-layout
                            // snapshot.
                            snapshotWidth.set(runBlocking { panel.toImageBitmap().width })
                        }
                    }
            )
            Box(
                Modifier.size(200.dp)
                    .graphicsLayer {}
                    .drawBehind {
                        tick
                        if (triggerMidFlush.get() && runsSinceTrigger.incrementAndGet() == 2) {
                            triggerMidFlush.set(false)
                            bridge.recordScene { drawLayer(panel) }
                            // Intentionally synchronous on the UI thread to exercise mid-flush
                            // snapshot.
                            snapshotWidth.set(runBlocking { panel.toImageBitmap().width })
                        }
                    }
            ) {
                Panel(
                    BlurEffect(8f, 8f, TileMode.Clamp),
                    50,
                    110,
                    100,
                    80,
                    layer = { clip = true },
                )
            }
        }
        val initial = scenes.capture("initial")
        initial.assertMixedRedBlue(98, 50)
        initial.assertMixedRedBlue(98, 150)

        rule.runOnIdle {
            triggerInLayout.set(true)
            x = 60
        }
        scenes.capture("during layout").assertSharpSplit(50)
        assertThat(snapshotWidth.get()).isEqualTo(100)

        rule.runOnUiThread { bridge.recordScene() }
        scenes.capture("recovered after layout").assertMixedRedBlue(98, 50)

        snapshotWidth.set(0)
        rule.runOnIdle {
            runsSinceTrigger.set(0)
            triggerMidFlush.set(true)
            tick++
        }
        scenes.capture("during flush").assertSharpSplit(50)
        assertThat(snapshotWidth.get()).isEqualTo(100)

        rule.runOnUiThread { bridge.recordScene() }
        scenes.capture("recovered after flush").assertMixedRedBlue(98, 50)
    }

    @Test
    fun viewDrawnOffScreenDuringItsDrawPass_keepsTheBackdropInTheWindow() {
        var mode by mutableIntStateOf(0)
        var x by mutableIntStateOf(50)
        lateinit var view: View
        scenes.setContent {
            view = LocalView.current
            Block(modifier = SplitBackground)
            Box(
                Modifier.offset { IntOffset(x, 50) }
                    .onPlaced {
                        if (mode == 1) {
                            mode = 0
                            val bitmap =
                                Bitmap.createBitmap(
                                    view.width,
                                    view.height,
                                    Bitmap.Config.ARGB_8888,
                                )
                            view.draw(android.graphics.Canvas(bitmap))
                        } else if (mode == 2) {
                            mode = 0
                            val offscreenNode = RenderNode("off")
                            recordViewInto(view, offscreenNode)
                            offscreenNode.discardDisplayList()
                        }
                    }
                    .size(100.dp)
                    .graphicsLayer { backdropRenderEffect = InvertBackdropEffect }
            )
        }
        scenes.capture().assertPixelColor(Color.Cyan, 75, 100)
        rule.runOnIdle {
            mode = 1
            x = 55
        }
        scenes.capture("software").assertPixelColor(Color.Cyan, 75, 100)
        rule.runOnIdle {
            mode = 2
            x = 60
        }
        val hardware = scenes.capture("hardware")
        hardware.assertPixelColor(Color.Cyan, 75, 100)
        hardware.assertPixelColor(Color.Red, 55, 100)
    }

    @Test
    fun layerDrawnIntoBitmapWithoutChildLayer_keepsHardwareDependenciesAndRecoversWhenCleared() {
        var drawInBridge = true
        lateinit var bridge: GraphicsLayer
        lateinit var unwrapped: GraphicsLayer
        scenes.setContent {
            unwrapped = rememberGraphicsLayer()
            bridge =
                rememberBridgeAndPanel(extra = unwrapped) { run, bridgeLayer, wrapped ->
                        if (run == 0) {
                            unwrapped.clip = true
                            unwrapped.topLeft = IntOffset(50, 100)
                            unwrapped.record(Density(1f), LayoutDirection.Ltr, IntSize(100, 100)) {}
                            bridgeLayer.recordScene {
                                if (drawInBridge) {
                                    drawLayer(wrapped)
                                    drawLayer(unwrapped)
                                }
                            }
                        }
                    }
                    .first
        }
        scenes.capture()
        rule.runOnUiThread {
            drawInBridge = false
            drawUnparented(Canvas(ImageBitmap(200, 200))) { drawLayer(bridge) }
            unwrapped.backdropRenderEffect = BlurEffect(8f, 8f, TileMode.Clamp)
        }
        val withheld = scenes.capture("withheld")
        withheld.assertSharpSplit(50)
        withheld.assertSharpSplit(150)

        rule.runOnUiThread { bridge.recordScene() }
        val recovered = scenes.capture("recovered")
        recovered.assertMixedRedBlue(98, 50)
        recovered.assertMixedRedBlue(98, 150)
    }

    @Test
    fun exceptionDuringBackdropReplay_containsFailureWithoutCycleAndRecoversWhenSpineChanges() {
        class ReplayFailure : RuntimeException()

        val throwOnReplay = AtomicBoolean(false)
        val threwInReplay = AtomicBoolean(false)
        val spineRuns = AtomicInteger(0)
        var tick by mutableIntStateOf(0)
        lateinit var bridge: GraphicsLayer
        lateinit var firstPanel: GraphicsLayer
        scenes.setContent {
            val secondPanel = rememberGraphicsLayer()
            val pair =
                rememberBridgeAndPanel(layered = true, extra = secondPanel) {
                    run,
                    bridgeLayer,
                    first ->
                    if (tick >= 0 && run == 0) secondPanel.recordBlurPanel(IntOffset(50, 100))
                    if (
                        spineRuns.incrementAndGet() >= 3 && throwOnReplay.compareAndSet(true, false)
                    ) {
                        threwInReplay.set(true)
                        bridgeLayer.recordScene { drawLayer(first) }
                        throw ReplayFailure()
                    }
                }
            bridge = pair.first
            firstPanel = pair.second
        }
        val initial = scenes.capture("initial")
        initial.assertMixedRedBlue(98, 50)
        initial.assertMixedRedBlue(98, 150)
        try {
            rule.runOnUiThread {
                spineRuns.set(0)
                throwOnReplay.set(true)
                tick++
            }
            val held = scenes.capture("during replay failure")
            assertThat(threwInReplay.get()).isTrue()
            assertThat(firstPanel.snapshotOnMain().width).isEqualTo(100)
            held.assertSharpSplit(50)
            held.assertSharpSplit(150)
        } finally {
            rule.runOnUiThread {
                throwOnReplay.set(false)
                bridge.recordScene()
                tick++
            }
        }
        val recovered = scenes.capture("recovered next pass")
        recovered.assertMixedRedBlue(98, 50)
        recovered.assertMixedRedBlue(98, 150)
    }

    @Composable
    private fun MarkedPanel(
        bounds: () -> IntOffset,
        width: Int,
        height: Int,
        mark: IntOffset,
        effect: RenderEffect? = IdentityBackdropEffect,
        translationX: () -> Float = { 0f },
    ) {
        Box(
            Modifier.offset { bounds() }
                .size(width.dp, height.dp)
                .graphicsLayer {
                    backdropRenderEffect = effect
                    clip = true
                    this.translationX = translationX()
                }
        ) {
            Block(mark.x, mark.y, 10, 10, color = Color.Red)
        }
    }

    @Test
    fun stackedPanels_movingOrClearingDroppedLayer_updatesIncludedBackdrops() {
        var secondEffect by mutableStateOf<RenderEffect?>(IdentityBackdropEffect)
        var fourthX by mutableFloatStateOf(0f)
        var topY by mutableIntStateOf(0)
        val origin = { IntOffset.Zero }
        val right = { IntOffset(40, 0) }
        val topPos = { IntOffset(0, topY) }
        scenes.setContent {
            Block(color = Color.Blue)
            MarkedPanel(origin, 200, 200, IntOffset(10, 150), effect = InvertBackdropEffect)
            MarkedPanel(origin, 35, 90, IntOffset(10, 45), effect = secondEffect)
            MarkedPanel(right, 160, 90, IntOffset(10, 10))
            MarkedPanel(right, 160, 90, IntOffset(40, 10), translationX = { fourthX })
            MarkedPanel(topPos, 200, 180, IntOffset(160, 10), SwapRedGreenBackdropEffect)
        }
        val fiveDeep = scenes.capture("5 deep")
        fiveDeep.assertPixelColor(Color.Green, 15, 155)
        fiveDeep.assertPixelColor(Color.Green, 15, 50)
        fiveDeep.assertPixelColor(Color.Blue, 25, 155)
        rule.runOnIdle { topY = 100 }
        val topMoved = scenes.capture("top moved off")
        topMoved.assertPixelColor(Color.Green, 15, 155)
        topMoved.assertPixelColor(Color.Yellow, 25, 155)
        rule.runOnIdle {
            topY = 0
            fourthX = 1000f
        }
        val movedFourth = scenes.capture("4th moved away")
        movedFourth.assertPixelColor(Color.Green, 15, 155)
        movedFourth.assertPixelColor(Color.Green, 15, 50)
        movedFourth.assertPixelColor(Color.Green, 55, 15)
        movedFourth.assertPixelColor(Color.Yellow, 25, 155)
        rule.runOnIdle { fourthX = 0f }
        val fiveDeepAgain = scenes.capture("5 deep again")
        fiveDeepAgain.assertPixelColor(Color.Green, 15, 155)
        fiveDeepAgain.assertPixelColor(Color.Green, 15, 50)
        fiveDeepAgain.assertPixelColor(Color.Blue, 25, 155)
        rule.runOnIdle { secondEffect = null }
        val cleared = scenes.capture("2nd effect cleared")
        cleared.assertPixelColor(Color.Green, 15, 50)
        cleared.assertPixelColor(Color.Green, 15, 155)
        cleared.assertPixelColor(Color.Yellow, 25, 155)
    }

    @Test
    fun layerHoldingManyBackdropLayers_onceOpaque_showsThroughABackdropLayerPaintedAfterIt() {
        var containerAlpha by mutableFloatStateOf(0.5f)
        scenes.setContent {
            Block(color = Color.Blue)
            Block(layer = { alpha = containerAlpha }) {
                for (i in 0 until 8) {
                    val origin = IntOffset(4 + (i % 4) * 49, 4 + (i / 4) * 100)
                    MarkedPanel({ origin }, 44, 90, IntOffset(10, 10))
                }
            }
            Panel(SwapRedGreenBackdropEffect, 0, 0, 60, 60, layer = { clip = true })
        }
        scenes.capture()
        rule.runOnIdle { containerAlpha = 1f }
        scenes.capture().assertPixelColor(Color.Green, 19, 19)
    }

    private fun isInsideAndroidComposeViewDispatchDraw(): Boolean =
        Throwable().stackTrace.any {
            it.methodName == "dispatchDraw" && it.className.endsWith("AndroidComposeView")
        }

    private fun recordViewInto(view: View, target: RenderNode) {
        target.setPosition(
            0,
            0,
            view.width.coerceAtLeast(SceneSize),
            view.height.coerceAtLeast(SceneSize),
        )
        val recordingCanvas = target.beginRecording()
        try {
            view.draw(recordingCanvas)
        } finally {
            target.endRecording()
        }
    }

    private fun recordViewOutsideDispatchDraw(view: View, target: RenderNode) {
        var outside = false
        rule.runOnUiThread {
            outside = !isInsideAndroidComposeViewDispatchDraw()
            recordViewInto(view, target)
        }
        assertWithMessage("Expected view.draw outside ACV.dispatchDraw").that(outside).isTrue()
    }

    private fun recordTrackedInto(
        dummyParent: GraphicsLayer,
        source: GraphicsLayer,
        target: RenderNode,
    ) {
        rule.runOnUiThread {
            dummyParent.recordScene {
                target.setPosition(0, 0, SceneSize, SceneSize)
                val recordingCanvas = target.beginRecording()
                try {
                    val outerDraw = this
                    draw(outerDraw, layoutDirection, Canvas(recordingCanvas), size, dummyParent) {
                        drawLayer(source)
                    }
                } finally {
                    target.endRecording()
                }
            }
            dummyParent.recordScene {}
        }
    }

    @Composable
    private fun RetainedRenderNodesOverlay(vararg nodes: Pair<Boolean, RenderNode>) {
        for ((enabled, node) in nodes) {
            if (enabled) {
                Box(
                    Modifier.size(SceneSize.dp).drawBehind {
                        val nativeCanvas = drawContext.canvas.nativeCanvas
                        if (nativeCanvas.isHardwareAccelerated && node.hasDisplayList()) {
                            nativeCanvas.drawRenderNode(node)
                        }
                    }
                )
            }
        }
    }

    @Test
    fun foreignAndOffPassDraws_withoutBackdrop_renderAndSnapshotAcyclically() {
        var inited = false
        val triggerSnapshot = AtomicBoolean(false)
        val captureNested = AtomicBoolean(false)
        var showCaptured by mutableStateOf(false)
        var placedX by mutableIntStateOf(50)
        var tick by mutableIntStateOf(0)
        val snapshotWidth = AtomicInteger(0)
        val capturedInsideDispatchDraw = AtomicBoolean(false)
        lateinit var view: View
        lateinit var dummyParent: GraphicsLayer
        lateinit var containerLayer: GraphicsLayer
        val trackedNode = RenderNode("upstreamTracked")
        val nestedNode = RenderNode("upstreamNested")
        val outOfPassNode = RenderNode("upstreamOutOfPass")
        rule.setContent {
            view = LocalView.current
            dummyParent = rememberGraphicsLayer()
            containerLayer = rememberGraphicsLayer()
            val bridge = rememberGraphicsLayer()
            val childLayer = rememberGraphicsLayer()
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                RetainedRenderNodesOverlay(
                    showCaptured to trackedNode,
                    showCaptured to nestedNode,
                    showCaptured to outOfPassNode,
                )
            }
            scenes.Scene(tag = "upstreamRoot") {
                Block(color = Color.Red)
                Block(
                    modifier =
                        Modifier.drawBehind {
                            if (!inited) {
                                inited = true
                                childLayer.clip = true
                                childLayer.topLeft = IntOffset(50, 50)
                                childLayer.record(IntSize(100, 100)) {
                                    drawRect(Color.Green, Offset(30f, 30f), Size(40f, 40f))
                                }
                                containerLayer.record(IntSize(SceneSize, SceneSize)) {
                                    drawLayer(childLayer)
                                }
                                bridge.recordScene()
                            }
                            drawLayer(bridge)
                            drawLayer(containerLayer)
                        }
                )
                Box(
                    Modifier.offset { IntOffset(placedX, 50) }
                        .onPlaced {
                            if (captureNested.compareAndSet(true, false)) {
                                capturedInsideDispatchDraw.set(
                                    isInsideAndroidComposeViewDispatchDraw()
                                )
                                recordViewInto(view, nestedNode)
                            }
                        }
                        .size(100.dp)
                        .graphicsLayer {}
                        .drawBehind {
                            tick
                            if (triggerSnapshot.compareAndSet(true, false)) {
                                bridge.recordScene { drawLayer(childLayer) }
                                // Intentionally synchronous on the UI thread to exercise mid-draw
                                // snapshot.
                                snapshotWidth.set(runBlocking { childLayer.toImageBitmap().width })
                            }
                        }
                )
            }
        }
        scenes.capture("initial", tag = "upstreamRoot").assertColorNear(Color.Green, 100, 100)

        rule.runOnIdle {
            triggerSnapshot.set(true)
            tick++
        }
        scenes.capture("snapshot", tag = "upstreamRoot").assertColorNear(Color.Green, 100, 100)
        assertThat(snapshotWidth.get()).isEqualTo(100)

        recordTrackedInto(dummyParent, containerLayer, trackedNode)

        rule.runOnUiThread {
            captureNested.set(true)
            placedX = 55
            Snapshot.sendApplyNotifications()
        }
        rule.waitForIdle()
        assertThat(capturedInsideDispatchDraw.get()).isTrue()

        recordViewOutsideDispatchDraw(view, outOfPassNode)

        rule.runOnIdle { showCaptured = true }
        val end = scenes.capture("after foreign draws", tag = "upstreamRoot")
        end.assertColorNear(Color.Green, 100, 100)
        end.assertColorNear(Color.Red, 20, 20)
    }

    @Test
    fun foreignDisplayListRecordedBeforeParticipation_keepsFrozenContentAndShowsBackdropAfterJoin() {
        var drawStaleForeign by mutableStateOf(false)
        var recordGeneration by mutableIntStateOf(0)
        var drawTick by mutableIntStateOf(0)
        var recordedGen = -1
        val staleForeignNode = RenderNode("stalePreParticipation")
        val blur = BlurEffect(20f, 20f, TileMode.Clamp)
        lateinit var containerLayer: GraphicsLayer
        lateinit var panelLayer: GraphicsLayer
        scenes.setContent {
            containerLayer = rememberGraphicsLayer()
            panelLayer = rememberGraphicsLayer()
            Block(
                modifier =
                    SplitBackground.drawBehind {
                        val nativeCanvas = drawContext.canvas.nativeCanvas
                        if (
                            drawStaleForeign &&
                                nativeCanvas.isHardwareAccelerated &&
                                staleForeignNode.hasDisplayList()
                        ) {
                            nativeCanvas.drawRenderNode(staleForeignNode)
                        }
                    }
            )
            Box(
                Modifier.testTag("joinedHost")
                    .size(SceneSize.dp)
                    .graphicsLayer {}
                    .drawBehind {
                        val gen = recordGeneration
                        drawTick
                        if (recordedGen != gen) {
                            recordedGen = gen
                            val spineMarker = if (gen == 0) Color.Magenta else Color.Cyan
                            val panelMarker = if (gen == 0) Color.Yellow else Color.Green
                            panelLayer.clip = true
                            panelLayer.topLeft = IntOffset(40, 10)
                            panelLayer.record(IntSize(120, 70)) {
                                drawRect(panelMarker, Offset(10f, 10f), Size(30f, 30f))
                            }
                            containerLayer.clip = true
                            containerLayer.topLeft = IntOffset.Zero
                            containerLayer.record(IntSize(SceneSize, 90)) {
                                drawRect(spineMarker, Offset(10f, 20f), Size(20f, 30f))
                                drawLayer(panelLayer)
                            }
                        }
                        drawLayer(containerLayer)
                    }
            )
        }
        fun hostLayerId(): Long =
            rule
                .onNodeWithTag("joinedHost")
                .fetchSemanticsNode()
                .layoutInfo
                .getModifierInfo()
                .map { it.extra }
                .filterIsInstance<GraphicLayerInfo>()
                .first()
                .layerId

        scenes.capture("initial").assertSharpSplit(65)
        val idHostBefore = hostLayerId()
        val (idContainerBefore, idPanelBefore) =
            rule.runOnIdle { containerLayer.layerId to panelLayer.layerId }
        assertThat(idHostBefore).isGreaterThan(0L)
        assertThat(idContainerBefore).isGreaterThan(0L)
        assertThat(idPanelBefore).isGreaterThan(0L)

        rule.runOnUiThread {
            staleForeignNode.setPosition(0, 0, SceneSize, SceneSize)
            val recordingCanvas = staleForeignNode.beginRecording()
            try {
                recordingCanvas.translate(0f, 100f)
                drawUnparented(Canvas(recordingCanvas)) { drawLayer(containerLayer) }
            } finally {
                staleForeignNode.endRecording()
            }
        }
        rule.runOnIdle { drawStaleForeign = true }
        val beforeJoin = scenes.capture("before join")
        beforeJoin.assertColorNear(Color.Magenta, 20, 35)
        beforeJoin.assertColorNear(Color.Yellow, 65, 35)
        beforeJoin.assertSharpSplit(65)
        beforeJoin.assertColorNear(Color.Magenta, 20, 135)
        beforeJoin.assertColorNear(Color.Yellow, 65, 135)
        beforeJoin.assertSharpSplit(165)

        rule.runOnUiThread {
            panelLayer.backdropRenderEffect = blur
            drawTick++
        }
        val afterJoin = scenes.captureAfterFrames("after join")
        afterJoin.assertColorNear(Color.Magenta, 20, 35)
        afterJoin.assertColorNear(Color.Yellow, 65, 35)
        afterJoin.assertMixedRedBlue(98, 65)
        afterJoin.assertColorNear(Color.Magenta, 20, 135)
        afterJoin.assertColorNear(Color.Yellow, 65, 135)
        afterJoin.assertSharpSplit(165)

        val idHostJoined = hostLayerId()
        val (idContainerJoined, idPanelJoined) =
            rule.runOnIdle { containerLayer.layerId to panelLayer.layerId }
        assertThat(idHostJoined).isGreaterThan(0L)
        assertThat(idContainerJoined).isGreaterThan(0L)
        assertThat(idPanelJoined).isGreaterThan(0L)
        assertThat(setOf(idHostJoined, idContainerJoined, idPanelJoined)).hasSize(3)
        assertThat(idHostJoined).isNotEqualTo(idHostBefore)
        assertThat(idContainerJoined).isNotEqualTo(idContainerBefore)
        assertThat(idPanelJoined).isNotEqualTo(idPanelBefore)

        rule.runOnIdle { recordGeneration = 1 }
        val afterUpdate = scenes.capture("after post-join re-record")
        afterUpdate.assertColorNear(Color.Cyan, 20, 35)
        afterUpdate.assertColorNear(Color.Green, 65, 35)
        afterUpdate.assertMixedRedBlue(98, 65)
        afterUpdate.assertColorNear(Color.Magenta, 20, 135)
        afterUpdate.assertColorNear(Color.Yellow, 65, 135)
        afterUpdate.assertSharpSplit(165)

        // Clear and re-enable in one UI-thread turn (before a zero-capture window pass runs).
        rule.runOnUiThread {
            panelLayer.backdropRenderEffect = null
            panelLayer.backdropRenderEffect = blur
            drawTick++
        }
        scenes.captureAfterFrames("within deferral window").assertMixedRedBlue(98, 65)
        assertThat(hostLayerId()).isEqualTo(idHostJoined)
        val (idContainerDeferred, idPanelDeferred) =
            rule.runOnIdle { containerLayer.layerId to panelLayer.layerId }
        assertThat(idContainerDeferred).isEqualTo(idContainerJoined)
        assertThat(idPanelDeferred).isEqualTo(idPanelJoined)

        rule.runOnUiThread {
            panelLayer.backdropRenderEffect = null
            drawTick++
        }
        scenes.captureAfterFrames("after deactivation").assertSharpSplit(65)

        rule.runOnUiThread {
            panelLayer.backdropRenderEffect = blur
            drawTick++
        }
        val afterReactivate = scenes.captureAfterFrames("after reactivation")
        afterReactivate.assertColorNear(Color.Cyan, 20, 35)
        afterReactivate.assertColorNear(Color.Green, 65, 35)
        afterReactivate.assertMixedRedBlue(98, 65)
        afterReactivate.assertColorNear(Color.Magenta, 20, 135)
        afterReactivate.assertColorNear(Color.Yellow, 65, 135)
        afterReactivate.assertSharpSplit(165)

        val idHostReactivated = hostLayerId()
        val (idContainerReactivated, idPanelReactivated) =
            rule.runOnIdle { containerLayer.layerId to panelLayer.layerId }
        assertThat(idHostReactivated).isGreaterThan(0L)
        assertThat(idContainerReactivated).isGreaterThan(0L)
        assertThat(idPanelReactivated).isGreaterThan(0L)
        assertThat(setOf(idHostReactivated, idContainerReactivated, idPanelReactivated)).hasSize(3)
        assertThat(idHostReactivated).isNotEqualTo(idHostJoined)
        assertThat(idContainerReactivated).isNotEqualTo(idContainerJoined)
        assertThat(idPanelReactivated).isNotEqualTo(idPanelJoined)
    }

    @Test
    fun trackedDrawIntoRawRenderNode_beforeAndDuringActiveBackdrop_preservesBackdropAndDoesNotCrash() {
        var drawPre by mutableStateOf(false)
        var drawActive by mutableStateOf(false)
        var enableBackdrop by mutableStateOf(false)
        val rawPre = RenderNode("trackedPre")
        val rawActive = RenderNode("trackedActive")
        lateinit var dummyParent: GraphicsLayer
        lateinit var containerLayer: GraphicsLayer
        lateinit var panelLayer: GraphicsLayer
        scenes.setContent {
            dummyParent = rememberGraphicsLayer()
            containerLayer = rememberGraphicsLayer()
            panelLayer = rememberGraphicsLayer()
            Block(color = Color.Red)
            RetainedRenderNodesOverlay(drawPre to rawPre, drawActive to rawActive)
            Block(
                modifier =
                    Modifier.drawBehind {
                        panelLayer.backdropRenderEffect =
                            if (enableBackdrop) InvertBackdropEffect else null
                        panelLayer.clip = true
                        panelLayer.topLeft = IntOffset(50, 50)
                        panelLayer.record(IntSize(100, 100)) {
                            drawRect(Color.Green, Offset(30f, 30f), Size(40f, 40f))
                        }
                        containerLayer.record(IntSize(SceneSize, SceneSize)) {
                            drawLayer(panelLayer)
                        }
                        drawLayer(containerLayer)
                    }
            )
        }
        scenes.capture("initial").assertColorNear(Color.Green, 100, 100)

        recordTrackedInto(dummyParent, containerLayer, rawPre)
        rule.runOnIdle { drawPre = true }
        val beforeBackdrop = scenes.capture("before backdrop")
        beforeBackdrop.assertColorNear(Color.Green, 100, 100)
        beforeBackdrop.assertColorNear(Color.Red, 60, 60)

        rule.runOnIdle { enableBackdrop = true }
        val enabled = scenes.captureAfterFrames("enabled after pre-activation foreign draw")
        enabled.assertColorNear(Color.Green, 100, 100)
        enabled.assertColorNear(Color.Cyan, 60, 60)

        recordTrackedInto(dummyParent, containerLayer, rawActive)
        rule.runOnIdle { drawActive = true }
        val afterActive = scenes.captureAfterFrames("after active foreign draw")
        afterActive.assertColorNear(Color.Green, 100, 100)
        afterActive.assertColorNear(Color.Cyan, 60, 60)
    }

    @Test
    fun hardwareViewDrawIntoRetainedRenderNode_acrossLifecyclePhases_preservesBackdropAndDoesNotCrash() {
        var drawPre by mutableStateOf(false)
        var drawNested by mutableStateOf(false)
        var drawActive by mutableStateOf(false)
        var drawInactive by mutableStateOf(false)
        val captureNested = AtomicBoolean(false)
        val capturedInsideDispatchDraw = AtomicBoolean(false)
        var panelX by mutableIntStateOf(50)
        var effect by mutableStateOf<RenderEffect?>(null)
        lateinit var view: View
        val preNode = RenderNode("viewDrawPre")
        val nestedNode = RenderNode("viewDrawNested")
        val activeNode = RenderNode("viewDrawActive")
        val inactiveNode = RenderNode("viewDrawInactive")
        rule.setContent {
            view = LocalView.current
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                RetainedRenderNodesOverlay(
                    drawPre to preNode,
                    drawNested to nestedNode,
                    drawActive to activeNode,
                    drawInactive to inactiveNode,
                )
            }
            scenes.Scene(tag = "lifecycleContentRoot") {
                Block(color = Color.Red)
                Box(
                    Modifier.offset { IntOffset(panelX, 50) }
                        .onPlaced {
                            if (captureNested.compareAndSet(true, false)) {
                                capturedInsideDispatchDraw.set(
                                    isInsideAndroidComposeViewDispatchDraw()
                                )
                                recordViewInto(view, nestedNode)
                            }
                        }
                        .size(100.dp)
                        .graphicsLayer {
                            clip = true
                            backdropRenderEffect = effect
                        }
                ) {
                    Block(30, 30, 40, 40, color = Color.Green)
                }
            }
        }
        fun captureRoot(step: String) = scenes.capture(step, tag = "lifecycleContentRoot")

        captureRoot("initial").assertColorNear(Color.Green, 100, 100)

        recordViewOutsideDispatchDraw(view, preNode)
        rule.runOnIdle {
            drawPre = true
            effect = InvertBackdropEffect
        }
        val afterPre = captureRoot("after pre-activation view draw")
        afterPre.assertColorNear(Color.Green, 100, 100)
        afterPre.assertColorNear(Color.Cyan, 60, 60)

        rule.runOnUiThread {
            captureNested.set(true)
            panelX = 52
            Snapshot.sendApplyNotifications()
        }
        rule.waitForIdle()
        assertThat(capturedInsideDispatchDraw.get()).isTrue()
        rule.runOnIdle { drawNested = true }
        val afterNested = captureRoot("after nested dispatchDraw")
        afterNested.assertColorNear(Color.Green, 100, 100)
        afterNested.assertColorNear(Color.Cyan, 60, 60)

        recordViewOutsideDispatchDraw(view, activeNode)
        rule.runOnIdle { drawActive = true }
        val afterActive = captureRoot("after active view draw")
        afterActive.assertColorNear(Color.Green, 100, 100)
        afterActive.assertColorNear(Color.Cyan, 60, 60)

        rule.runOnIdle { effect = null }
        captureRoot("after clearing effect").assertColorNear(Color.Red, 60, 60)

        recordViewOutsideDispatchDraw(view, inactiveNode)
        rule.runOnIdle {
            drawInactive = true
            effect = InvertBackdropEffect
        }
        val afterReactivate = captureRoot("after inactive view draw and re-enable")
        afterReactivate.assertColorNear(Color.Green, 100, 100)
        afterReactivate.assertColorNear(Color.Cyan, 60, 60)
    }

    @Test
    fun hostComposeView_detachedAndReattached_withActiveAndClearedBackdrop_rendersCleanly() {
        var effect by mutableStateOf<RenderEffect?>(InvertBackdropEffect)
        lateinit var container: FrameLayout
        lateinit var childComposeView: ComposeView
        scenes.setContent {
            AndroidView(
                modifier = Modifier.size(SceneSize.dp),
                factory = { context ->
                    FrameLayout(context).also { frame ->
                        container = frame
                        childComposeView =
                            ComposeView(context).apply {
                                setContent {
                                    scenes.Scene(tag = "detachedInner") {
                                        Block(color = Color.Red)
                                        Panel(effect, 50, 50, 100, 100, layer = { clip = true })
                                    }
                                }
                            }
                        frame.addView(childComposeView)
                    }
                },
            )
        }
        scenes.capture("initial").assertPixelColor(Color.Cyan, 100, 100)

        // Detach and re-attach while a backdrop effect is active.
        rule.runOnUiThread { container.removeView(childComposeView) }
        rule.waitForIdle()
        rule.runOnUiThread { container.addView(childComposeView) }
        scenes.capture("reattached while active").assertPixelColor(Color.Cyan, 100, 100)

        // Clear the backdrop effect and detach immediately in the same turn, then re-attach.
        rule.runOnUiThread {
            effect = null
            container.removeView(childComposeView)
        }
        rule.waitForIdle()
        rule.runOnUiThread { container.addView(childComposeView) }
        scenes.capture("reattached after clear").assertPixelColor(Color.Red, 100, 100)

        rule.runOnIdle { effect = InvertBackdropEffect }
        scenes.capture("re-enabled after reattach").assertPixelColor(Color.Cyan, 100, 100)
    }

    @Test
    fun postDeactivation_unwrappedLayerAndMirror_renderUpdatedContentAndReenableCleanly() {
        var contentColor by mutableStateOf(Color.Blue)
        var effect by mutableStateOf<RenderEffect?>(InvertBackdropEffect)
        scenes.setContent {
            val contentLayer = rememberGraphicsLayer()
            val mirrorLayer = rememberGraphicsLayer()
            Block(
                modifier =
                    Modifier.drawBehind {
                        drawRect(Color.Red)
                        contentLayer.topLeft = IntOffset(10, 10)
                        contentLayer.record(IntSize(80, 80)) { drawRect(contentColor) }
                        mirrorLayer.topLeft = IntOffset(110, 10)
                        mirrorLayer.record(IntSize(80, 80)) {
                            drawIntoCanvas { canvas ->
                                drawUnparented(canvas, Size(80f, 80f)) { drawLayer(contentLayer) }
                            }
                        }
                        drawLayer(contentLayer)
                        drawLayer(mirrorLayer)
                    }
            )
            Panel(effect, 10, 10, 80, 80, layer = { clip = true })
        }
        val active = scenes.capture("active")
        active.assertPixelColor(Color.Yellow, 50, 50)
        active.assertPixelColor(Color.Blue, 150, 50)

        rule.runOnIdle {
            effect = null
            contentColor = Color.Green
        }
        val deactivated = scenes.capture("deactivated and updated")
        deactivated.assertPixelColor(Color.Green, 50, 50)
        deactivated.assertPixelColor(Color.Green, 150, 50)

        rule.runOnIdle {
            effect = InvertBackdropEffect
            contentColor = Color.Red
        }
        val reenabled = scenes.capture("re-enabled and updated")
        reenabled.assertPixelColor(Color.Cyan, 50, 50)
        reenabled.assertPixelColor(Color.Red, 150, 50)
    }

    @Test
    fun firstBackdropRenderEffect_setInsideDrawBehind_activatesWithoutDeadlockAndFilters() {
        var enableInDraw by mutableStateOf(false)
        scenes.setContent {
            val panel = rememberGraphicsLayer()
            Block(
                modifier =
                    Modifier.drawBehind {
                        drawRect(Color.Red)
                        if (panel.size != IntSize(100, 100)) {
                            panel.record(IntSize(100, 100)) {
                                drawRect(Color.Green, Offset(10f, 10f), Size(20f, 20f))
                            }
                        }
                        panel.topLeft = IntOffset(50, 50)
                        if (enableInDraw && panel.backdropRenderEffect == null) {
                            panel.backdropRenderEffect = InvertBackdropEffect
                        }
                        drawLayer(panel)
                    }
            )
        }
        val before = scenes.capture("before mid-pass activation")
        before.assertPixelColor(Color.Red, 100, 100)
        before.assertPixelColor(Color.Green, 70, 70)

        rule.runOnIdle { enableInDraw = true }
        val activated = scenes.captureAfterFrames("after mid-pass activation")
        activated.assertPixelColor(Color.Cyan, 100, 100)
        activated.assertPixelColor(Color.Green, 70, 70)
        activated.assertPixelColor(Color.Red, 20, 20)
    }

    @Test
    fun dispatchDraw_swallowedDrawException_abortsBackdropPassAndRecoversNextFrame() {
        var bgColor by mutableStateOf(Color.Red)
        val shouldThrow = AtomicBoolean(false)
        val bgDraws = AtomicInteger(0)
        lateinit var hostView: AndroidComposeView
        rule.setContent {
            hostView = LocalView.current as AndroidComposeView
            scenes.Scene {
                Block(
                    modifier =
                        Modifier.drawBehind {
                            bgDraws.incrementAndGet()
                            drawRect(bgColor)
                        }
                )
                Panel(InvertBackdropEffect, 50, 50, 100, 100, layer = { clip = true })
            }
            Box(
                Modifier.size(1.dp).drawBehind {
                    bgColor
                    if (shouldThrow.compareAndSet(true, false)) {
                        throw IllegalStateException("draw pass failure")
                    }
                }
            )
        }
        scenes.capture("initial").assertPixelColor(Color.Cyan, 100, 100)

        val caught = mutableListOf<Throwable>()
        var previousHandler: RootForTest.UncaughtExceptionHandler? = null
        rule.runOnUiThread {
            previousHandler = hostView.uncaughtExceptionHandler
            (hostView as RootForTest).setUncaughtExceptionHandler(
                object : RootForTest.UncaughtExceptionHandler {
                    override fun onUncaughtException(t: Throwable) {
                        caught.add(t)
                    }
                }
            )
        }
        try {
            rule.runOnIdle {
                bgDraws.set(0)
                shouldThrow.set(true)
                bgColor = Color.Blue
            }
            rule.awaitFrames(2)
            rule.runOnIdle {
                assertThat(caught).hasSize(1)
                assertThat(caught[0]).isInstanceOf(IllegalStateException::class.java)
                assertThat(caught[0]).hasMessageThat().isEqualTo("draw pass failure")
                assertThat(bgDraws.get()).isEqualTo(1)
            }

            rule.runOnIdle { bgColor = Color.Green }
            rule.runOnUiThread { hostView.invalidate() }
            scenes.capture("recovered").assertPixelColor(Color.Magenta, 100, 100)
        } finally {
            rule.runOnUiThread {
                (hostView as RootForTest).setUncaughtExceptionHandler(previousHandler)
            }
        }
    }

    @Test
    fun graphicsLayer_unchangedOutsets_propertyUpdateDoesNotRerecord() {
        var translationX by mutableFloatStateOf(0f)
        var outsets by mutableStateOf(LayerOutsets(16.dp))
        val drawCount = AtomicInteger(0)

        rule.setContent {
            Box(
                Modifier.size(100.dp)
                    .graphicsLayer {
                        this.outsets = outsets
                        this.translationX = translationX
                    }
                    .drawBehind {
                        drawCount.incrementAndGet()
                        drawRect(Color.Red)
                    }
            )
        }
        rule.waitForIdle()
        val initialDraws = drawCount.get()
        assertThat(initialDraws).isAtLeast(1)

        rule.runOnIdle { translationX = 25f }
        rule.waitForIdle()
        rule.awaitFrames(2)
        assertThat(drawCount.get()).isEqualTo(initialDraws)

        rule.runOnIdle { outsets = LayerOutsets(24.dp) }
        rule.waitForIdle()
        rule.awaitFrames(2)
        assertThat(drawCount.get()).isEqualTo(initialDraws + 1)
    }

    @Test
    fun dispatchDraw_postDrawError_forwardedToUncaughtExceptionHandler() {
        class PostDrawError : Error("post-draw backdrop replay error")

        var bgColor by mutableStateOf(Color.Red)
        val armed = AtomicBoolean(false)
        val seenBlueInMainDraw = AtomicBoolean(false)
        lateinit var hostView: AndroidComposeView
        scenes.setContent {
            hostView = LocalView.current as AndroidComposeView
            Block(
                modifier =
                    Modifier.drawBehind {
                        drawRect(bgColor)
                        if (bgColor == Color.Blue && armed.get()) {
                            if (!seenBlueInMainDraw.compareAndSet(false, true)) {
                                if (armed.compareAndSet(true, false)) {
                                    throw PostDrawError()
                                }
                            }
                        }
                    }
            )
            Panel(InvertBackdropEffect, 50, 50, 100, 100, layer = { clip = true })
        }
        scenes.capture("initial").assertPixelColor(Color.Cyan, 100, 100)

        val caught = mutableListOf<Throwable>()
        var previousHandler: RootForTest.UncaughtExceptionHandler? = null
        rule.runOnUiThread {
            previousHandler = hostView.uncaughtExceptionHandler
            (hostView as RootForTest).setUncaughtExceptionHandler(
                object : RootForTest.UncaughtExceptionHandler {
                    override fun onUncaughtException(t: Throwable) {
                        caught.add(t)
                    }
                }
            )
        }
        try {
            rule.runOnIdle {
                armed.set(true)
                bgColor = Color.Blue
            }
            rule.awaitFrames(2)
            rule.runOnIdle {
                assertThat(seenBlueInMainDraw.get()).isTrue()
                assertThat(caught).hasSize(1)
                assertThat(caught[0]).isInstanceOf(PostDrawError::class.java)
            }
        } finally {
            rule.runOnUiThread {
                (hostView as RootForTest).setUncaughtExceptionHandler(previousHandler)
            }
        }
    }
}
