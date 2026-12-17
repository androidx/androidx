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

package androidx.glance.wear.testing

import android.content.Context
import android.os.Looper
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.remote.testing.RemoteDocumentComposeUiTest
import androidx.compose.remote.testing.captureRootToImage
import androidx.compose.remote.testing.runRemoteDocumentComposeUiTest
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.wear.GlanceWearProfiles
import androidx.glance.wear.GlanceWearWidget
import androidx.glance.wear.WearWidgetData
import androidx.glance.wear.WearWidgetDocument
import androidx.glance.wear.core.RendererVersion
import androidx.glance.wear.core.WearWidgetParams
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Provides a screenshot testing utility for [GlanceWearWidget] and [WearWidgetDocument].
 *
 * Widgets are rendered using the layout described by [WearWidgetParams], targeting either the
 * baseline (safe fallback) host renderer version or the latest host renderer version. The
 * rectangular screenshot fills any area outside the widget's rounded container shape with
 * [Color.Black].
 *
 * [captureToImage] may only be called once per [runGlanceWearWidgetScreenshotTest] block because
 * the underlying Compose UI test host only allows setting content once per test; calling it again
 * throws [IllegalStateException]. Use separate [runGlanceWearWidgetScreenshotTest] blocks to take
 * multiple screenshots.
 *
 * For example:
 * ```
 * @Test
 * fun myWidgetScreenshot() = runGlanceWearWidgetScreenshotTest {
 *     val screenshot = captureToImage(widget = MyWearWidget(), params = widgetParams)
 *     // Assert screenshot against a golden image.
 * }
 * ```
 */
public class GlanceWearWidgetScreenshotTest
internal constructor(private val remoteDocComposeTest: RemoteDocumentComposeUiTest) {

    private var hasCaptured: Boolean = false

    /**
     * Renders [widget] in a Remote Compose player and captures it into an [ImageBitmap].
     *
     * Can only be called once per [runGlanceWearWidgetScreenshotTest] block.
     *
     * @param widget [GlanceWearWidget] instance to render and capture
     * @param params [WearWidgetParams] defining dimensions, padding, corner radius, and host
     *   capabilities
     * @param useBaselineHostVersion whether to render using a baseline host version (a
     *   foundational, definitively supported version representing older hosts) to test widget
     *   compatibility against older versions of the Wear OS host. If `false`, renders using the
     *   latest host version. Defaults to `false`.
     * @return rendered widget screenshot as an [ImageBitmap]
     * @throws IllegalStateException if `captureToImage` has already been called in this
     *   [runGlanceWearWidgetScreenshotTest] block
     */
    public suspend fun captureToImage(
        widget: GlanceWearWidget,
        params: WearWidgetParams,
        useBaselineHostVersion: Boolean = false,
    ): ImageBitmap {
        check(!hasCaptured) {
            "captureToImage can only be called once per runGlanceWearWidgetScreenshotTest block."
        }
        val captureContext = ApplicationProvider.getApplicationContext<Context>()
        val activeRendererVersion =
            if (useBaselineHostVersion) {
                RendererVersion.SAFE_FALLBACK_VERSION
            } else {
                RendererVersion.MAX_RENDERER_VERSION
            }
        val updatedParams = params.copy(rendererVersion = activeRendererVersion)
        // Stay on the caller's dispatcher when already on the main looper thread (e.g. Robolectric
        // runTest, where switching to Dispatchers.Main.immediate would deadlock if
        // provideWidgetData suspends because the main looper is not pumped while runTest waits).
        val rawContent =
            if (Looper.myLooper() == Looper.getMainLooper()) {
                widget.provideWidgetDataAsRawContent(captureContext, updatedParams)
            } else {
                withContext(Dispatchers.Main.immediate) {
                    widget.provideWidgetDataAsRawContent(captureContext, updatedParams)
                }
            }
        return renderAndCapture(rcDocument = rawContent.rcDocument, params = updatedParams)
    }

    /**
     * Renders the widget represented by [document] in a Remote Compose player and captures it into
     * an [ImageBitmap].
     *
     * Can only be called once per [runGlanceWearWidgetScreenshotTest] block.
     *
     * @param document [WearWidgetDocument] representing the widget to render and capture
     * @param params [WearWidgetParams] defining dimensions, padding, corner radius, and host
     *   capabilities
     * @param useBaselineHostVersion whether to render using a baseline host version (a
     *   foundational, definitively supported version representing older hosts) to test widget
     *   compatibility against older versions of the Wear OS host. If `false`, renders using the
     *   latest host version. Defaults to `false`.
     * @return rendered widget screenshot as an [ImageBitmap]
     * @throws IllegalStateException if `captureToImage` has already been called in this
     *   [runGlanceWearWidgetScreenshotTest] block
     */
    public suspend fun captureToImage(
        document: WearWidgetDocument,
        params: WearWidgetParams,
        useBaselineHostVersion: Boolean = false,
    ): ImageBitmap =
        captureToImage(
            widget =
                object : GlanceWearWidget() {
                    override suspend fun provideWidgetData(
                        context: Context,
                        params: WearWidgetParams,
                    ): WearWidgetData = document
                },
            params = params,
            useBaselineHostVersion = useBaselineHostVersion,
        )

    private fun renderAndCapture(rcDocument: ByteArray, params: WearWidgetParams): ImageBitmap {
        val containerSize =
            DpSize(
                width = (params.widthDp + 2f * params.horizontalPaddingDp).dp,
                height = (params.heightDp + 2f * params.verticalPaddingDp).dp,
            )
        val profile = GlanceWearProfiles.createWearWidgetsProfile(params)

        hasCaptured = true
        remoteDocComposeTest.setUpPlayer(
            profile = profile,
            decorator = { content ->
                Box(modifier = Modifier.size(containerSize).background(Color.Black)) { content() }
            },
        )
        remoteDocComposeTest.setContent(document = rcDocument)
        return remoteDocComposeTest.captureRootToImage()
    }
}

/**
 * Runs a Glance Wear widget screenshot test inside a [GlanceWearWidgetScreenshotTest] scope.
 *
 * @param block suspendable test body executed with a [GlanceWearWidgetScreenshotTest] receiver
 */
public fun runGlanceWearWidgetScreenshotTest(
    block: suspend GlanceWearWidgetScreenshotTest.() -> Unit
) {
    runRemoteDocumentComposeUiTest { GlanceWearWidgetScreenshotTest(this).block() }
}
