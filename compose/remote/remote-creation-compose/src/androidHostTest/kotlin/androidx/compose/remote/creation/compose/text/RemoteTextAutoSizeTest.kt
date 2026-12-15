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

package androidx.compose.remote.creation.compose.text

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.remote.core.CoreDocument
import androidx.compose.remote.core.operations.Theme
import androidx.compose.remote.core.operations.layout.managers.CoreText
import androidx.compose.remote.creation.compose.capture.LocalRemoteDensity
import androidx.compose.remote.creation.compose.capture.RemoteCreationDisplayInfo
import androidx.compose.remote.creation.compose.capture.RemoteDensity
import androidx.compose.remote.creation.compose.layout.RemoteComposable
import androidx.compose.remote.creation.compose.layout.RemoteText
import androidx.compose.remote.creation.compose.modifier.RemoteModifier
import androidx.compose.remote.creation.compose.modifier.size
import androidx.compose.remote.creation.compose.state.RemoteFloat
import androidx.compose.remote.creation.compose.state.rdp
import androidx.compose.remote.creation.compose.state.rf
import androidx.compose.remote.creation.compose.state.rs
import androidx.compose.remote.creation.compose.state.rsp
import androidx.compose.remote.player.core.platform.AndroidRemoteContext
import androidx.compose.remote.testing.RemoteCaptureTestRule
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import kotlin.test.assertFailsWith
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Config.TARGET_SDK])
class RemoteTextAutoSizeTest {
    @get:Rule val captureRule = RemoteCaptureTestRule()

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun remoteTextAutoSize_validatesBoundsAndEquality() {
        assertFailsWith<IllegalArgumentException> {
            RemoteTextAutoSize.Bounded(minFontSize = 0.rsp)
        }
        assertFailsWith<IllegalArgumentException> {
            RemoteTextAutoSize.Bounded(minFontSize = (-1).rsp)
        }
        assertFailsWith<IllegalArgumentException> {
            RemoteTextAutoSize.Bounded(minFontSize = Float.POSITIVE_INFINITY.rsp)
        }
        assertFailsWith<IllegalArgumentException> {
            RemoteTextAutoSize.Bounded(minFontSize = Float.NEGATIVE_INFINITY.rsp)
        }
        assertFailsWith<IllegalArgumentException> {
            RemoteTextAutoSize.Bounded(maxFontSize = 0.rsp)
        }
        assertFailsWith<IllegalArgumentException> {
            RemoteTextAutoSize.Bounded(maxFontSize = (-1).rsp)
        }
        assertFailsWith<IllegalArgumentException> {
            RemoteTextAutoSize.Bounded(maxFontSize = Float.POSITIVE_INFINITY.rsp)
        }
        assertFailsWith<IllegalArgumentException> {
            RemoteTextAutoSize.Bounded(minFontSize = 20.rsp, maxFontSize = 12.rsp)
        }
        // Single-sided bounds are validated against the explicit sp defaults (12.rsp / 112.rsp).
        assertFailsWith<IllegalArgumentException> {
            RemoteTextAutoSize.Bounded(maxFontSize = 10.rsp)
        }
        assertFailsWith<IllegalArgumentException> {
            RemoteTextAutoSize.Bounded(minFontSize = 200.rsp)
        }

        val a = RemoteTextAutoSize.Bounded(minFontSize = 12.rsp, maxFontSize = 40.rsp)
        val b = RemoteTextAutoSize.Bounded(minFontSize = 12.rsp, maxFontSize = 40.rsp)
        val c = RemoteTextAutoSize.Bounded(minFontSize = 14.rsp, maxFontSize = 40.rsp)
        assertThat(a).isEqualTo(b)
        assertThat(a.hashCode()).isEqualTo(b.hashCode())
        assertThat(a).isNotEqualTo(c)
        assertThat(a.toString()).contains("RemoteTextAutoSize.Bounded")
    }

    @Test
    fun remoteText_defaultAutoSize_disabledWithUnsetBounds() = runTest {
        val coreText = captureCoreText { RemoteText("Hello".rs) }

        assertThat(coreText.autosize).isFalse()
        assertThat(coreText.minFontSize).isEqualTo(-1f)
        assertThat(coreText.maxFontSize).isEqualTo(-1f)
    }

    @Test
    fun remoteText_defaultBounds_enablesAutosizeWithDefaultSpBounds() = runTest {
        val fixedDensity = RemoteDensity(density = 2f.rf, fontScale = 1f.rf)
        val coreText = captureCoreText {
            CompositionLocalProvider(LocalRemoteDensity provides fixedDensity) {
                RemoteText("Hello".rs, autoSize = RemoteTextAutoSize.Bounded())
            }
        }

        assertThat(coreText.autosize).isTrue()
        assertThat(coreText.minFontSize).isEqualTo(24f)
        assertThat(coreText.maxFontSize).isEqualTo(224f)
    }

    @Test
    fun remoteText_withFixedDensity_writesConstantPixelBounds() = runTest {
        val fixedDensity = RemoteDensity(density = 2f.rf, fontScale = 1f.rf)
        val coreText = captureCoreText {
            CompositionLocalProvider(LocalRemoteDensity provides fixedDensity) {
                RemoteText(
                    text = "Hello".rs,
                    autoSize =
                        RemoteTextAutoSize.Bounded(minFontSize = 12.rsp, maxFontSize = 40.rsp),
                )
            }
        }

        assertThat(coreText.autosize).isTrue()
        assertThat(coreText.minFontSize).isEqualTo(24f)
        assertThat(coreText.maxFontSize).isEqualTo(80f)
    }

    @Test
    fun remoteText_withMixedDensity_preservesConstantDensityAndFallsBackFontScale() = runTest {
        val displayInfo =
            RemoteCreationDisplayInfo(width = 300, height = 200, densityDpi = 160, fontScale = 1f)
        val mixedDensity = RemoteDensity(density = 2f.rf, fontScale = RemoteDensity.Host.fontScale)
        val coreText =
            captureCoreText(displayInfo) {
                CompositionLocalProvider(LocalRemoteDensity provides mixedDensity) {
                    RemoteText(
                        text = "Hello".rs,
                        autoSize =
                            RemoteTextAutoSize.Bounded(minFontSize = 12.rsp, maxFontSize = 40.rsp),
                    )
                }
            }

        assertThat(coreText.autosize).isTrue()
        assertThat(coreText.minFontSize).isEqualTo(24f)
        assertThat(coreText.maxFontSize).isEqualTo(80f)
    }

    @Test
    fun remoteText_withHostDensity_fallsBackToCreationDisplayMetrics() = runTest {
        val displayInfo =
            RemoteCreationDisplayInfo(width = 300, height = 200, densityDpi = 320, fontScale = 1f)
        val coreText =
            captureCoreText(displayInfo) {
                CompositionLocalProvider(LocalRemoteDensity provides RemoteDensity.Host) {
                    RemoteText(
                        text = "Hello".rs,
                        autoSize =
                            RemoteTextAutoSize.Bounded(minFontSize = 12.rsp, maxFontSize = 40.rsp),
                    )
                }
            }

        assertThat(coreText.autosize).isTrue()
        assertThat(coreText.minFontSize).isEqualTo(24f)
        assertThat(coreText.maxFontSize).isEqualTo(80f)
    }

    @Test
    fun remoteText_withDynamicTextUnitBound_throwsIllegalArgumentException() = runTest {
        val dynamicMin = RemoteFloat.createNamedRemoteFloat("minFontSize", 12f).rsp
        assertFailsWith<IllegalArgumentException> {
            captureCoreText {
                RemoteText(
                    text = "Hello".rs,
                    autoSize = RemoteTextAutoSize.Bounded(minFontSize = dynamicMin),
                )
            }
        }
    }

    @Test
    fun remoteText_withExcessiveResolvedPixelBound_throwsIllegalArgumentException() = runTest {
        val fixedDensity = RemoteDensity(density = 2f.rf, fontScale = 1f.rf)
        assertFailsWith<IllegalArgumentException> {
            captureCoreText {
                CompositionLocalProvider(LocalRemoteDensity provides fixedDensity) {
                    RemoteText(
                        text = "Hello".rs,
                        autoSize =
                            RemoteTextAutoSize.Bounded(
                                minFontSize = 12.rsp,
                                maxFontSize = 2500.rsp, // 5000px > 4000px cap
                            ),
                    )
                }
            }
        }
    }

    @Test
    fun remoteText_autoSize_measuresInPlayerWithHostDensity() = runTest {
        val smallDoc =
            captureAndPaint(RemoteTextAutoSize.Bounded(minFontSize = 12.rsp, maxFontSize = 16.rsp))
        val largeDoc =
            captureAndPaint(RemoteTextAutoSize.Bounded(minFontSize = 40.rsp, maxFontSize = 60.rsp))

        val smallText = smallDoc.rootLayoutComponent!!.list.filterIsInstance<CoreText>().single()
        val largeText = largeDoc.rootLayoutComponent!!.list.filterIsInstance<CoreText>().single()

        assertThat(smallText.minIntrinsicHeight(AndroidRemoteContext())).isGreaterThan(0f)
        assertThat(largeText.minIntrinsicHeight(AndroidRemoteContext()))
            .isGreaterThan(smallText.minIntrinsicHeight(AndroidRemoteContext()))
    }

    private suspend fun captureAndPaint(autoSize: RemoteTextAutoSize): CoreDocument {
        val displayInfo = RemoteCreationDisplayInfo(width = 300, height = 200, densityDpi = 160)
        val document =
            captureRule.captureDocument(context = context, creationDisplayInfo = displayInfo) {
                CompositionLocalProvider(LocalRemoteDensity provides RemoteDensity.Host) {
                    RemoteText(
                        text = "Hello".rs,
                        autoSize = autoSize,
                        modifier = RemoteModifier.size(300.rdp, 200.rdp),
                    )
                }
            }
        val remoteContext =
            AndroidRemoteContext().apply {
                density = 1f
                useCanvas(Canvas(Bitmap.createBitmap(300, 200, Bitmap.Config.ARGB_8888)))
            }
        document.initializeContext(remoteContext)
        document.paint(remoteContext, Theme.UNSPECIFIED)
        return document
    }

    private suspend fun captureCoreText(
        creationDisplayInfo: RemoteCreationDisplayInfo = RemoteCreationDisplayInfo(context),
        content: @Composable @RemoteComposable () -> Unit,
    ): CoreText =
        captureRule
            .captureDocument(
                context = context,
                creationDisplayInfo = creationDisplayInfo,
                content = content,
            )
            .rootLayoutComponent!!
            .list
            .filterIsInstance<CoreText>()
            .single()
}
