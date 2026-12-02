/*
 * Copyright 2025 The Android Open Source Project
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

package androidx.compose.remote.creation.compose.layout

import androidx.compose.remote.creation.compose.SCREENSHOT_GOLDEN_DIRECTORY
import androidx.compose.remote.creation.compose.layout.RemoteArrangement.Absolute
import androidx.compose.remote.creation.compose.layout.RemoteArrangement.spacedBy
import androidx.compose.remote.creation.compose.modifier.RemoteModifier
import androidx.compose.remote.creation.compose.modifier.background
import androidx.compose.remote.creation.compose.modifier.fillMaxSize
import androidx.compose.remote.creation.compose.modifier.fillMaxWidth
import androidx.compose.remote.creation.compose.modifier.height
import androidx.compose.remote.creation.compose.modifier.size
import androidx.compose.remote.creation.compose.state.rc
import androidx.compose.remote.creation.compose.state.rdp
import androidx.compose.remote.creation.compose.state.rf
import androidx.compose.remote.creation.compose.test.base.GridScreenshotUI
import androidx.compose.remote.creation.compose.test.base.GridScreenshotUI.Companion.DefaultContainerSize
import androidx.compose.remote.creation.compose.test.util.propertyName
import androidx.compose.remote.player.compose.test.utils.RemoteScreenshotTestRule
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.MediumTest
import androidx.test.filters.SdkSuppress
import androidx.test.screenshot.matchers.MSSIMMatcher
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@MediumTest
@SdkSuppress(minSdkVersion = 35, maxSdkVersion = 35)
@RunWith(AndroidJUnit4::class)
class RemoteColumnTest {
    @get:Rule
    val composeTestRule =
        RemoteScreenshotTestRule(
            moduleDirectory = SCREENSHOT_GOLDEN_DIRECTORY,
            context = ApplicationProvider.getApplicationContext(),
            matcher = MSSIMMatcher(threshold = 0.999),
        )

    private val gridScreenshotUI = GridScreenshotUI()

    private val alignments =
        listOf(RemoteAlignment.Start, RemoteAlignment.CenterHorizontally, RemoteAlignment.End)
    private val arrangements =
        listOf(RemoteArrangement.Top, RemoteArrangement.Center, RemoteArrangement.Bottom)

    @Test
    fun grid() = composeTestRule.runScreenshotTest {
        gridScreenshotUI.GridContent(getLayoutAlignmentUIs(alignments))
    }

    @Test
    fun rtl() = composeTestRule.runScreenshotTest {
        val alignments =
            listOf(
                RemoteAlignment.Start,
                RemoteAlignment.CenterHorizontally,
                RemoteAlignment.End,
            )
        gridScreenshotUI.GridContent(
            getLayoutAlignmentUIs(alignments),
            layoutDirection = LayoutDirection.Rtl,
        )
    }

    @Test
    fun absoluteAlignment() = composeTestRule.runScreenshotTest {
        val alignments =
            listOf(
                RemoteAbsoluteAlignment.Left,
                RemoteAlignment.CenterHorizontally,
                RemoteAbsoluteAlignment.Right,
            )
        gridScreenshotUI.GridContent(getLayoutAlignmentUIs(alignments))
    }

    @Test
    fun rtlAbsoluteAlignment() = composeTestRule.runScreenshotTest {
        val alignments =
            listOf(
                RemoteAbsoluteAlignment.Left,
                RemoteAlignment.CenterHorizontally,
                RemoteAbsoluteAlignment.Right,
            )
        gridScreenshotUI.GridContent(
            getLayoutAlignmentUIs(alignments),
            layoutDirection = LayoutDirection.Rtl,
        )
    }

    @Test
    fun spacedBy() = composeTestRule.runScreenshotTest {
        gridScreenshotUI.GridContent(
            listOf(
                "rdp Top" to { TestSpacedByRemoteDp(alignment = RemoteAlignment.Top) },
                "rdp Center" to
                    {
                        TestSpacedByRemoteDp(alignment = RemoteAlignment.CenterVertically)
                    },
                "rdp Bottom" to { TestSpacedByRemoteDp(alignment = RemoteAlignment.Bottom) },
                "rf Top" to { TestSpacedByRemoteFloat(alignment = RemoteAlignment.Top) },
                "rf Center" to
                    {
                        TestSpacedByRemoteFloat(alignment = RemoteAlignment.CenterVertically)
                    },
                "rf Bottom" to { TestSpacedByRemoteFloat(alignment = RemoteAlignment.Bottom) },
                "rdp" to { TestSpacedByRemoteDp() },
                "rf" to { TestSpacedByRemoteFloat() },
            )
        )
    }

    @Test
    fun spacedByAbsolute() = composeTestRule.runScreenshotTest {
        gridScreenshotUI.GridContent(
            listOf(
                "rdp Top" to { TestSpacedByAbsoluteRemoteDp(alignment = RemoteAlignment.Top) },
                "rdp Center" to
                    {
                        TestSpacedByAbsoluteRemoteDp(alignment = RemoteAlignment.CenterVertically)
                    },
                "rdp Bottom" to
                    {
                        TestSpacedByAbsoluteRemoteDp(alignment = RemoteAlignment.Bottom)
                    },
                "rf Top" to
                    {
                        TestSpacedByAbsoluteRemoteFloat(alignment = RemoteAlignment.Top)
                    },
                "rf Center" to
                    {
                        TestSpacedByAbsoluteRemoteFloat(
                            alignment = RemoteAlignment.CenterVertically
                        )
                    },
                "rf Bottom" to
                    {
                        TestSpacedByAbsoluteRemoteFloat(alignment = RemoteAlignment.Bottom)
                    },
            )
        )
    }

    private fun getLayoutAlignmentUIs(
        alignments: List<RemoteAlignment.Horizontal>
    ): List<Pair<String, @RemoteComposable @Composable () -> Unit>> = sequence {
        for (arrangement in arrangements) {
            for (alignment in alignments) {
                yield(
                    "${arrangement.propertyName()} ${alignment.propertyName()}" to
                        @RemoteComposable @Composable {
                            RemoteColumn(
                                modifier = RemoteModifier.fillMaxSize(),
                                horizontalAlignment = alignment,
                                verticalArrangement = arrangement,
                            ) {
                                RemoteBox(
                                    modifier = RemoteModifier.size(48.rdp).background(0xFF6200EE.rc)
                                )
                                RemoteBox(
                                    modifier = RemoteModifier.size(24.rdp).background(0xFF03DAC6.rc)
                                )
                            }
                        }
                )
            }
        }
    }
        .toList()

    @RemoteComposable
    @Composable
    private fun TestSpacedByRemoteDp() {
        RemoteColumn(
            modifier = RemoteModifier.fillMaxSize(),
            horizontalAlignment = RemoteAlignment.CenterHorizontally,
            verticalArrangement = spacedBy(5.rdp),
        ) {
            RemoteBox(
                modifier = RemoteModifier.height(20.rdp).fillMaxWidth().background(0xFF6200EE.rc)
            )
            RemoteBox(
                modifier = RemoteModifier.height(20.rdp).fillMaxWidth().background(0xFF03DAC6.rc)
            )
            RemoteBox(
                modifier = RemoteModifier.height(20.rdp).fillMaxWidth().background(0xFFBB86FC.rc)
            )
        }
    }

    @RemoteComposable
    @Composable
    private fun TestSpacedByRemoteFloat() {
        RemoteColumn(
            modifier = RemoteModifier.fillMaxSize(),
            horizontalAlignment = RemoteAlignment.CenterHorizontally,
            verticalArrangement = spacedBy(10f.rf),
        ) {
            RemoteBox(
                modifier = RemoteModifier.height(20.rdp).fillMaxWidth().background(0xFF6200EE.rc)
            )
            RemoteBox(
                modifier = RemoteModifier.height(20.rdp).fillMaxWidth().background(0xFF03DAC6.rc)
            )
            RemoteBox(
                modifier = RemoteModifier.height(20.rdp).fillMaxWidth().background(0xFFBB86FC.rc)
            )
        }
    }

    @RemoteComposable
    @Composable
    private fun TestSpacedByRemoteDp(alignment: RemoteAlignment.Vertical) {
        RemoteColumn(
            modifier = RemoteModifier.fillMaxSize(),
            horizontalAlignment = RemoteAlignment.CenterHorizontally,
            verticalArrangement = spacedBy(space = 5.rdp, alignment = alignment),
        ) {
            RemoteBox(
                modifier = RemoteModifier.height(20.rdp).fillMaxWidth().background(0xFF6200EE.rc)
            )
            RemoteBox(
                modifier = RemoteModifier.height(20.rdp).fillMaxWidth().background(0xFF03DAC6.rc)
            )
            RemoteBox(
                modifier = RemoteModifier.height(20.rdp).fillMaxWidth().background(0xFFBB86FC.rc)
            )
        }
    }

    @RemoteComposable
    @Composable
    private fun TestSpacedByRemoteFloat(alignment: RemoteAlignment.Vertical) {
        RemoteColumn(
            modifier = RemoteModifier.fillMaxSize(),
            horizontalAlignment = RemoteAlignment.CenterHorizontally,
            verticalArrangement = spacedBy(space = 10f.rf, alignment = alignment),
        ) {
            RemoteBox(
                modifier = RemoteModifier.height(20.rdp).fillMaxWidth().background(0xFF6200EE.rc)
            )
            RemoteBox(
                modifier = RemoteModifier.height(20.rdp).fillMaxWidth().background(0xFF03DAC6.rc)
            )
            RemoteBox(
                modifier = RemoteModifier.height(20.rdp).fillMaxWidth().background(0xFFBB86FC.rc)
            )
        }
    }

    @RemoteComposable
    @Composable
    private fun TestSpacedByAbsoluteRemoteDp(alignment: RemoteAlignment.Vertical) {
        RemoteColumn(
            modifier = RemoteModifier.size(DefaultContainerSize),
            horizontalAlignment = RemoteAlignment.CenterHorizontally,
            verticalArrangement = Absolute.spacedBy(space = 5.rdp, alignment = alignment),
        ) {
            RemoteBox(
                modifier = RemoteModifier.height(20.rdp).fillMaxWidth().background(0xFF6200EE.rc)
            )
            RemoteBox(
                modifier = RemoteModifier.height(20.rdp).fillMaxWidth().background(0xFF03DAC6.rc)
            )
            RemoteBox(
                modifier = RemoteModifier.height(20.rdp).fillMaxWidth().background(0xFFBB86FC.rc)
            )
        }
    }

    @RemoteComposable
    @Composable
    private fun TestSpacedByAbsoluteRemoteFloat(alignment: RemoteAlignment.Vertical) {
        RemoteColumn(
            modifier = RemoteModifier.size(DefaultContainerSize),
            horizontalAlignment = RemoteAlignment.CenterHorizontally,
            verticalArrangement = Absolute.spacedBy(space = 10f.rf, alignment = alignment),
        ) {
            RemoteBox(
                modifier = RemoteModifier.height(20.rdp).fillMaxWidth().background(0xFF6200EE.rc)
            )
            RemoteBox(
                modifier = RemoteModifier.height(20.rdp).fillMaxWidth().background(0xFF03DAC6.rc)
            )
            RemoteBox(
                modifier = RemoteModifier.height(20.rdp).fillMaxWidth().background(0xFFBB86FC.rc)
            )
        }
    }

    @Test
    fun weight() = composeTestRule.runScreenshotTest {
        gridScreenshotUI.GridContent(
            listOf(
                "1:1" to { TestColumnWeight(listOf(1f.rf, 1f.rf)) },
                "1:2:1" to { TestColumnWeight(listOf(1f.rf, 2f.rf, 1f.rf)) },
                "1:3" to { TestColumnWeight(listOf(1f.rf, 3f.rf)) },
                "fixed+1:2" to { TestColumnWeightWithFixed() },
                "expr 1:(1+2)" to { TestColumnWeight(listOf(1f.rf, 1f.rf + 2f.rf)) },
                "spaced 1:2" to { TestColumnWeightSpaced() },
            )
        )
    }

    @RemoteComposable
    @Composable
    private fun TestColumnWeight(
        weights: List<androidx.compose.remote.creation.compose.state.RemoteFloat>
    ) {
        val colors = listOf(0xFF6200EE.rc, 0xFF03DAC6.rc, 0xFFBB86FC.rc)
        RemoteColumn(modifier = RemoteModifier.fillMaxSize()) {
            weights.forEachIndexed { index, w ->
                RemoteBox(
                    modifier =
                        RemoteModifier.weight(w)
                            .fillMaxWidth()
                            .background(colors[index % colors.size])
                )
            }
        }
    }

    @RemoteComposable
    @Composable
    private fun TestColumnWeightWithFixed() {
        RemoteColumn(modifier = RemoteModifier.fillMaxSize()) {
            RemoteBox(
                modifier = RemoteModifier.height(20.rdp).fillMaxWidth().background(0xFF6200EE.rc)
            )
            RemoteBox(
                modifier = RemoteModifier.weight(1f.rf).fillMaxWidth().background(0xFF03DAC6.rc)
            )
            RemoteBox(
                modifier = RemoteModifier.weight(2f.rf).fillMaxWidth().background(0xFFBB86FC.rc)
            )
        }
    }

    @RemoteComposable
    @Composable
    private fun TestColumnWeightSpaced() {
        RemoteColumn(
            modifier = RemoteModifier.fillMaxSize(),
            verticalArrangement = spacedBy(4.rdp),
        ) {
            RemoteBox(
                modifier = RemoteModifier.weight(1f.rf).fillMaxWidth().background(0xFF6200EE.rc)
            )
            RemoteBox(
                modifier = RemoteModifier.weight(2f.rf).fillMaxWidth().background(0xFF03DAC6.rc)
            )
        }
    }
}
