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

package androidx.wear.compose.material3.onehandedgesture

import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Canvas as AndroidCanvas
import android.graphics.drawable.Animatable2
import android.graphics.drawable.AnimatedVectorDrawable
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.asAndroidColorFilter
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.DpSize
import androidx.wear.compose.material3.internal.LocalWristOrientation
import androidx.wear.compose.material3.internal.isLeftWrist
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Resolves a system/OEM-provided `<animated-vector>` from [hintDrawable]'s resources package as a
 * platform [AnimatedVectorDrawable], returning `null` if the package cannot be loaded or the
 * drawable cannot be inflated and initialized.
 */
@Composable
internal fun rememberAvdOrNull(hintDrawable: GestureHintDrawable): AnimatedVectorDrawable? {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current

    val wearResourcesContext =
        remember(context, configuration, hintDrawable.resourcesPackageName) {
            createPackageContextOrNull(context, hintDrawable.resourcesPackageName)
        } ?: return null

    return remember(wearResourcesContext, hintDrawable.drawableResId) {
        createAnimatedVectorDrawableOrNull(wearResourcesContext, hintDrawable.drawableResId)
    }
}

@Composable
internal fun AvdIndicatorBox(
    drawable: AnimatedVectorDrawable,
    active: Boolean,
    size: DpSize,
    tint: Color,
    modifier: Modifier = Modifier,
    scaleX: () -> Float = { 1.0f },
    scaleY: () -> Float = { 1.0f },
    onAnimationEnd: () -> Unit = {},
) {
    val onAnimationEndState by rememberUpdatedState(onAnimationEnd)
    var renderedDrawable by remember(drawable) { mutableStateOf(cloneAtStartFrame(drawable)) }
    var drawFrame by remember(drawable) { mutableIntStateOf(0) }

    LaunchedEffect(drawable, active) {
        if (active) {
            val playing = cloneAtStartFrame(drawable)
            var finished = false
            var frameTickerJob: Job? = null
            val animationCallback =
                object : Animatable2.AnimationCallback() {
                    override fun onAnimationEnd(d: Drawable?) {
                        finished = true
                        frameTickerJob?.cancel()
                        drawFrame++
                        onAnimationEndState()
                    }
                }
            runOnMainThread {
                if (isActive) {
                    playing.registerAnimationCallback(animationCallback)
                    // Switch the clone from RenderThread to UI-thread animation before its first
                    // hardware draw so it animates inside a Compose Canvas without AndroidView
                    // (Compose's graphicsLayer RenderNode is not attached to a View). Bounds are
                    // empty (0, 0, 0, 0), so VectorDrawable.draw() returns immediately without
                    // rasterizing anything.
                    playing.setBounds(0, 0, 0, 0)
                    playing.start()
                    playing.draw(emptySoftwareCanvas())
                    renderedDrawable = playing
                    drawFrame++
                }
            }
            try {
                if (!finished) {
                    frameTickerJob = launch {
                        while (true) {
                            withFrameNanos { drawFrame++ }
                        }
                    }
                }
                awaitCancellation()
            } finally {
                frameTickerJob?.cancel()
                runOnMainThread {
                    playing.unregisterAnimationCallback(animationCallback)
                    playing.stop()
                }
                // Replace with a pristine frame-0 clone rather than calling reset(), since
                // AnimatedVectorDrawable.reset() snaps to the end frame when
                // animator_duration_scale == 0.
                renderedDrawable = cloneAtStartFrame(drawable)
                drawFrame++
            }
        }
    }

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        val wristOrientation = LocalWristOrientation.current
        val androidColorFilter = remember(tint) { ColorFilter.tint(tint).asAndroidColorFilter() }

        Canvas(
            modifier =
                Modifier.size(size).graphicsLayer {
                    // Mirror the indicator only when worn on the right wrist
                    this.scaleX = if (wristOrientation.isLeftWrist()) scaleX() else -scaleX()
                    this.scaleY = scaleY()
                }
        ) {
            // Read drawFrame so each animation tick invalidates only the draw phase.
            drawFrame.let {}
            val currentDrawable = renderedDrawable
            val canvasWidth = this.size.width
            val canvasHeight = this.size.height
            val intrinsicWidth = currentDrawable.intrinsicWidth.toFloat()
            val intrinsicHeight = currentDrawable.intrinsicHeight.toFloat()
            val scale = min(canvasWidth / intrinsicWidth, canvasHeight / intrinsicHeight)
            val drawWidth = (intrinsicWidth * scale).roundToInt()
            val drawHeight = (intrinsicHeight * scale).roundToInt()
            val left = ((canvasWidth - drawWidth) / 2f).roundToInt()
            val top = ((canvasHeight - drawHeight) / 2f).roundToInt()
            currentDrawable.setBounds(left, top, left + drawWidth, top + drawHeight)
            if (currentDrawable.colorFilter != androidColorFilter) {
                currentDrawable.colorFilter = androidColorFilter
            }
            drawIntoCanvas { canvas -> currentDrawable.draw(canvas.nativeCanvas) }
        }
    }
}

private var emptySoftwareCanvas: AndroidCanvas? = null

private fun emptySoftwareCanvas(): AndroidCanvas =
    emptySoftwareCanvas ?: AndroidCanvas().also { emptySoftwareCanvas = it }

@Volatile private var mainHandler: Handler? = null

private fun mainHandler(): Handler =
    mainHandler ?: Handler(Looper.getMainLooper()).also { mainHandler = it }

private inline fun runOnMainThread(crossinline action: () -> Unit) {
    if (Looper.myLooper() == Looper.getMainLooper()) {
        action()
    } else {
        mainHandler().post { action() }
    }
}

private const val TAG = "OneHandedGesture"

private fun createPackageContextOrNull(context: Context, packageName: String): Context? {
    return try {
        context.createPackageContext(packageName, 0)
    } catch (e: PackageManager.NameNotFoundException) {
        Log.w(TAG, "Failed to load gesture hint resources package: $packageName", e)
        null
    } catch (e: SecurityException) {
        Log.w(TAG, "Failed to load gesture hint resources package: $packageName", e)
        null
    }
}

private fun createAnimatedVectorDrawableOrNull(
    context: Context,
    @DrawableRes drawableResId: Int,
): AnimatedVectorDrawable? {
    return try {
        val drawable = context.resources.getDrawable(drawableResId, context.theme)
        if (drawable !is AnimatedVectorDrawable) {
            Log.w(
                TAG,
                "Failed to load gesture hint AVD (package=${context.packageName}, " +
                    "resId=$drawableResId): expected AnimatedVectorDrawable, got " +
                    "${drawable?.javaClass?.simpleName}",
            )
            return null
        }
        val template = drawable.mutate() as? AnimatedVectorDrawable
        if (template == null) {
            Log.w(
                TAG,
                "Failed to mutate gesture hint AVD (package=${context.packageName}, " +
                    "resId=$drawableResId)",
            )
            return null
        }
        if (template.intrinsicWidth <= 0 || template.intrinsicHeight <= 0) {
            Log.w(
                TAG,
                "Failed to load gesture hint AVD (package=${context.packageName}, " +
                    "resId=$drawableResId): non-positive intrinsic bounds " +
                    "(${template.intrinsicWidth}x${template.intrinsicHeight})",
            )
            return null
        }
        // Mirroring is controlled manually via LocalWristOrientation, not LocalLayoutDirection.
        template.isAutoMirrored = false
        // Validate both the RenderThread and UI-thread AnimatorSet initialization on a throwaway
        // clone so malformed AVDs fail here while keeping the template untouched at frame 0.
        val validationProbe = template.constantState?.newDrawable() as? AnimatedVectorDrawable
        if (validationProbe == null) {
            Log.w(
                TAG,
                "Failed to clone gesture hint AVD (package=${context.packageName}, " +
                    "resId=$drawableResId): constantState did not produce an AnimatedVectorDrawable",
            )
            return null
        }
        validationProbe.setBounds(0, 0, 0, 0)
        validationProbe.reset()
        validationProbe.draw(emptySoftwareCanvas())
        validationProbe.stop()
        template
    } catch (t: Throwable) {
        Log.w(
            TAG,
            "Failed to load or initialize gesture hint AVD " +
                "(package=${context.packageName}, resId=$drawableResId)",
            t,
        )
        null
    }
}

private fun cloneAtStartFrame(template: AnimatedVectorDrawable): AnimatedVectorDrawable {
    val clone = template.constantState?.newDrawable() as? AnimatedVectorDrawable ?: template
    clone.isAutoMirrored = false
    return clone
}
