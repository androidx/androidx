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

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.testutils.assertPixelColor
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.LayerOutsets
import androidx.compose.ui.graphics.OffsetEffect
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import androidx.test.filters.SdkSuppress
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@LargeTest
@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.S)
class BackdropRenderEffectTest {
    @get:Rule val rule = createComposeRule()
    private val scenes = BackdropTestScenes(rule)

    @Test
    fun backdropRenderEffect_inGraphicsLayer_filtersBackdropKeepsContentAndChainsPanels() {
        val blur16 = BlurEffect(16f, 16f, TileMode.Clamp)
        val blur20 = BlurEffect(20f, 20f, TileMode.Clamp)
        scenes.setContent {
            Block(modifier = SplitBackground)
            Panel(InvertBackdropEffect, 20, 10, 80, 70) { Block(0, 0, 16, 16, color = Color.Green) }
            Panel(blur16, 60, 20, 110, 60, layer = { clip = true })
            Block(145, 25, 15, 15, color = Color.Red)
            Panel(blur20, 30, 105, 140, 85, layer = { clip = true }) {
                Panel(InvertBackdropEffect, 20, 15, 100, 55)
            }
        }
        val p = scenes.capture()
        p.assertPixelColor(Color.Cyan, 45, 45)
        p.assertPixelColor(Color.Green, 28, 18)
        p.assertPixelColor(Color.Red, 152, 32)
        p.assertPixelColor(Color.Red, 10, 10)
        assertThat(p[103, 50].let { it.green > 0.2f && it.red < 0.05f && it.blue > 0.9f }).isTrue()
        p.assertMixedRedBlue(98, 112)
        val chained = p[98, 147]
        assertThat(chained.green > 0.9f && chained.red in 0.2f..0.8f && chained.blue in 0.2f..0.8f)
            .isTrue()
    }

    @Test
    fun backdropRenderEffect_onGraphicsLayer_filtersOnlyWhatWasDrawnBeforeTheLayer() {
        val blur = BlurEffect(20f, 20f, TileMode.Clamp)
        var effect by mutableStateOf<RenderEffect?>(blur)
        var leftOutset by mutableIntStateOf(0)
        lateinit var layer: GraphicsLayer
        scenes.setContent {
            val panel = rememberGraphicsLayer().also { layer = it }
            Block(
                modifier =
                    SplitBackground.drawBehind {
                        panel.backdropRenderEffect = effect
                        panel.setOutsets(leftOutset, 0, 0, 0)
                        panel.record(IntSize(80, 100)) {
                            drawRect(Color.Green, size = Size(20f, 20f))
                        }
                        translate(102f, 50f) { drawLayer(panel) }
                        drawRect(Color.Green, Offset(130f, 120f), Size(20f, 20f))
                    }
            )
        }
        val initial = scenes.capture("without outsets")
        initial.assertPixelColor(Color.Blue, 106, 100)
        initial.assertPixelColor(Color.Green, 112, 60)
        initial.assertPixelColor(Color.Green, 140, 130)
        assertThat(initial[122, 130].green).isLessThan(0.02f)

        rule.runOnIdle {
            assertThat(layer.backdropRenderEffect).isEqualTo(blur)
            leftOutset = 24
        }
        val outset = scenes.capture("with left outset")
        outset.assertMixedRedBlue(106, 100)
        outset.assertMixedRedBlue(96, 100)

        rule.runOnIdle { effect = null }
        val cleared = scenes.capture("effect cleared")
        cleared.assertPixelColor(Color.Red, 96, 100)
        cleared.assertPixelColor(Color.Blue, 106, 100)
        cleared.assertPixelColor(Color.Green, 112, 60)
        rule.runOnIdle { assertThat(layer.backdropRenderEffect).isNull() }
    }

    @Test
    fun clampedBlur_andOutsets_readAndShowWithinBoundsAndOutsets() {
        var clipped by mutableStateOf(false)
        var layerOutsets by mutableStateOf(LayerOutsets.Zero)
        val clampedBlur = BlurEffect(20f, 20f, TileMode.Clamp)
        scenes.setContent {
            Block(
                modifier =
                    Modifier.drawBehind {
                        drawRect(Color.Red)
                        drawRect(Color.Blue, Offset(100f, 0f), Size(35f, size.height))
                        drawRect(Color.Green, Offset(135f, 0f), Size(65f, size.height))
                    }
            )
            Panel(
                clampedBlur,
                102,
                70,
                60,
                60,
                layer = {
                    clip = clipped
                    outsets = layerOutsets
                },
            )
        }
        for (isClipped in listOf(false, true)) {
            rule.runOnIdle { clipped = isClipped }
            val p = scenes.capture("zero outsets, clip=$isClipped")
            assertThat(p[135, 100].let { it.blue > 0.2f && it.green > 0.2f && it.red < 0.02f })
                .isTrue()
            assertThat(p[104, 100].let { it.red < 0.02f && it.blue > 0.9f }).isTrue()
            p.assertPixelColor(Color.Red, 98, 100)
        }
        rule.runOnIdle {
            clipped = true
            layerOutsets = LayerOutsets(left = 30.dp, right = 10.dp)
        }
        val clipOutset = scenes.capture("clipped with outsets")
        clipOutset.assertMixedRedBlue(104, 100)
        clipOutset.assertPixelColor(Color.Red, 95, 100)
        clipOutset.assertPixelColor(Color.Green, 165, 100)

        rule.runOnIdle { clipped = false }
        val unclipOutset = scenes.capture("unclipped with outsets")
        unclipOutset.assertMixedRedBlue(98, 100)
        unclipOutset.assertPixelColor(Color.Red, 65, 100)
        unclipOutset.assertPixelColor(Color.Blue, 120, 65)
    }

    @Test
    fun decalBlur_inInnerComposeView_respectsOutsetsAndIsolatesFromOuterBackground() {
        val decalBlur = BlurEffect(8f, 8f, TileMode.Decal)
        scenes.setContent {
            AndroidView(
                modifier = Modifier.size(200.dp).background(Color.Yellow),
                factory = { context ->
                    ComposeView(context).apply {
                        setContent {
                            scenes.Scene(tag = "inner") {
                                Block(0, 0, 100, 200, color = Color.Red)
                                Block(100, 0, 60, 200, color = Color.Blue)
                                Panel(
                                    decalBlur,
                                    125,
                                    70,
                                    35,
                                    60,
                                    layer = { outsets = LayerOutsets(left = 35.dp) },
                                )
                                Panel(InvertBackdropEffect, 165, 70, 30, 60)
                            }
                        }
                    }
                },
            )
        }
        val inner = scenes.capture("outsets and view isolation")
        inner.assertMixedRedBlue(98, 100)
        inner.assertPixelColor(Color.Red, 50, 100)
        // Outer yellow AndroidView background is not captured by the inner ComposeView's backdrop.
        inner.assertPixelColor(Color.Yellow, 180, 100)
    }

    @Test
    fun decalBlur_stackedFourDeep_blursAndPropagatesContent() {
        val decalBlur = BlurEffect(8f, 8f, TileMode.Decal)
        scenes.setContent {
            Block(color = Color.Blue)
            repeat(3) { i ->
                Panel(decalBlur, 0, 0, 200, 200) {
                    Block(10 + 50 * i, 10, 36, 36, color = Color.Red)
                }
            }
            Panel(SwapRedGreenBackdropEffect, 0, 0, 200, 200, layer = { clip = true })
        }
        assertThat(scenes.capture("4 deep")[28, 28].green).isGreaterThan(0.5f)
    }

    @Test
    fun layersThatCullingCouldMisjudge_stayInTheBackdropWhenTheSceneIsDrawnAgain() {
        val wideOutline =
            object : Shape {
                override fun createOutline(
                    size: Size,
                    layoutDirection: LayoutDirection,
                    density: Density,
                ) = Outline.Rectangle(Rect(0f, 0f, 550f, 200f))
            }
        val drawWide = Modifier.drawBehind { drawRect(Color.Blue, size = Size(550f, 200f)) }
        var index by mutableIntStateOf(0)
        var background by mutableStateOf(Color.Green)
        var effect by mutableStateOf<RenderEffect?>(InvertBackdropEffect)
        scenes.setContent {
            key(index) {
                Block(modifier = Modifier.drawBehind { drawRect(background) })
                if (index == 0) {
                    Box(
                        Modifier.bounds(0, 0, 20, 200)
                            .graphicsLayer {
                                translationX = -350f
                                clipTo(wideOutline)
                            }
                            .then(drawWide)
                    )
                    Panel(effect)
                } else if (index == 1) {
                    Box(
                        Modifier.bounds(60, 60, 80, 80)
                            .graphicsLayer {
                                clip = true
                                outsets = LayerOutsets(left = 600.dp, top = 600.dp)
                            }
                            .background(Color.Blue)
                    )
                    Panel(effect)
                } else {
                    Block(
                        0,
                        0,
                        200,
                        200,
                        unbounded = true,
                        layer = {
                            rotationY = -75f
                            cameraDistance = 0.5f
                        },
                    ) {
                        Block(100, 0, 2000, 200, color = Color.Blue, layer = { clip = true })
                        Panel(effect, 100, 60, 80, 80, layer = { clip = true })
                    }
                }
            }
        }
        for (i in 0..2) {
            rule.runOnIdle {
                index = i
                background = Color.Green
                effect = InvertBackdropEffect
            }
            scenes.capture("case $i initial")
            rule.runOnIdle { background = Color.Red }
            val filtered = scenes.capture("case $i culled")
            rule.runOnIdle { effect = null }
            val scene = scenes.capture("case $i plain")
            // Perspective-rotated case 2 projects the panel just right of x = 100.
            val probeX = if (i == 2) 112 else 100
            scene.assertColorNear(Color.Blue, probeX, 100)
            filtered.assertColorNear(Color.Yellow, probeX, 100)
        }
    }

    private fun assertInvertEffect(
        inverted: List<Pair<Int, Int>> = emptyList(),
        unchanged: List<Pair<Int, Int>> = emptyList(),
        verify: ((scene: PixelMap, filtered: PixelMap) -> Unit)? = null,
        content: @Composable (effect: RenderEffect?) -> Unit,
    ) {
        var effect by mutableStateOf<RenderEffect?>(InvertBackdropEffect)
        scenes.setContent { content(effect) }
        val filtered = scenes.capture("filtered")
        rule.runOnIdle { effect = null }
        val scene = scenes.capture("plain")
        for ((x, y) in inverted) filtered.assertColorNear(scene[x, y].inverted, x, y)
        for ((x, y) in unchanged) filtered.assertColorNear(scene[x, y], x, y)
        if (verify != null) verify(scene, filtered)
        else if (inverted.isEmpty()) filtered.assertInvertedInside(scene)
    }

    @Test
    fun ancestorShadowAndOutsets_filterSceneAsDrawn() =
        assertInvertEffect(
            verify = { scene, filtered ->
                assertThat(scene[100, 135].red).isLessThan(0.96f)
                filtered.assertInvertedInside(scene)
            }
        ) { effect ->
            Block(color = Color.White)
            Block(
                60,
                50,
                80,
                80,
                unbounded = true,
                layer = {
                    shadow()
                    outsets = LayerOutsets(left = 30.dp, top = 20.dp)
                },
            ) {
                Panel(effect, -10, 0, 100, 100)
            }
        }

    @Test
    fun ancestorModulateAlphaOutsideBounds_filtersSceneAsDrawn() =
        assertInvertEffect(
            verify = { scene, filtered ->
                val blueOverRed = Color.Blue.copy(alpha = 0.75f).compositeOver(Color.Red)
                val invertedBlue =
                    blueOverRed.inverted.copy(alpha = 0.75f).compositeOver(blueOverRed)
                scene.assertColorNear(blueOverRed, 120, 120)
                filtered.assertColorNear(invertedBlue, 120, 120)
                filtered.assertColorNear(
                    Color.Cyan.copy(alpha = 0.75f).compositeOver(Color.Red),
                    75,
                    120,
                )
            }
        ) { effect ->
            Block(color = Color.Red)
            Block(
                20,
                20,
                40,
                40,
                unbounded = true,
                layer = {
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                    alpha = 0.75f
                },
            ) {
                Block(60, 60, 80, 80, color = Color.Blue)
                Panel(effect, 50, 50, 100, 100)
            }
        }

    @Test
    fun nestedTransformedAndPathClippedAncestors_filterSceneAsDrawn() =
        assertInvertEffect(
            inverted = listOf(75 to 75, 125 to 75, 75 to 125, 125 to 125),
            unchanged = listOf(52 to 52, 20 to 20, 180 to 180),
        ) { effect ->
            Block(modifier = QuadrantBackground)
            Box(
                Modifier.bounds(10, 10, 180, 180).graphicsLayer {
                    transformOrigin = TransformOrigin(0.5f, 0.5f)
                    turnAndScale(30f, 1.25f)
                }
            ) {
                Block {
                    Block(layer = { turnAndScale(60f, 0.8f, shape = DiamondShape) }) {
                        Block(40, 40, 50, 100, color = Color.Magenta)
                        Panel(effect, 40, 40, 100, 100)
                    }
                }
            }
        }

    @Test
    fun siblingShadowElevation_isIncludedInBackdrop() =
        assertInvertEffect(
            inverted = listOf(100 to 85, 100 to 90),
            unchanged = listOf(10 to 10, 190 to 190),
            verify = { scene, filtered ->
                assertThat(scene[100, 83].red).isLessThan(0.96f)
                for (y in 88..142 step 18) {
                    for (x in 58..142 step 28) {
                        filtered.assertColorNear(scene[x, y].inverted, x, y)
                    }
                }
            },
        ) { effect ->
            Block(color = Color.White)
            Block(60, 40, 80, 40, color = Color.White, layer = { shadow() })
            Panel(effect, 50, 80, 100, 70)
        }

    @Test
    fun panelOwnAlphaAndRenderEffect_composeOverFilteredBackdrop() =
        assertInvertEffect(
            unchanged = listOf(20 to 20, 180 to 180),
            verify = { _, filtered ->
                filtered.assertColorNear(
                    Color.Magenta.copy(alpha = 0.75f).compositeOver(Color.Red),
                    75,
                    100,
                )
                filtered.assertColorNear(
                    Color.Yellow.copy(alpha = 0.75f).compositeOver(Color.Blue),
                    125,
                    100,
                )
                filtered.assertColorNear(Color.Red, 60, 60)
            },
        ) { effect ->
            Block(modifier = SplitBackground)
            Panel(
                effect,
                layer = {
                    alpha = 0.75f
                    renderEffect = SwapRedGreenBackdropEffect
                },
            ) {
                Block(0, 0, 20, 20, color = Color.Green)
            }
        }

    @Test
    fun panelOwnTransformOriginAndPathClip_filterWithinClippedRegion() =
        assertInvertEffect(
            inverted = listOf(85 to 90, 115 to 90, 90 to 115, 145 to 95),
            unchanged = listOf(50 to 50, 150 to 50, 10 to 10),
        ) { effect ->
            Block(modifier = QuadrantBackground)
            Panel(
                effect,
                40,
                40,
                80,
                80,
                layer = {
                    transformOrigin = TransformOrigin(0f, 0f)
                    turnAndScale(0f, 1.5f, shape = DiamondShape)
                },
            )
        }

    @Test
    fun panelOwnShadowElevation_preservesShadowOutsideAndFiltersInside() =
        assertInvertEffect(
            unchanged = listOf(125 to 153, 20 to 20),
            verify = { scene, filtered ->
                assertThat(scene[125, 153].red).isLessThan(0.96f)
                filtered.assertPixelColor(Color.Cyan, 75, 100)
                filtered.assertPixelColor(Color.Black, 125, 100)
            },
        ) { effect ->
            Block(color = Color.White)
            Block(0, 0, 100, 200, color = Color.Red)
            Panel(effect, layer = { shadow(clip = true) })
        }

    @Test
    fun backdropInsideCompositingOrFadingAncestor_filtersWindowThroughGroup() {
        val compositing =
            listOf<GraphicsLayerScope.() -> Unit>(
                { compositingStrategy = CompositingStrategy.Offscreen },
                { colorFilter = ColorFilter.tint(Color.White, BlendMode.Modulate) },
                { renderEffect = OffsetEffect(0f, 0f) },
                { blendMode = BlendMode.Plus },
            )
        var index by mutableIntStateOf(0)
        var fadeAlpha by mutableFloatStateOf(0.5f)
        val drawWide =
            Modifier.size(360.dp, 100.dp).drawBehind {
                drawRect(Color.Red, size = Size(100f, 100f))
                if (!drawContext.canvas.nativeCanvas.quickReject(220f, 0f, 360f, 100f)) {
                    drawRect(Color.Blue, Offset(220f, 0f), Size(140f, 100f))
                }
            }
        scenes.setContent {
            Block(color = Color.Red)
            if (index < compositing.size) {
                key(index) {
                    val configure = compositing[index]
                    Box(Modifier.wrapContentSize(Alignment.TopStart, unbounded = true)) {
                        Block(
                            10,
                            50,
                            360,
                            100,
                            unbounded = true,
                            layer = {
                                transformOrigin = TransformOrigin(0f, 0f)
                                scaleX = 0.5f
                                configure()
                            },
                        ) {
                            Box(drawWide)
                            Panel(InvertBackdropEffect, 0, 0, 360, 100, layer = { clip = true })
                        }
                    }
                }
            } else {
                Block(50, 50, 100, 100, layer = { alpha = fadeAlpha }) {
                    Panel(SwapRedGreenBackdropEffect, 0, 0, 100, 100)
                }
            }
        }
        for (i in compositing.indices) {
            rule.runOnIdle { index = i }
            val pixels = scenes.capture("compositing $i")
            val plus = i == 3
            pixels.assertPixelColor(if (plus) Color.White else Color.Cyan, 35, 100)
            pixels.assertPixelColor(if (plus) Color.White else Color.Cyan, 90, 100)
            pixels.assertPixelColor(Color.Yellow, 155, 100)
        }
        val halfGreenOverRed = Color.Green.copy(alpha = 0.5f).compositeOver(Color.Red)
        rule.runOnIdle { index = compositing.size }
        scenes.capture("alpha 0.5").assertColorNear(halfGreenOverRed, 125, 100)
        rule.runOnIdle { fadeAlpha = 1f }
        scenes.capture("alpha 1").assertPixelColor(Color.Green, 125, 100)
        rule.runOnIdle { fadeAlpha = 0.5f }
        scenes.capture("alpha 0.5 again").assertColorNear(halfGreenOverRed, 125, 100)
    }

    @Test
    fun unclippedOffscreenAncestor_clipsOverflowingContentOutOfBackdrop() {
        scenes.setContent {
            Block(color = Color.Red)
            Block(
                60,
                50,
                80,
                100,
                unbounded = true,
                layer = {
                    clip = false
                    compositingStrategy = CompositingStrategy.Offscreen
                },
            ) {
                Block(-40, 0, 40, 100, color = Color.Blue)
                Block(50, 0, 30, 100, color = Color.Green)
                Panel(BlurEffect(25f, 25f, TileMode.Decal), 0, 0, 80, 100, layer = { clip = true })
            }
        }
        val pixels = scenes.capture("unclipped offscreen overflow")
        pixels.assertColorNear(Color.Red, 64, 100)
        assertThat(pixels[108, 100].green).isGreaterThan(0.2f)
        assertThat(pixels[108, 100].red).isGreaterThan(0.2f)
    }

    @Test
    fun ancestorAndOwnProperties_changedInLayerBlock_updateTheBackdrop() {
        var ancestorTranslationX by mutableFloatStateOf(0f)
        var ancestorShape by mutableStateOf<Shape>(RectangleShape)
        var ownTranslationX by mutableFloatStateOf(0f)
        scenes.setContent {
            Block(modifier = SplitBackground)
            Box(
                Modifier.bounds(50, 50, 100, 100).graphicsLayer {
                    translationX = ancestorTranslationX
                    clipTo(ancestorShape)
                }
            ) {
                Panel(
                    InvertBackdropEffect,
                    0,
                    0,
                    100,
                    100,
                    layer = { translationX = ownTranslationX },
                )
            }
        }
        scenes.capture("initial").assertPixelColor(Color.Cyan, 75, 100)
        rule.runOnIdle { ancestorTranslationX = 60f }
        val ancestorMoved = scenes.capture("ancestor translated")
        ancestorMoved.assertPixelColor(Color.Red, 75, 100)
        ancestorMoved.assertPixelColor(Color.Yellow, 165, 100)

        rule.runOnIdle {
            ancestorTranslationX = 0f
            ancestorShape = RoundedCornerShape(35.dp)
        }
        val ancestorClipped = scenes.capture("ancestor rounded clip")
        ancestorClipped.assertPixelColor(Color.Cyan, 75, 100)
        ancestorClipped.assertPixelColor(Color.Red, 54, 54)
        ancestorClipped.assertPixelColor(Color.Blue, 146, 54)

        rule.runOnIdle {
            ancestorShape = RectangleShape
            ownTranslationX = 60f
        }
        val ownMoved = scenes.capture("own translated")
        ownMoved.assertPixelColor(Color.Red, 75, 100)
        ownMoved.assertPixelColor(Color.Yellow, 145, 100)
    }

    @Test
    fun setOutsets_afterSetRoundRectOutline_keepsClipOutlineAligned() {
        var outset by mutableIntStateOf(0)
        var outlineConfigured = false
        scenes.setContent {
            val panel = rememberGraphicsLayer()
            Block(
                modifier =
                    SplitBackground.drawBehind {
                        panel.topLeft = IntOffset(50, 50)
                        panel.clip = true
                        panel.backdropRenderEffect = InvertBackdropEffect
                        if (!outlineConfigured) {
                            panel.setRoundRectOutline(Offset.Zero, Size(100f, 100f), 30f)
                            outlineConfigured = true
                        }
                        panel.setOutsets(outset, outset, outset, outset)
                        panel.record(IntSize(100, 100)) {}
                        drawLayer(panel)
                    }
            )
        }

        val initial = scenes.capture("without outsets")
        initial.assertPixelColor(Color.Red, 45, 100)
        initial.assertPixelColor(Color.Cyan, 55, 100)
        initial.assertPixelColor(Color.Yellow, 145, 100)
        initial.assertPixelColor(Color.Red, 53, 53)

        rule.runOnIdle { outset = 20 }
        val expanded = scenes.capture("with outsets")
        expanded.assertPixelColor(Color.Red, 45, 100)
        expanded.assertPixelColor(Color.Cyan, 55, 100)
        expanded.assertPixelColor(Color.Yellow, 145, 100)
        expanded.assertPixelColor(Color.Cyan, 75, 55)
        expanded.assertPixelColor(Color.Cyan, 75, 145)
        expanded.assertPixelColor(Color.Red, 53, 53)

        rule.runOnIdle { outset = 0 }
        val reset = scenes.capture("outsets reset")
        reset.assertPixelColor(Color.Red, 45, 100)
        reset.assertPixelColor(Color.Cyan, 55, 100)
        reset.assertPixelColor(Color.Yellow, 145, 100)
        reset.assertPixelColor(Color.Red, 53, 53)
    }

    @Test
    fun backdropRenderEffect_parameterizedGraphicsLayerOverload_updatesAndClears() {
        var effect by mutableStateOf<RenderEffect?>(InvertBackdropEffect)
        scenes.setContent {
            Block(modifier = SplitBackground)
            Box(
                Modifier.bounds(50, 50, 100, 100)
                    .graphicsLayer(clip = true, backdropRenderEffect = effect)
            )
        }

        val inverted = scenes.capture("inverted")
        inverted.assertPixelColor(Color.Cyan, 75, 100)
        inverted.assertPixelColor(Color.Yellow, 125, 100)
        inverted.assertPixelColor(Color.Red, 20, 100)

        rule.runOnIdle { effect = BlurEffect(20f, 20f, TileMode.Clamp) }
        val blurred = scenes.capture("blurred")
        blurred.assertMixedRedBlue(98, 100)
        blurred.assertPixelColor(Color.Red, 20, 100)

        rule.runOnIdle { effect = null }
        val cleared = scenes.capture("cleared")
        cleared.assertSharpSplit(100)
        cleared.assertPixelColor(Color.Red, 75, 100)
        cleared.assertPixelColor(Color.Blue, 125, 100)
    }
}

private val QuadrantBackground: Modifier = Modifier.drawBehind {
    drawRect(Color.Red, size = Size(100f, 100f))
    drawRect(Color.Blue, Offset(100f, 0f), Size(100f, 100f))
    drawRect(Color.Green, Offset(0f, 100f), Size(100f, 100f))
    drawRect(Color.Yellow, Offset(100f, 100f), Size(100f, 100f))
}

private val DiamondShape: Shape = GenericShape { size, _ ->
    moveTo(size.width / 2f, 0f)
    lineTo(size.width, size.height / 2f)
    lineTo(size.width / 2f, size.height)
    lineTo(0f, size.height / 2f)
    close()
}

private fun GraphicsLayerScope.clipTo(clipShape: Shape) {
    clip = true
    shape = clipShape
}

private fun GraphicsLayerScope.shadow(clip: Boolean = false) {
    shadowElevation = 24f
    shape = RectangleShape
    this.clip = clip
}

private fun GraphicsLayerScope.turnAndScale(deg: Float, factor: Float, shape: Shape? = null) {
    rotationZ = deg
    scaleX = factor
    scaleY = factor
    if (shape != null) clipTo(shape)
}

private fun PixelMap.assertInvertedInside(scene: PixelMap) {
    for (y in 58..142 step 24) {
        for (x in 58..142 step 24) assertColorNear(scene[x, y].inverted, x, y)
    }
    assertColorNear(scene[10, 10], 10, 10)
    assertColorNear(scene[190, 190], 190, 190)
}
