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

import android.content.ComponentCallbacks2
import android.graphics.PixelFormat
import android.graphics.RenderNode
import android.graphics.drawable.Drawable
import android.os.Build
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.testutils.assertPixelColor
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PixelMap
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
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import androidx.test.filters.SdkSuppress
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@LargeTest
@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.S)
class BackdropCaptureTest {
    @get:Rule val rule = createComposeRule()
    private val scenes = BackdropTestScenes(rule)

    @Test
    fun contentBehind_changedCulledMovedAndResized_isFilteredAsItIsNow() {
        var background by mutableStateOf(Color.Red)
        var layerEffect by mutableStateOf<RenderEffect?>(IdentityBackdropEffect)
        var layerX by mutableFloatStateOf(-150f)
        var panelX by mutableIntStateOf(50)
        var panelWidth by mutableIntStateOf(40)
        scenes.setContent {
            Block(modifier = Modifier.drawBehind { drawRect(background) })
            Box(
                Modifier.bounds(0, 0, 40, 200)
                    .graphicsLayer {
                        backdropRenderEffect = layerEffect
                        translationX = layerX
                        clip = true
                    }
                    .background(Color.Blue)
            )
            Panel(InvertBackdropEffect, panelX, 50, panelWidth, 80, layer = { clip = true })
        }
        scenes.capture().assertPixelColor(Color.Cyan, 70, 90)
        rule.runOnIdle { background = Color.Green }
        scenes.capture("culled").assertPixelColor(Color.Magenta, 70, 90)
        rule.runOnIdle { layerEffect = null }
        scenes.capture("cleared").assertPixelColor(Color.Magenta, 70, 90)
        rule.runOnIdle { layerX = 50f }
        scenes.capture("moved in").assertPixelColor(Color.Yellow, 70, 90)
        rule.runOnIdle { panelWidth = 100 }
        val resized = scenes.capture("resized")
        resized.assertPixelColor(Color.Yellow, 70, 90)
        resized.assertPixelColor(Color.Magenta, 120, 90)
        rule.runOnIdle { panelX = 100 }
        val moved = scenes.capture("moved")
        moved.assertPixelColor(Color.Magenta, 150, 90)
        moved.assertPixelColor(Color.Blue, 70, 90)
    }

    @Test
    fun trimMemory_rebuildsBackdropAfterMemoryTrim() {
        val trimMemoryCall = runCatching {
            val wmClass = Class.forName("android.view.WindowManagerGlobal")
            val instance = wmClass.getMethod("getInstance").invoke(null)
            val method = wmClass.getMethod("trimMemory", Int::class.javaPrimitiveType)
            Triple(wmClass, instance, method)
        }
            .getOrNull()
        assumeTrue("WindowManagerGlobal.trimMemory is not reachable", trimMemoryCall != null)

        var background by mutableStateOf(Color.Green)
        scenes.setContent {
            Block(modifier = Modifier.drawBehind { drawRect(background) })
            Panel(InvertBackdropEffect, 50, 50, 100, 80, layer = { clip = true })
        }
        scenes.capture("before trim").assertPixelColor(Color.Magenta, 100, 90)

        var trimmed = false
        rule.runOnUiThread {
            trimmed =
                runCatching {
                    trimMemoryCall!!
                        .third
                        .invoke(
                            trimMemoryCall.second,
                            ComponentCallbacks2.TRIM_MEMORY_BACKGROUND,
                        )
                }
                    .isSuccess
        }
        assumeTrue("WindowManagerGlobal.trimMemory invocation failed", trimmed)
        scenes.capture("trimmed").assertPixelColor(Color.Magenta, 100, 90)
        rule.runOnIdle { background = Color.Red }
        scenes.capture("rebuilt").assertPixelColor(Color.Cyan, 100, 90)
    }

    @Test
    fun effectSetAfterTheFirstFrame_insideLayersThatAreNotDrawnAgain_showsTheBackdrop() {
        var outerEffect by mutableStateOf<RenderEffect?>(null)
        var innerEffect by mutableStateOf<RenderEffect?>(null)
        var innerX by mutableIntStateOf(0)
        var background by mutableStateOf(Color.Red)
        lateinit var view: View
        scenes.setContent {
            view = LocalView.current
            Block(modifier = Modifier.drawBehind { drawRect(background) })
            Panel(outerEffect, 20, 20, 160, 160) {
                Block(layer = {}) {
                    Panel(innerEffect, innerX, 0, 120, 160) {
                        Block(10, 10, 15, 15, color = Color.Yellow)
                    }
                }
            }
        }
        scenes.capture("none").assertPixelColor(Color.Red, 100, 100)
        assertThat(
                drawPassesCausedBy(view) { rule.runOnIdle { innerEffect = InvertBackdropEffect } }
            )
            .isEqualTo(1)
        val inner = scenes.capture("inner")
        inner.assertPixelColor(Color.Cyan, 100, 100)
        inner.assertPixelColor(Color.Yellow, 35, 35)

        rule.runOnIdle {
            outerEffect = InvertBackdropEffect
            background = Color.Blue
        }
        val both = scenes.capture("both")
        both.assertPixelColor(Color.Yellow, 165, 100)
        both.assertPixelColor(Color.Blue, 100, 100)

        rule.runOnIdle {
            outerEffect = null
            innerEffect = null
        }
        rule.runOnIdle {
            innerX = 40
            background = Color.Green
        }
        scenes.capture("null").assertPixelColor(Color.Green, 100, 100)
        rule.runOnIdle { innerEffect = InvertBackdropEffect }
        val restored = scenes.capture("restored")
        restored.assertPixelColor(Color.Green, 40, 100)
        restored.assertPixelColor(Color.Magenta, 100, 100)
    }

    @Test
    fun panels_reorderedOrMovedWithMovableContent_filterFromTheirNewPlace() {
        var reparentPhase by mutableStateOf(false)
        var firstOnTop by mutableStateOf(false)
        var inRight by mutableStateOf(false)
        scenes.setContent {
            if (!reparentPhase) {
                Block(layer = {}) {
                    Block(color = Color.Red)
                    Box(Modifier.zIndex(if (firstOnTop) 2f else 0f).graphicsLayer {}) {
                        Panel(SwapRedGreenBackdropEffect, 40, 40, 90, 90) {
                            Block(40, 30, 30, 30, color = Color.Red)
                        }
                    }
                    Box(Modifier.zIndex(1f).graphicsLayer {}.graphicsLayer {}) {
                        Panel(SwapRedGreenBackdropEffect, 70, 40, 90, 90)
                    }
                }
            } else {
                val panel = remember {
                    movableContentOf {
                        Panel(InvertBackdropEffect, 0, 0, 70, 70) {
                            Block(25, 25, 16, 16, color = Color.Green)
                        }
                    }
                }
                Block(modifier = SplitBackground)
                Block(10, 50, 80, 80, layer = {}) { if (!inRight) panel() }
                Box(Modifier.bounds(65, 50, 80, 80).graphicsLayer {}.graphicsLayer {}) {
                    if (inRight) panel()
                }
            }
        }
        for (step in 0..2) {
            rule.runOnIdle { firstOnTop = step % 2 == 1 }
            val p = scenes.capture("step $step")
            p.assertPixelColor(Color.Green, 55, 85)
            p.assertPixelColor(Color.Green, 148, 85)
            p.assertPixelColor(Color.Red, 100, 120)
            p.assertPixelColor(if (firstOnTop) Color.Red else Color.Green, 95, 85)
        }
        rule.runOnIdle { reparentPhase = true }
        val left = scenes.capture("left")
        left.assertPixelColor(Color.Cyan, 20, 60)
        left.assertPixelColor(Color.Green, 43, 83)
        left.assertPixelColor(Color.Blue, 125, 60)

        rule.runOnIdle { inRight = true }
        val right = scenes.capture("right")
        right.assertPixelColor(Color.Red, 20, 60)
        right.assertPixelColor(Color.Cyan, 75, 60)
        right.assertPixelColor(Color.Yellow, 125, 60)

        rule.runOnIdle { inRight = false }
        scenes.capture("left again").assertPixelColor(Color.Cyan, 20, 60)
    }

    private fun stackMarker(index: Int) = IntOffset(28 + 28 * (index % 6), 158 - 40 * (index / 6))

    @Test
    fun stackedPanels_showEachOtherFourDeep_andKeepContentWithoutBackdropBeyondThat() {
        var count by mutableIntStateOf(4)
        scenes.setContent {
            Block(color = Color.Red)
            repeat(count) { i ->
                val top = i == count - 1
                val left = if (i == 1 || i == 2) 40 else 10
                val marker = stackMarker(i)
                val effect = if (top) SwapRedGreenBackdropEffect else IdentityBackdropEffect
                Panel(effect, left, 10, 190 - left, 180, layer = { clip = true }) {
                    if (!top) Block(marker.x - left - 8, marker.y - 18, 16, 16, color = Color.White)
                }
            }
        }
        fun PixelMap.assertStackShows(vararg panels: Int) {
            assertPixelColor(Color.Red, 5, 5)
            assertPixelColor(Color.Green, 100, 60)
            for (panelIndex in panels) {
                assertPixelColor(Color.White, stackMarker(panelIndex).x, stackMarker(panelIndex).y)
            }
        }
        scenes.capture("4").assertStackShows(0, 1, 2)

        rule.runOnIdle { count = 5 }
        scenes.capture("5").assertStackShows(0, 1, 2, 3)

        rule.runOnIdle { count = 12 }
        scenes.capture("12").assertStackShows(0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10)
        rule.runOnIdle { count = 4 }
        scenes.capture("4 again").assertStackShows(0, 1, 2)
    }

    @Test
    fun backdropLayerOrContainer_revivedWhenDrawnOnceAndWithheldWhenDrawnRepeatedly() {
        var mode by mutableIntStateOf(0)
        var cardRecorded = false
        val blur = BlurEffect(16f, 16f, TileMode.Clamp)
        scenes.setContent {
            val card = rememberGraphicsLayer()
            val second = rememberGraphicsLayer()
            val cardPanel = rememberGraphicsLayer()
            val appLayer = rememberGraphicsLayer()
            Block(
                modifier =
                    SplitBackground.drawBehind {
                        if (!cardRecorded) {
                            cardRecorded = true
                            cardPanel.recordBlurPanel(IntOffset(50, 5), IntSize(100, 35))
                            card.recordScene { drawLayer(cardPanel) }
                        }
                        if (mode >= 2) {
                            card.recordScene {
                                drawLayer(cardPanel)
                                if (mode == 3) translate(0f, 5f) { drawLayer(cardPanel) }
                            }
                            second.recordScene { if (mode == 2) drawLayer(cardPanel) }
                            drawLayer(second)
                        }
                        if (mode >= 1) drawLayer(card)
                    }
            )
            if (mode >= 2) {
                Block(
                    modifier =
                        Modifier.drawWithContent {
                            appLayer.record(IntSize(80, 65)) { this@drawWithContent.drawContent() }
                            if (mode == 2) translate(60f, 55f) { drawLayer(appLayer) }
                            if (mode == 3) {
                                translate(60f, 55f) { drawLayer(appLayer) }
                                translate(60f, 125f) { drawLayer(appLayer) }
                            }
                        }
                ) {
                    Panel(blur, 0, 0, 80, 35, layer = { clip = true }) {
                        Block(30, 10, 20, 15, color = Color.Green)
                    }
                    Panel(blur, 0, 40, 80, 25, layer = { clip = true })
                }
            }
        }
        scenes.capture("undrawn").assertPixelColor(Color.Red, 98, 20)
        rule.runOnIdle { mode = 1 }
        scenes.capture("revived").assertMixedRedBlue(98, 20)
        rule.runOnIdle { mode = 2 }
        val twoParentsSingleContainer = scenes.capture("2 parents, container once")
        twoParentsSingleContainer.assertSharpSplit(20)
        twoParentsSingleContainer.assertPixelColor(Color.Green, 100, 70)
        twoParentsSingleContainer.assertMixedRedBlue(98, 60)
        twoParentsSingleContainer.assertMixedRedBlue(98, 105)

        rule.runOnIdle { mode = 3 }
        val repeatedDraws = scenes.capture("twice in parent, container twice")
        repeatedDraws.assertSharpSplit(20)
        repeatedDraws.assertPixelColor(Color.Green, 100, 70)
        repeatedDraws.assertPixelColor(Color.Green, 100, 140)
        repeatedDraws.assertPixelColor(Color.Red, 98, 60)
        repeatedDraws.assertPixelColor(Color.Red, 98, 130)

        rule.runOnIdle { mode = 4 }
        val recovered = scenes.capture("recovered")
        recovered.assertMixedRedBlue(98, 20)
        recovered.assertPixelColor(Color.Red, 98, 65)
    }

    private class DrawPassCounter : Drawable() {
        var passes = 0

        override fun draw(canvas: android.graphics.Canvas) {
            passes++
        }

        override fun setAlpha(alpha: Int) {}

        override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) {}

        @Deprecated("Deprecated in Java") override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }

    private fun drawPassesCausedBy(view: View, action: () -> Unit): Int {
        val counter = DrawPassCounter()
        var previousForeground: Drawable? = null
        rule.runOnUiThread {
            previousForeground = view.foreground
            view.foreground = counter
        }
        try {
            rule.waitForIdle()
            rule.awaitFrames(2)
            rule.runOnIdle { counter.passes = 0 }
            action()
            rule.waitForIdle()
            rule.awaitFrames(3)
            return rule.runOnIdle { counter.passes }
        } finally {
            rule.runOnUiThread { view.foreground = previousForeground }
        }
    }

    @Test
    fun backdropLayer_drawnOffScreenOrIntoBitmaps_hasNoOffScreenBackdropAndTakesNoWindowPass() {
        var background by mutableStateOf(Color.Red)
        lateinit var panel: GraphicsLayer
        lateinit var offWindow: GraphicsLayer
        lateinit var view: View
        scenes.setContent {
            view = LocalView.current
            offWindow = rememberGraphicsLayer()
            panel = rememberGraphicsLayer()
            Block(
                modifier =
                    Modifier.drawBehind {
                        drawRect(background)
                        panel.backdropRenderEffect = InvertBackdropEffect
                        panel.record(IntSize(120, 120)) {
                            drawRect(Color.Blue, size = Size(20f, 20f))
                        }
                        translate(40f, 40f) { drawLayer(panel) }
                    }
            )
        }
        scenes.capture("before").assertPixelColor(Color.Cyan, 100, 100)

        lateinit var snapshot: PixelMap
        assertThat(drawPassesCausedBy(view) { snapshot = panel.snapshotOnMain().toPixelMap() })
            .isEqualTo(0)
        snapshot.assertColorNear(Color.Blue, 10, 10)
        snapshot.assertColorNear(Color.Cyan, 60, 60)

        lateinit var swPixels: PixelMap
        rule.runOnUiThread {
            val image = ImageBitmap(120, 120)
            drawUnparented(Canvas(image), Size(120f, 120f)) { drawLayer(panel) }
            swPixels = image.toPixelMap()
            offWindow.backdropRenderEffect = InvertBackdropEffect
            offWindow.recordScene { drawRect(Color.Blue, size = Size(20f, 20f)) }
        }
        swPixels.assertColorNear(Color.Blue, 10, 10)
        assertThat(swPixels[60, 60].alpha).isLessThan(0.02f)

        val offPixels = offWindow.snapshotOnMain().toPixelMap()
        offPixels.assertColorNear(Color.Blue, 10, 10)
        assertThat(offPixels[35, 35].alpha).isLessThan(0.02f)

        rule.runOnIdle { background = Color.Green }
        scenes.capture("background changed").assertPixelColor(Color.Magenta, 100, 100)
    }

    @Test
    fun layoutThatMovesABackdropLayer_takesOneDrawPass() {
        var x by mutableIntStateOf(50)
        lateinit var view: View
        val blur = BlurEffect(20f, 20f, TileMode.Clamp)
        scenes.setContent {
            view = LocalView.current
            Block(modifier = SplitBackground)
            Box(
                Modifier.offset { IntOffset(x, 50) }
                    .size(100.dp)
                    .graphicsLayer {
                        backdropRenderEffect = blur
                        clip = true
                    }
            )
        }
        scenes.capture().assertMixedRedBlue(98, 100)
        assertThat(drawPassesCausedBy(view) { rule.runOnIdle { x = 60 } }).isEqualTo(1)
        val moved = scenes.capture("moved")
        moved.assertMixedRedBlue(98, 100)
        moved.assertPixelColor(Color.Red, 55, 100)
    }

    @Test
    fun lazyColumnOfBlurringItems_scrolled_everyItemAndOverlayBlursAndNoneIsLeftOut() {
        val state = LazyListState()
        val itemBlur = BlurEffect(8f, 8f, TileMode.Clamp)
        scenes.setContent {
            Block(modifier = SplitBackground)
            Panel(InvertBackdropEffect, 0, 120, 200, 80, layer = { clip = true })
            LazyColumn(state = state, modifier = Modifier.size(200.dp)) {
                items(30) {
                    Box(Modifier.fillMaxWidth().height(16.dp)) {
                        Panel(itemBlur, 4, 2, 192, 12, layer = { clip = true }) {
                            Block(6, 3, 6, 6, color = Color.Green)
                        }
                    }
                }
            }
            Panel(InvertBackdropEffect, 0, 0, 200, 32, layer = { clip = true })
        }
        for (distance in listOf(0f, 45f, -20f)) {
            if (distance != 0f) rule.runOnIdle { runBlocking { state.scrollBy(distance) } }
            val pixels = scenes.capture("scroll $distance")
            val visible =
                state.layoutInfo.visibleItemsInfo.filter {
                    it.offset >= 0 && it.offset + it.size <= 200
                }
            assertThat(visible.size).isAtLeast(11)
            for (item in visible) {
                val y = item.offset + item.size / 2
                if (y < 32) {
                    pixels.assertPixelColor(Color.Magenta, 13, y)
                } else if (y in 36..115) {
                    pixels.assertMixedRedBlue(98, y, "item ${item.index}")
                    pixels.assertPixelColor(Color.Green, 13, y)
                } else if (y > 125) {
                    assertWithMessage("item ${item.index}: ${pixels[98, y]}")
                        .that(pixels[98, y].let { it.green > 0.9f && it.red in 0.2f..0.8f })
                        .isTrue()
                }
            }
        }
    }

    @Composable
    private fun ThreeBandScrollingBackdropColumn(scrollY: () -> Float, modifier: Modifier) {
        // Horizontal color bands: Red [0..60), Green [60..120), Blue [120..200).
        Block(
            modifier =
                Modifier.drawBehind {
                    drawRect(Color.Red, Offset(0f, 0f), Size(size.width, 60f))
                    drawRect(Color.Green, Offset(0f, 60f), Size(size.width, 60f))
                    drawRect(Color.Blue, Offset(0f, 120f), Size(size.width, 80f))
                }
        )
        Box(Modifier.size(SceneSize.dp).graphicsLayer { clip = true }.then(modifier)) {
            Column(
                Modifier.fillMaxWidth().graphicsLayer { translationY = -scrollY() },
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                repeat(3) {
                    Box(
                        Modifier.fillMaxWidth().height(70.dp).graphicsLayer {
                            clip = true
                            backdropRenderEffect = InvertBackdropEffect
                        }
                    )
                }
            }
        }
    }

    private fun PixelMap.assertThreeBandAtRest() {
        assertPixelColor(Color.Cyan, 100, 30)
        assertPixelColor(Color.Magenta, 100, 100)
        assertPixelColor(Color.Yellow, 100, 180)
    }

    private fun PixelMap.assertThreeBandScrolled40() {
        assertPixelColor(Color.Cyan, 100, 15)
        assertPixelColor(Color.Cyan, 100, 50)
        assertPixelColor(Color.Magenta, 100, 90)
        assertPixelColor(Color.Yellow, 100, 155)
    }

    @Test
    fun panelsInsideLayerRedirectedThroughRawRenderNode_recoverBackdropWhenRedirectionEnds() {
        var redirectToRawNode by mutableStateOf(false)
        var scrollY by mutableFloatStateOf(0f)
        scenes.setContent {
            val stretchNode = remember { RenderNode("stretch") }
            ThreeBandScrollingBackdropColumn(
                scrollY = { scrollY },
                modifier =
                    Modifier.drawWithContent {
                        if (
                            redirectToRawNode &&
                                drawContext.canvas.nativeCanvas.isHardwareAccelerated
                        ) {
                            stretchNode.setPosition(0, 0, size.width.toInt(), size.height.toInt())
                            val recordingCanvas = stretchNode.beginRecording()
                            try {
                                val outerDraw = this
                                draw(this, layoutDirection, Canvas(recordingCanvas), size) {
                                    outerDraw.drawContent()
                                }
                            } finally {
                                stretchNode.endRecording()
                            }
                            drawIntoCanvas { it.nativeCanvas.drawRenderNode(stretchNode) }
                        } else {
                            drawContent()
                        }
                    },
            )
        }
        scenes.capture("before").assertThreeBandAtRest()

        rule.runOnIdle {
            redirectToRawNode = true
            scrollY = 10f
        }
        rule.waitForIdle()
        rule.runOnIdle { scrollY = 20f }
        scenes.capture("during raw RenderNode")

        rule.runOnIdle {
            redirectToRawNode = false
            scrollY = 0f
        }
        scenes.capture("after").assertThreeBandAtRest()

        rule.runOnIdle { scrollY = 40f }
        scenes.capture("scrolled after").assertThreeBandScrolled40()
    }

    @Test
    fun panelsInsideLayerRedirectedThroughGraphicsLayer_keepBackdropDuringAndAfter() {
        var redirectToLayer by mutableStateOf(false)
        var wasRedirecting = false
        var scrollY by mutableFloatStateOf(0f)
        scenes.setContent {
            val stretchLayer = rememberGraphicsLayer()
            ThreeBandScrollingBackdropColumn(
                scrollY = { scrollY },
                modifier =
                    Modifier.drawWithContent {
                        if (redirectToLayer) {
                            wasRedirecting = true
                            val outerDraw = this
                            stretchLayer.record(IntSize(size.width.toInt(), size.height.toInt())) {
                                outerDraw.drawContent()
                            }
                            drawLayer(stretchLayer)
                        } else {
                            if (wasRedirecting) {
                                wasRedirecting = false
                                stretchLayer.record(IntSize.Zero) {}
                            }
                            drawContent()
                        }
                    },
            )
        }
        scenes.capture("before").assertThreeBandAtRest()

        rule.runOnIdle {
            redirectToLayer = true
            scrollY = 20f
        }
        val during = scenes.capture("during GraphicsLayer redirect")
        during.assertPixelColor(Color.Cyan, 100, 30)
        during.assertPixelColor(Color.Magenta, 100, 90)
        during.assertPixelColor(Color.Yellow, 100, 170)

        rule.runOnIdle {
            redirectToLayer = false
            scrollY = 0f
        }
        scenes.capture("after").assertThreeBandAtRest()

        rule.runOnIdle { scrollY = 40f }
        scenes.capture("scrolled after").assertThreeBandScrolled40()
    }
}
