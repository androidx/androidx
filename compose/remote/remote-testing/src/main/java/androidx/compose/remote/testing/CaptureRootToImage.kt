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

package androidx.compose.remote.testing

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Build
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onRoot
import kotlin.math.roundToInt

internal fun ComposeContentTestRule.captureRootNodeToImage(): ImageBitmap {
    if (shouldUseRobolectricFallback()) {
        return captureRootToImageOnRobolectric(
            semanticsProvider = this,
            runOnUiThread = ::runOnUiThread,
        )
    }
    return onRoot().captureToImage()
}

internal fun ComposeUiTest.captureRootNodeToImage(): ImageBitmap {
    if (shouldUseRobolectricFallback()) {
        return captureRootToImageOnRobolectric(
            semanticsProvider = this,
            runOnUiThread = ::runOnUiThread,
        )
    }
    return onRoot().captureToImage()
}

private fun shouldUseRobolectricFallback(): Boolean =
    Build.FINGERPRINT.equals("robolectric", ignoreCase = true) && Build.VERSION.SDK_INT >= 37

// TODO(b/537613850): Remove this fallback once SemanticsNodeInteraction.captureToImage (which
// delegates to Window PixelCopy) works on Robolectric at SDK 37+. On SDK <= 36 (with ui-test
// 1.12.0+), onRoot().captureToImage() succeeds via ShadowPixelCopy with hardware-accelerated
// rendering. Until b/537613850 is fixed, SDK 37+ draws the hosting window's root view onto a
// software Canvas cropped to the root semantics node bounds (adapted from
// ScreenshotUtil.captureToImage). Note: because Canvas(bitmap) is not hardware-accelerated,
// RemoteModifier.graphicsLayer / RenderNode subtrees are skipped by AndroidPaintContext on
// Robolectric SDK 37+, and only a single semantics root is captured.
@SuppressLint("VisibleForTests")
private fun captureRootToImageOnRobolectric(
    semanticsProvider: SemanticsNodeInteractionsProvider,
    runOnUiThread: (() -> ImageBitmap) -> ImageBitmap,
): ImageBitmap {
    val rootNode = semanticsProvider.onRoot().fetchSemanticsNode()
    return runOnUiThread {
        val bounds = rootNode.boundsInWindow
        val width = bounds.width.roundToInt()
        val height = bounds.height.roundToInt()
        check(width > 0 && height > 0) {
            "Cannot capture root node with non-positive bounds: ${width}x$height"
        }
        val rootView =
            checkNotNull((rootNode.root as? ViewRootForTest)?.view?.rootView) {
                "Cannot capture root node on Robolectric without a backing Android View."
            }
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.translate(-bounds.left, -bounds.top)
        rootView.draw(canvas)
        bitmap.asImageBitmap()
    }
}
