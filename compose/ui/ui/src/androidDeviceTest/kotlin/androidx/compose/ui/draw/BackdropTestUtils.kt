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

import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.os.Build
import android.view.Choreographer
import android.view.View
import android.view.ViewTreeObserver
import androidx.annotation.RequiresApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.google.common.truth.Truth.assertWithMessage
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext

internal const val SceneSize = 200

internal val SplitBackground: Modifier = Modifier.drawBehind {
    drawRect(Color.Red, size = Size(100f, size.height))
    drawRect(Color.Blue, topLeft = Offset(100f, 0f), size = Size(100f, size.height))
}

@RequiresApi(Build.VERSION_CODES.S)
private fun matrixEffect(vararg rgb: Float, offset: Float = 0f): RenderEffect {
    val m = FloatArray(20).also { it[18] = 1f }
    for (r in 0..2) {
        for (c in 0..2) m[r * 5 + c] = rgb[r * 3 + c]
        m[r * 5 + 4] = offset
    }
    return android.graphics.RenderEffect.createColorFilterEffect(
            ColorMatrixColorFilter(ColorMatrix(m))
        )
        .asComposeRenderEffect()
}

@RequiresApi(Build.VERSION_CODES.S)
private object ColorMatrixEffects {
    val Identity = matrixEffect(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f)
    val Invert = matrixEffect(-1f, 0f, 0f, 0f, -1f, 0f, 0f, 0f, -1f, offset = 255f)
    val SwapRedGreen = matrixEffect(0f, 1f, 0f, 1f, 0f, 0f, 0f, 0f, 1f)
}

internal val IdentityBackdropEffect: RenderEffect
    @RequiresApi(Build.VERSION_CODES.S) get() = ColorMatrixEffects.Identity

internal val InvertBackdropEffect: RenderEffect
    @RequiresApi(Build.VERSION_CODES.S) get() = ColorMatrixEffects.Invert

internal val SwapRedGreenBackdropEffect: RenderEffect
    @RequiresApi(Build.VERSION_CODES.S) get() = ColorMatrixEffects.SwapRedGreen

internal val Color.inverted: Color
    get() = Color(1f - red, 1f - green, 1f - blue)

/** Hides watched views after [maxDraws] draws without [reset] so redraw loops fail fast. */
internal class RedrawLoopGuard(private val maxDraws: Int = 60) {
    private val lock = Any()
    private val cleanups = HashMap<View, () -> Unit>()
    private val observerRefCounts = HashMap<ViewTreeObserver, Int>()
    private var draws = 0
    private var stopped = false

    private val onDraw = ViewTreeObserver.OnDrawListener {
        val hide =
            synchronized(lock) {
                if (++draws > maxDraws && !stopped) cleanups.keys.toList().also { stopped = true }
                else null
            }
        hide?.forEach { it.visibility = View.GONE }
    }

    fun watch(view: View) {
        var attachedObserver: ViewTreeObserver? = null
        fun detach() {
            val observerToRemove =
                synchronized(lock) {
                    val observer = attachedObserver ?: return
                    attachedObserver = null
                    val remaining = (observerRefCounts[observer] ?: 1) - 1
                    if (remaining <= 0) {
                        observerRefCounts.remove(observer)
                        observer
                    } else {
                        observerRefCounts[observer] = remaining
                        null
                    }
                }
            observerToRemove?.takeIf { it.isAlive }?.removeOnDrawListener(onDraw)
        }
        fun attach() {
            detach()
            val observer = view.viewTreeObserver.takeIf { it.isAlive } ?: return
            val shouldRegister =
                synchronized(lock) {
                    attachedObserver = observer
                    val count = observerRefCounts[observer] ?: 0
                    observerRefCounts[observer] = count + 1
                    count == 0
                }
            if (shouldRegister) observer.addOnDrawListener(onDraw)
        }
        val listener =
            object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) = attach()

                override fun onViewDetachedFromWindow(v: View) = detach()
            }
        val cleanup = {
            detach()
            view.removeOnAttachStateChangeListener(listener)
        }
        if (synchronized(lock) { cleanups.putIfAbsent(view, cleanup) == null }) {
            view.addOnAttachStateChangeListener(listener)
            if (view.isAttachedToWindow) attach()
        }
    }

    fun unwatch(view: View) = synchronized(lock) { cleanups.remove(view) }?.invoke() ?: Unit

    fun reset() = synchronized(lock) { draws = 0 }

    fun assertSettled(step: String) {
        val (wasStopped, count) = synchronized(lock) { stopped to draws }
        assertWithMessage("$step: window drew $count times").that(wasStopped).isFalse()
    }
}

internal class BackdropTestScenes(private val rule: ComposeContentTestRule) {
    private val guard = RedrawLoopGuard()

    fun setContent(content: @Composable () -> Unit) = rule.setContent { Scene(content = content) }

    @Composable
    fun Scene(tag: String = "scene", content: @Composable () -> Unit) {
        val view = LocalView.current
        DisposableEffect(view) {
            guard.watch(view)
            onDispose { guard.unwatch(view) }
        }
        CompositionLocalProvider(LocalDensity provides Density(1f)) {
            Box(Modifier.testTag(tag).size(SceneSize.dp)) { content() }
        }
    }

    @RequiresApi(Build.VERSION_CODES.O)
    fun capture(step: String = "", tag: String = "scene"): PixelMap {
        rule.waitForIdle()
        rule.runOnIdle { guard.assertSettled(step) }
        val pixels = rule.onNodeWithTag(tag).captureToImage().toPixelMap()
        rule.runOnIdle {
            guard.assertSettled(step)
            guard.reset()
        }
        return pixels
    }

    /**
     * Waits for [frames] Choreographer ticks before capturing; use only when a direct GraphicsLayer
     * or View draw mutation settles on a follow-up frame rather than Compose idle.
     */
    @RequiresApi(Build.VERSION_CODES.O)
    fun captureAfterFrames(step: String = "", frames: Int = 2, tag: String = "scene"): PixelMap {
        rule.waitForIdle()
        rule.awaitFrames(frames)
        return capture(step, tag)
    }
}

internal fun ComposeContentTestRule.awaitFrames(count: Int) {
    val done = CountDownLatch(1)
    runOnUiThread {
        var left = count
        val ch = Choreographer.getInstance()
        ch.postFrameCallback(
            object : Choreographer.FrameCallback {
                override fun doFrame(frameTimeNanos: Long) {
                    if (--left > 0) ch.postFrameCallback(this) else done.countDown()
                }
            }
        )
    }
    assertWithMessage("Timed out waiting for $count frames")
        .that(done.await(5, TimeUnit.SECONDS))
        .isTrue()
}

internal fun Modifier.bounds(x: Int, y: Int, w: Int, h: Int): Modifier =
    offset(x.dp, y.dp).size(w.dp, h.dp)

@Composable
internal fun Block(
    modifier: Modifier = Modifier,
    color: Color? = null,
    layer: (GraphicsLayerScope.() -> Unit)? = null,
    unbounded: Boolean = false,
    content: @Composable () -> Unit = {},
) = Block(0, 0, SceneSize, SceneSize, modifier, color, layer, unbounded, content)

/**
 * Applies modifiers in fixed order: bounds -> graphicsLayer -> background -> unbounded -> extra.
 */
@Composable
internal fun Block(
    x: Int,
    y: Int,
    width: Int,
    height: Int,
    modifier: Modifier = Modifier,
    color: Color? = null,
    layer: (GraphicsLayerScope.() -> Unit)? = null,
    unbounded: Boolean = false,
    content: @Composable () -> Unit = {},
) {
    var result = Modifier.bounds(x, y, width, height)
    if (layer != null) result = result.graphicsLayer(layer)
    if (color != null) result = result.background(color)
    if (unbounded) result = result.wrapContentSize(Alignment.TopStart, unbounded = true)
    Box(result.then(modifier)) { content() }
}

@Composable
internal fun Panel(
    effect: RenderEffect?,
    x: Int = 50,
    y: Int = 50,
    width: Int = 100,
    height: Int = 100,
    layer: GraphicsLayerScope.() -> Unit = {},
    content: @Composable () -> Unit = {},
) {
    Box(
        Modifier.bounds(x, y, width, height).graphicsLayer {
            layer()
            backdropRenderEffect = effect
        }
    ) {
        content()
    }
}

internal fun GraphicsLayer.recordBlurPanel(
    topLeft: IntOffset = IntOffset(50, 0),
    size: IntSize = IntSize(100, 100),
) {
    backdropRenderEffect = BlurEffect(8f, 8f, TileMode.Clamp)
    clip = true
    this.topLeft = topLeft
    record(Density(1f), LayoutDirection.Ltr, size) {}
}

internal fun GraphicsLayer.recordScene(block: DrawScope.() -> Unit = {}) {
    record(Density(1f), LayoutDirection.Ltr, IntSize(SceneSize, SceneSize), block)
}

internal fun drawUnparented(
    canvas: Canvas,
    size: Size = Size(SceneSize.toFloat(), SceneSize.toFloat()),
    block: DrawScope.() -> Unit,
) = CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, canvas, size, block)

internal fun GraphicsLayer.snapshotOnMain(): ImageBitmap = runBlocking {
    withContext(Dispatchers.Main) { toImageBitmap() }
}

internal fun PixelMap.assertMixedRedBlue(x: Int, y: Int, what: String = "pixel") {
    val c = this[x, y]
    assertWithMessage("$what at ($x, $y) was $c")
        .that(c.red > 0.2f && c.blue > 0.2f && c.green < 0.1f)
        .isTrue()
}

/** Probes 2px on each side of [SplitBackground]'s x = 100 seam to verify an unblurred split. */
internal fun PixelMap.assertSharpSplit(y: Int, leftX: Int = 98, rightX: Int = 102) {
    assertColorNear(Color.Red, leftX, y, 0.01f)
    assertColorNear(Color.Blue, rightX, y, 0.01f)
}

internal fun PixelMap.assertColorNear(expected: Color, x: Int, y: Int, tolerance: Float = 0.05f) {
    val c = this[x, y]
    assertWithMessage("pixel at ($x, $y) should be $expected within $tolerance, was $c")
        .that(
            abs(c.red - expected.red) <= tolerance &&
                abs(c.green - expected.green) <= tolerance &&
                abs(c.blue - expected.blue) <= tolerance
        )
        .isTrue()
}
