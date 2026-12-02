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

package androidx.compose.remote.player.compose.embedded

import android.content.Context
import androidx.compose.remote.creation.compose.capture.RemoteCreationDisplayInfo
import androidx.compose.remote.creation.compose.layout.RemoteAlignment
import androidx.compose.remote.creation.compose.layout.RemoteArrangement
import androidx.compose.remote.creation.compose.layout.RemoteBox
import androidx.compose.remote.creation.compose.layout.RemoteColumn
import androidx.compose.remote.creation.compose.layout.RemoteComposable
import androidx.compose.remote.creation.compose.layout.RemoteFitBox
import androidx.compose.remote.creation.compose.layout.RemoteRow
import androidx.compose.remote.creation.compose.modifier.RemoteModifier
import androidx.compose.remote.creation.compose.modifier.background
import androidx.compose.remote.creation.compose.modifier.border
import androidx.compose.remote.creation.compose.modifier.fillMaxSize
import androidx.compose.remote.creation.compose.modifier.padding
import androidx.compose.remote.creation.compose.modifier.size
import androidx.compose.remote.creation.compose.state.rc
import androidx.compose.remote.creation.compose.state.rdp
import androidx.compose.remote.player.compose.test.utils.ComposableWrappers
import androidx.compose.remote.player.compose.test.utils.RemoteEmbeddedScreenshotTestRule
import androidx.compose.remote.player.compose.test.utils.plus
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.MediumTest
import androidx.test.filters.SdkSuppress
import androidx.test.screenshot.matchers.MSSIMMatcher
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Embedded-player ([RcPlayer]) screenshot tests for [RemoteFitBox] tier selection and content
 * alignment in LTR and RTL.
 */
@MediumTest
@SdkSuppress(minSdkVersion = 35, maxSdkVersion = 35)
@RunWith(AndroidJUnit4::class)
class RcPlayerFitBoxScreenshotTest {
    @get:Rule
    val remoteComposeTestRule =
        RemoteEmbeddedScreenshotTestRule(
            moduleDirectory = SCREENSHOT_GOLDEN_DIRECTORY,
            context = ApplicationProvider.getApplicationContext(),
            matcher = MSSIMMatcher(threshold = 0.999),
        )

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun fitBox_tierSelectionAndAlignment_ltr() {
        runFitBoxAlignmentGrid(isRtl = false)
    }

    @Test
    fun fitBox_tierSelectionAndAlignment_rtl() {
        runFitBoxAlignmentGrid(isRtl = true)
    }

    @Test
    fun fitBox_selectsFittingTierByContainerSize() {
        val width = 680
        val height = 320
        remoteComposeTestRule.runScreenshotTest(
            remoteCreationDisplayInfo =
                RemoteCreationDisplayInfo(
                    width,
                    height,
                    context.resources.displayMetrics.densityDpi,
                    context.resources.configuration.fontScale,
                ),
            playComposableWrapper = ComposableWrappers.blackBackground,
        ) {
            RemoteRow(
                modifier = RemoteModifier.fillMaxSize().padding(12.rdp),
                horizontalArrangement = RemoteArrangement.spacedBy(12.rdp),
                verticalAlignment = RemoteAlignment.CenterVertically,
            ) {
                // Large container: picks 72dp tier (purple)
                TierSample(containerSizeDp = 96)
                // Medium container: picks 48dp tier (teal)
                TierSample(containerSizeDp = 60)
                // Small container: picks 24dp tier (amber)
                TierSample(containerSizeDp = 36)
            }
        }
    }

    private fun runFitBoxAlignmentGrid(isRtl: Boolean) {
        val width = 500
        val height = 500
        val directionWrapper = if (isRtl) ComposableWrappers.rtl else ComposableWrappers.noop
        val alignmentRows =
            listOf(
                listOf(
                    RemoteAlignment.TopStart,
                    RemoteAlignment.TopCenter,
                    RemoteAlignment.TopEnd,
                ),
                listOf(
                    RemoteAlignment.CenterStart,
                    RemoteAlignment.Center,
                    RemoteAlignment.CenterEnd,
                ),
                listOf(
                    RemoteAlignment.BottomStart,
                    RemoteAlignment.BottomCenter,
                    RemoteAlignment.BottomEnd,
                ),
            )

        remoteComposeTestRule.runScreenshotTest(
            remoteCreationDisplayInfo =
                RemoteCreationDisplayInfo(
                    width,
                    height,
                    context.resources.displayMetrics.densityDpi,
                    context.resources.configuration.fontScale,
                ),
            creationComposableWrapper = directionWrapper,
            playComposableWrapper = ComposableWrappers.blackBackground + directionWrapper,
        ) {
            RemoteColumn(
                modifier = RemoteModifier.fillMaxSize().padding(8.rdp),
                verticalArrangement = RemoteArrangement.spacedBy(8.rdp),
            ) {
                alignmentRows.forEach { row ->
                    RemoteRow(horizontalArrangement = RemoteArrangement.spacedBy(8.rdp)) {
                        row.forEach { alignment ->
                            RemoteBox(
                                modifier = RemoteModifier.size(44.rdp).border(1.rdp, Color.Gray.rc)
                            ) {
                                RemoteFitBox(
                                    modifier = RemoteModifier.fillMaxSize(),
                                    contentAlignment = alignment,
                                ) {
                                    // Too large for 44dp cell; falls back to 20dp tier
                                    RemoteBox(
                                        modifier =
                                            RemoteModifier.size(64.rdp).background(0xFF6200EE.rc)
                                    )
                                    RemoteBox(
                                        modifier =
                                            RemoteModifier.size(20.rdp).background(0xFF03DAC6.rc)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    @RemoteComposable
    @Composable
    private fun TierSample(containerSizeDp: Int) {
        RemoteBox(
            modifier = RemoteModifier.size(containerSizeDp.rdp).border(1.rdp, Color.LightGray.rc)
        ) {
            RemoteFitBox(
                modifier = RemoteModifier.fillMaxSize(),
                contentAlignment = RemoteAlignment.Center,
            ) {
                RemoteBox(modifier = RemoteModifier.size(72.rdp).background(0xFF6200EE.rc))
                RemoteBox(modifier = RemoteModifier.size(48.rdp).background(0xFF03DAC6.rc))
                RemoteBox(modifier = RemoteModifier.size(24.rdp).background(0xFFFFC107.rc))
            }
        }
    }
}
