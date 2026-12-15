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
import androidx.compose.remote.creation.compose.layout.RemoteBox
import androidx.compose.remote.creation.compose.modifier.RemoteModifier
import androidx.compose.remote.creation.compose.modifier.background
import androidx.compose.remote.creation.compose.modifier.fillMaxSize
import androidx.compose.remote.creation.compose.state.rc
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.glance.wear.GlanceWearWidget
import androidx.glance.wear.WearWidgetData
import androidx.glance.wear.WearWidgetDocument
import androidx.glance.wear.core.ContainerInfo
import androidx.glance.wear.core.RendererVersion
import androidx.glance.wear.core.WearWidgetParams
import androidx.glance.wear.core.WidgetInstanceId
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Config.TARGET_SDK])
class GlanceWearWidgetScreenshotTestTest {

    @Test
    fun captureToImage_withGlanceWearWidget_rendersFullContainerAndColors() =
        runGlanceWearWidgetScreenshotTest {
            val widget =
                object : GlanceWearWidget() {
                    override suspend fun provideWidgetData(
                        context: Context,
                        params: WearWidgetParams,
                    ): WearWidgetData =
                        WearWidgetDocument(
                            background = {
                                RemoteBox(
                                    modifier =
                                        RemoteModifier.fillMaxSize().background(Color.Blue.rc)
                                )
                            }
                        ) {
                            RemoteBox(
                                modifier = RemoteModifier.fillMaxSize().background(Color.Red.rc)
                            )
                        }
                }
            val params =
                WearWidgetParams(
                    instanceId = WidgetInstanceId("test", 1),
                    containerType = ContainerInfo.CONTAINER_TYPE_LARGE,
                    widthDp = 160f,
                    heightDp = 80f,
                    horizontalPaddingDp = 10f,
                    verticalPaddingDp = 10f,
                    cornerRadiusDp = 24f,
                    rendererVersion = RendererVersion.MAX_RENDERER_VERSION,
                )

            val bitmap = captureToImage(widget = widget, params = params).asAndroidBitmap()

            assertThat(bitmap.width).isEqualTo(180)
            assertThat(bitmap.height).isEqualTo(100)
            // Corner pixel outside the 24dp rounded container clip shows the black outer backdrop.
            assertThat(bitmap.getPixel(0, 0)).isEqualTo(Color.Black.toArgb())
            // Padding band inside the container shows widget background (Blue).
            assertThat(bitmap.getPixel(4, 50)).isEqualTo(Color.Blue.toArgb())
            // Center content area shows widget content (Red).
            assertThat(bitmap.getPixel(90, 50)).isEqualTo(Color.Red.toArgb())
        }

    @Test
    fun captureToImage_withWearWidgetDocument_rendersAndCaptures() =
        runGlanceWearWidgetScreenshotTest {
            val document =
                WearWidgetDocument(
                    background = {
                        RemoteBox(modifier = RemoteModifier.fillMaxSize().background(Color.Cyan.rc))
                    }
                ) {
                    RemoteBox(modifier = RemoteModifier.fillMaxSize().background(Color.Magenta.rc))
                }
            val params =
                WearWidgetParams(
                    instanceId = WidgetInstanceId("test", 1),
                    containerType = ContainerInfo.CONTAINER_TYPE_LARGE,
                    widthDp = 160f,
                    heightDp = 80f,
                    horizontalPaddingDp = 10f,
                    verticalPaddingDp = 10f,
                    cornerRadiusDp = 24f,
                    rendererVersion = RendererVersion.MAX_RENDERER_VERSION,
                )

            val bitmap = captureToImage(document = document, params = params).asAndroidBitmap()

            assertThat(bitmap.width).isEqualTo(180)
            assertThat(bitmap.height).isEqualTo(100)
            assertThat(bitmap.getPixel(0, 0)).isEqualTo(Color.Black.toArgb())
            assertThat(bitmap.getPixel(90, 50)).isEqualTo(Color.Magenta.toArgb())
        }

    @Test
    fun captureToImage_withUseBaselineHostVersionTrue_usesSafeFallbackRendererVersion() =
        runGlanceWearWidgetScreenshotTest {
            var receivedRendererVersion: RendererVersion? = null
            val widget =
                object : GlanceWearWidget() {
                    override suspend fun provideWidgetData(
                        context: Context,
                        params: WearWidgetParams,
                    ): WearWidgetData {
                        receivedRendererVersion = params.rendererVersion
                        return WearWidgetDocument {
                            RemoteBox(
                                modifier = RemoteModifier.fillMaxSize().background(Color.Green.rc)
                            )
                        }
                    }
                }
            val params =
                WearWidgetParams(
                    instanceId = WidgetInstanceId("test", 1),
                    containerType = ContainerInfo.CONTAINER_TYPE_LARGE,
                    widthDp = 160f,
                    heightDp = 80f,
                    horizontalPaddingDp = 10f,
                    verticalPaddingDp = 10f,
                    cornerRadiusDp = 24f,
                    rendererVersion = RendererVersion.MAX_RENDERER_VERSION,
                )

            val bitmap =
                captureToImage(widget = widget, params = params, useBaselineHostVersion = true)
                    .asAndroidBitmap()

            assertThat(receivedRendererVersion).isEqualTo(RendererVersion.SAFE_FALLBACK_VERSION)
            assertThat(bitmap.getPixel(90, 50)).isEqualTo(Color.Green.toArgb())
        }

    @Test
    fun captureToImage_withUseBaselineHostVersionFalse_usesMaxRendererVersion() =
        runGlanceWearWidgetScreenshotTest {
            var receivedRendererVersion: RendererVersion? = null
            val widget =
                object : GlanceWearWidget() {
                    override suspend fun provideWidgetData(
                        context: Context,
                        params: WearWidgetParams,
                    ): WearWidgetData {
                        receivedRendererVersion = params.rendererVersion
                        return WearWidgetDocument {
                            RemoteBox(
                                modifier = RemoteModifier.fillMaxSize().background(Color.Blue.rc)
                            )
                        }
                    }
                }
            val params =
                WearWidgetParams(
                    instanceId = WidgetInstanceId("test", 1),
                    containerType = ContainerInfo.CONTAINER_TYPE_LARGE,
                    widthDp = 160f,
                    heightDp = 80f,
                    horizontalPaddingDp = 10f,
                    verticalPaddingDp = 10f,
                    cornerRadiusDp = 24f,
                    rendererVersion = RendererVersion.SAFE_FALLBACK_VERSION,
                )

            val bitmap =
                captureToImage(widget = widget, params = params, useBaselineHostVersion = false)
                    .asAndroidBitmap()

            assertThat(receivedRendererVersion).isEqualTo(RendererVersion.MAX_RENDERER_VERSION)
            assertThat(bitmap.getPixel(90, 50)).isEqualTo(Color.Blue.toArgb())
        }

    @Test
    fun captureToImage_calledTwiceInSameBlock_throwsIllegalStateException() =
        runGlanceWearWidgetScreenshotTest {
            val document = WearWidgetDocument {
                RemoteBox(modifier = RemoteModifier.fillMaxSize().background(Color.Cyan.rc))
            }
            val params =
                WearWidgetParams(
                    instanceId = WidgetInstanceId("test", 1),
                    containerType = ContainerInfo.CONTAINER_TYPE_LARGE,
                    widthDp = 160f,
                    heightDp = 80f,
                    horizontalPaddingDp = 10f,
                    verticalPaddingDp = 10f,
                    cornerRadiusDp = 24f,
                    rendererVersion = RendererVersion.MAX_RENDERER_VERSION,
                )

            captureToImage(document = document, params = params)

            try {
                captureToImage(document = document, params = params)
                fail("Expected IllegalStateException when calling captureToImage twice")
            } catch (e: IllegalStateException) {
                assertThat(e).hasMessageThat().contains("captureToImage")
            }
        }

    @Test
    fun captureToImage_withSuspendingProvideWidgetData_rendersWithoutDeadlock() =
        runGlanceWearWidgetScreenshotTest {
            val widget =
                object : GlanceWearWidget() {
                    override suspend fun provideWidgetData(
                        context: Context,
                        params: WearWidgetParams,
                    ): WearWidgetData {
                        yield()
                        val color = withContext(Dispatchers.IO) { Color.Green }
                        return WearWidgetDocument {
                            RemoteBox(modifier = RemoteModifier.fillMaxSize().background(color.rc))
                        }
                    }
                }
            val params =
                WearWidgetParams(
                    instanceId = WidgetInstanceId("test", 1),
                    containerType = ContainerInfo.CONTAINER_TYPE_LARGE,
                    widthDp = 160f,
                    heightDp = 80f,
                    horizontalPaddingDp = 10f,
                    verticalPaddingDp = 10f,
                    cornerRadiusDp = 24f,
                    rendererVersion = RendererVersion.MAX_RENDERER_VERSION,
                )

            val bitmap = captureToImage(widget = widget, params = params).asAndroidBitmap()

            assertThat(bitmap.getPixel(90, 50)).isEqualTo(Color.Green.toArgb())
        }
}
