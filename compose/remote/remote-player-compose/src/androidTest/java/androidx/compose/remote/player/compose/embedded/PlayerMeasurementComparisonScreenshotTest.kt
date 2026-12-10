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
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.Rect as AndroidRect
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.BasicText
import androidx.compose.remote.core.CoreDocument
import androidx.compose.remote.core.RcProfiles
import androidx.compose.remote.core.RemoteComposeBuffer
import androidx.compose.remote.core.operations.Header
import androidx.compose.remote.core.operations.layout.managers.LayoutManager
import androidx.compose.remote.creation.RemoteComposeWriter
import androidx.compose.remote.creation.RemoteComposeWriterAndroid
import androidx.compose.remote.creation.compose.capture.createRemoteCreationDisplayInfo
import androidx.compose.remote.creation.compose.layout.RemoteArrangement
import androidx.compose.remote.creation.compose.layout.RemoteBox
import androidx.compose.remote.creation.compose.layout.RemoteComposable
import androidx.compose.remote.creation.compose.layout.RemoteRow
import androidx.compose.remote.creation.compose.modifier.RemoteModifier
import androidx.compose.remote.creation.compose.modifier.background
import androidx.compose.remote.creation.compose.modifier.border
import androidx.compose.remote.creation.compose.modifier.defaultMinSize
import androidx.compose.remote.creation.compose.modifier.drawWithContent
import androidx.compose.remote.creation.compose.modifier.fillMaxSize
import androidx.compose.remote.creation.compose.modifier.fillMaxWidth
import androidx.compose.remote.creation.compose.modifier.height
import androidx.compose.remote.creation.compose.modifier.offset
import androidx.compose.remote.creation.compose.modifier.padding
import androidx.compose.remote.creation.compose.modifier.size
import androidx.compose.remote.creation.compose.modifier.width
import androidx.compose.remote.creation.compose.modifier.widthIn
import androidx.compose.remote.creation.compose.state.RemoteColor
import androidx.compose.remote.creation.compose.state.RemotePaint
import androidx.compose.remote.creation.compose.state.rc
import androidx.compose.remote.creation.compose.state.rdp
import androidx.compose.remote.creation.platform.AndroidxRcPlatformServices
import androidx.compose.remote.creation.profile.Profile
import androidx.compose.remote.player.compose.ExperimentalRemotePlayerApi
import androidx.compose.remote.player.compose.RemoteDocumentPlayer
import androidx.compose.remote.testing.RecordedDocument
import androidx.compose.remote.testing.RemoteCaptureTestRule
import androidx.compose.runtime.Composable
import androidx.compose.testutils.assertAgainstGolden
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.MediumTest
import androidx.test.filters.SdkSuppress
import androidx.test.screenshot.AndroidXScreenshotTestRule
import androidx.test.screenshot.matchers.MSSIMMatcher
import java.io.ByteArrayInputStream
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 3-wide visual comparison tests: [Compose UI | View Player | Embedded Player].
 *
 * Pixels in the View Player and Embedded Player cells that differ from the Compose UI reference
 * cell are highlighted with a faint translucent magenta overlay so divergences stand out while
 * keeping the rendered output visible underneath.
 */
@OptIn(ExperimentalRemotePlayerApi::class)
@MediumTest
@SdkSuppress(minSdkVersion = 35, maxSdkVersion = 35)
@RunWith(AndroidJUnit4::class)
class PlayerMeasurementComparisonScreenshotTest {

    @get:Rule val enableEmbeddedPlayer = EnableEmbeddedPlayerRule()

    @get:Rule val composeTestRule = createComposeRule()

    @get:Rule val captureRule = RemoteCaptureTestRule()

    @get:Rule val screenshotRule = AndroidXScreenshotTestRule(SCREENSHOT_GOLDEN_DIRECTORY)

    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun profileWithMeasureVersion(measureVersion: Int) =
        Profile(
            CoreDocument.DOCUMENT_API_LEVEL,
            RcProfiles.PROFILE_ANDROIDX,
            AndroidxRcPlatformServices(),
        ) { creationDisplayInfo, profile, _ ->
            RemoteComposeWriterAndroid(
                profile,
                RemoteComposeWriter.hTag(Header.DOC_WIDTH, creationDisplayInfo.width),
                RemoteComposeWriter.hTag(Header.DOC_HEIGHT, creationDisplayInfo.height),
                RemoteComposeWriter.hTag(Header.DOC_PROFILES, profile.operationsProfiles),
                RemoteComposeWriter.hTag(Header.FEATURE_MEASURE_VERSION, measureVersion),
            )
        }

    private val legacyV4Profile = profileWithMeasureVersion(LayoutManager.ENFORCE_CONSTRAINTS)
    private val compositionalV5Profile =
        profileWithMeasureVersion(LayoutManager.COMPOSITIONAL_MEASURE)

    /**
     * Modifier-chain ordering under legacy v4 (`ENFORCE_CONSTRAINTS`), where the View player's
     * flat-bag measure policy diverges from Compose UI.
     */
    @Test
    fun modifierChainOrdering_legacyV4() {
        runThreeWayComparison(
            goldenName = "PlayerMeasurementComparison_modifierChainOrdering_legacyV4",
            profile = legacyV4Profile,
            cases = modifierChainOrderingCases(),
        )
    }

    /** Same modifier-chain ordering cases under v5 (`COMPOSITIONAL_MEASURE`). */
    @Test
    fun modifierChainOrdering_compositionalV5() {
        runThreeWayComparison(
            goldenName = "PlayerMeasurementComparison_modifierChainOrdering_compositionalV5",
            profile = compositionalV5Profile,
            cases = modifierChainOrderingCases(),
        )
    }

    /**
     * Constraint, offset, drawWithContent, and arrangement edge cases under v5
     * (`COMPOSITIONAL_MEASURE`).
     */
    @Test
    fun layoutAndDecoratorEdgeCases_compositionalV5() {
        runThreeWayComparison(
            goldenName = "PlayerMeasurementComparison_layoutAndDecoratorEdgeCases_v5",
            profile = compositionalV5Profile,
            cases = layoutAndDecoratorEdgeCases(),
        )
    }

    private fun modifierChainOrderingCases(): List<ComparisonCase> =
        listOf(
            ComparisonCase(
                label = "padding(10).fillMaxWidth(0.5)",
                compose = {
                    Box(
                        Modifier.padding(10.dp)
                            .background(Color.Red)
                            .fillMaxWidth(0.5f)
                            .height(40.dp)
                            .background(Color.Blue)
                    )
                },
                remote = {
                    RemoteBox(
                        RemoteModifier.padding(10.rdp)
                            .background(RemoteColor.Red)
                            .fillMaxWidth(0.5f)
                            .height(40.rdp)
                            .background(RemoteColor.Blue)
                    )
                },
            ),
            ComparisonCase(
                label = "padding(10).widthIn(50, 80)",
                compose = {
                    Box(
                        Modifier.padding(10.dp)
                            .background(Color.Red)
                            .widthIn(min = 50.dp, max = 80.dp)
                            .height(40.dp)
                            .background(Color.Blue)
                    )
                },
                remote = {
                    RemoteBox(
                        RemoteModifier.padding(10.rdp)
                            .background(RemoteColor.Red)
                            .widthIn(min = 50.rdp, max = 80.rdp)
                            .height(40.rdp)
                            .background(RemoteColor.Blue)
                    )
                },
            ),
            ComparisonCase(
                label = "width(70).width(40) (outer wins)",
                compose = {
                    Box(
                        Modifier.width(70.dp)
                            .background(Color.Red)
                            .width(40.dp)
                            .height(40.dp)
                            .background(Color.Blue)
                    )
                },
                remote = {
                    RemoteBox(
                        RemoteModifier.width(70.rdp)
                            .background(RemoteColor.Red)
                            .width(40.rdp)
                            .height(40.rdp)
                            .background(RemoteColor.Blue)
                    )
                },
            ),
            ComparisonCase(
                label = "pad(8).bg(Red).pad(8).bg(Blue)",
                compose = {
                    Box(
                        Modifier.size(80.dp)
                            .padding(8.dp)
                            .background(Color.Red)
                            .padding(8.dp)
                            .background(Color.Blue)
                    )
                },
                remote = {
                    RemoteBox(
                        RemoteModifier.size(80.rdp)
                            .padding(8.rdp)
                            .background(RemoteColor.Red)
                            .padding(8.rdp)
                            .background(RemoteColor.Blue)
                    )
                },
            ),
        )

    private fun layoutAndDecoratorEdgeCases(): List<ComparisonCase> =
        listOf(
            ComparisonCase(
                label = "size(20).defaultMinSize(50)",
                compose = {
                    Box(
                        Modifier.size(20.dp)
                            .defaultMinSize(minWidth = 50.dp, minHeight = 50.dp)
                            .background(Color.Red)
                    ) {
                        Box(Modifier.size(10.dp).background(Color.Blue))
                    }
                },
                remote = {
                    RemoteBox(
                        RemoteModifier.size(20.rdp)
                            .defaultMinSize(minWidth = 50.rdp, minHeight = 50.rdp)
                            .background(RemoteColor.Red)
                    ) {
                        RemoteBox(RemoteModifier.size(10.rdp).background(RemoteColor.Blue))
                    }
                },
            ),
            ComparisonCase(
                label = "widthIn(min=100) in 80dp parent",
                compose = {
                    Box(Modifier.size(80.dp).border(2.dp, Color.Red)) {
                        Box(
                            Modifier.widthIn(min = 100.dp)
                                .height(40.dp)
                                .background(Color.Blue)
                                .border(2.dp, Color.Cyan)
                        )
                    }
                },
                remote = {
                    RemoteBox(RemoteModifier.size(80.rdp).border(2.rdp, RemoteColor.Red)) {
                        RemoteBox(
                            RemoteModifier.widthIn(min = 100.rdp)
                                .height(40.rdp)
                                .background(RemoteColor.Blue)
                                .border(2.rdp, RemoteColor.Cyan)
                        )
                    }
                },
            ),
            ComparisonCase(
                label = "offset(12,8).bg(Blue) vs bg.offset",
                compose = {
                    Box(Modifier.size(80.dp).border(1.dp, Color.Black)) {
                        Box(Modifier.offset(12.dp, 8.dp).size(30.dp).background(Color.Blue))
                        Box(
                            Modifier.background(Color.Red.copy(alpha = 0.5f))
                                .offset(12.dp, 42.dp)
                                .size(30.dp)
                                .border(2.dp, Color.Green)
                        )
                    }
                },
                remote = {
                    RemoteBox(RemoteModifier.size(80.rdp).border(1.rdp, RemoteColor.Black)) {
                        RemoteBox(
                            RemoteModifier.offset(12.rdp, 8.rdp)
                                .size(30.rdp)
                                .background(RemoteColor.Blue)
                        )
                        RemoteBox(
                            RemoteModifier.background(Color.Red.copy(alpha = 0.5f).rc)
                                .offset(12.rdp, 42.rdp)
                                .size(30.rdp)
                                .border(2.rdp, RemoteColor.Green)
                        )
                    }
                },
            ),
            ComparisonCase(
                label = "pad(10).drawWithContent.pad(10)",
                compose = {
                    Box(
                        Modifier.size(70.dp)
                            .background(Color.White)
                            .padding(10.dp)
                            .drawWithContent {
                                drawRect(Color.Blue)
                                drawContent()
                            }
                            .padding(10.dp)
                    ) {
                        Box(Modifier.fillMaxSize().background(Color.Red))
                    }
                },
                remote = {
                    RemoteBox(
                        RemoteModifier.size(70.rdp)
                            .background(RemoteColor.White)
                            .padding(10.rdp)
                            .drawWithContent {
                                drawRect(paint = RemotePaint().apply { color = RemoteColor.Blue })
                                drawContent()
                            }
                            .padding(10.rdp)
                    ) {
                        RemoteBox(RemoteModifier.fillMaxSize().background(RemoteColor.Red))
                    }
                },
            ),
            ComparisonCase(
                label = "Row SpaceBetween (n=1)",
                compose = {
                    Row(
                        modifier = Modifier.fillMaxWidth().height(40.dp).background(Color.White),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Box(Modifier.size(30.dp).background(Color.Blue))
                    }
                },
                remote = {
                    RemoteRow(
                        modifier =
                            RemoteModifier.fillMaxWidth()
                                .height(40.rdp)
                                .background(RemoteColor.White),
                        horizontalArrangement = RemoteArrangement.SpaceBetween,
                    ) {
                        RemoteBox(RemoteModifier.size(30.rdp).background(RemoteColor.Blue))
                    }
                },
            ),
        )

    private fun runThreeWayComparison(
        goldenName: String,
        profile: Profile,
        cases: List<ComparisonCase>,
        cellSize: Dp = 100.dp,
    ) {
        val density = context.resources.displayMetrics.density
        val cellPx = (cellSize.value * density).toInt()
        val displayInfo =
            createRemoteCreationDisplayInfo(
                context = context,
                size = Size(cellPx.toFloat(), cellPx.toFloat()),
            )

        // Pre-capture each scenario's wire bytes before setContent and decode separate
        // CoreDocument instances for View and Embedded players (one CoreDocument per player).
        val captured: List<CapturedCase> = runBlocking {
            cases.map { case ->
                val recorded =
                    captureRule.captureRecordedDocument(
                        context = context,
                        creationDisplayInfo = displayInfo,
                        profile = profile,
                        content = case.remote,
                    )
                CapturedCase(
                    case = case,
                    viewDoc = recorded.decodeFresh(profile),
                    embeddedDoc = recorded.decodeFresh(profile),
                )
            }
        }

        composeTestRule.setContent {
            Column(
                modifier = Modifier.testTag(GRID_TAG).background(Color(0xFF212121)).padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    HeaderCell("Compose UI", cellSize)
                    HeaderCell("View Player", cellSize)
                    HeaderCell("Embedded", cellSize)
                }

                captured.forEachIndexed { index, item ->
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        BasicText(
                            text = item.case.label,
                            style = TextStyle(color = Color.White, fontSize = 9.sp),
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ComparisonCell(cellSize, "compose_$index") { item.case.compose() }
                            ComparisonCell(cellSize, "view_$index") {
                                RemoteDocumentPlayer(
                                    document = item.viewDoc,
                                    documentWidth = cellPx,
                                    documentHeight = cellPx,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                            ComparisonCell(cellSize, "embedded_$index") {
                                RcPlayer(
                                    document = item.embeddedDoc,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                        }
                    }
                }
            }
        }

        composeTestRule.waitForIdle()
        val annotatedBitmap =
            captureGridWithComposeDiffOverlay(
                rowCount = captured.size,
                diffHighlightArgb = 0x55FF00FF,
                channelTolerance = 2,
            )
        annotatedBitmap
            .asImageBitmap()
            .assertAgainstGolden(screenshotRule, goldenName, MSSIMMatcher(threshold = 0.999))
    }

    private fun captureGridWithComposeDiffOverlay(
        rowCount: Int,
        diffHighlightArgb: Int,
        channelTolerance: Int,
    ): Bitmap {
        val gridNode = composeTestRule.onNodeWithTag(GRID_TAG).fetchSemanticsNode()
        val gridOriginX = gridNode.boundsInRoot.left
        val gridOriginY = gridNode.boundsInRoot.top

        val gridBitmap =
            composeTestRule
                .onNodeWithTag(GRID_TAG)
                .captureToImage()
                .asAndroidBitmap()
                .copy(Bitmap.Config.ARGB_8888, /* isMutable= */ true)
        val canvas = Canvas(gridBitmap)

        fun cellRect(tag: String): AndroidRect {
            val b = composeTestRule.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot
            return AndroidRect(
                (b.left - gridOriginX).roundToInt().coerceIn(0, gridBitmap.width),
                (b.top - gridOriginY).roundToInt().coerceIn(0, gridBitmap.height),
                (b.right - gridOriginX).roundToInt().coerceIn(0, gridBitmap.width),
                (b.bottom - gridOriginY).roundToInt().coerceIn(0, gridBitmap.height),
            )
        }

        for (i in 0 until rowCount) {
            val composeRect = cellRect("compose_$i")
            for (targetTag in arrayOf("view_$i", "embedded_$i")) {
                val targetRect = cellRect(targetTag)
                drawDiffOverlay(
                    gridBitmap = gridBitmap,
                    canvas = canvas,
                    refRect = composeRect,
                    targetRect = targetRect,
                    diffHighlightArgb = diffHighlightArgb,
                    channelTolerance = channelTolerance,
                )
            }
        }
        return gridBitmap
    }

    private fun drawDiffOverlay(
        gridBitmap: Bitmap,
        canvas: Canvas,
        refRect: AndroidRect,
        targetRect: AndroidRect,
        diffHighlightArgb: Int,
        channelTolerance: Int,
    ) {
        val width = minOf(refRect.width(), targetRect.width())
        val height = minOf(refRect.height(), targetRect.height())
        if (width <= 0 || height <= 0) return

        val refPixels = IntArray(width * height)
        val targetPixels = IntArray(width * height)
        gridBitmap.getPixels(refPixels, 0, width, refRect.left, refRect.top, width, height)
        gridBitmap.getPixels(targetPixels, 0, width, targetRect.left, targetRect.top, width, height)

        val overlayPixels = IntArray(width * height)
        var anyDiff = false
        for (i in overlayPixels.indices) {
            if (pixelsDiffer(refPixels[i], targetPixels[i], channelTolerance)) {
                overlayPixels[i] = diffHighlightArgb
                anyDiff = true
            }
        }
        if (!anyDiff) return

        val overlay = Bitmap.createBitmap(overlayPixels, width, height, Bitmap.Config.ARGB_8888)
        canvas.drawBitmap(overlay, targetRect.left.toFloat(), targetRect.top.toFloat(), null)
        overlay.recycle()
    }

    private fun pixelsDiffer(a: Int, b: Int, tolerance: Int): Boolean {
        if (a == b) return false
        return abs(AndroidColor.red(a) - AndroidColor.red(b)) > tolerance ||
            abs(AndroidColor.green(a) - AndroidColor.green(b)) > tolerance ||
            abs(AndroidColor.blue(a) - AndroidColor.blue(b)) > tolerance ||
            abs(AndroidColor.alpha(a) - AndroidColor.alpha(b)) > tolerance
    }

    @Composable
    private fun HeaderCell(title: String, width: Dp) {
        Box(modifier = Modifier.width(width)) {
            BasicText(
                text = title,
                style =
                    TextStyle(
                        color = Color.White,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                    ),
            )
        }
    }

    @Composable
    private fun ComparisonCell(size: Dp, tag: String, content: @Composable () -> Unit) {
        Box(modifier = Modifier.testTag(tag).size(size).background(Color(0xFFCFD8DC))) {
            content()
        }
    }

    private fun RecordedDocument.decodeFresh(profile: Profile): CoreDocument =
        CoreDocument().apply {
            ByteArrayInputStream(bytes).use { stream ->
                val buffer = RemoteComposeBuffer.fromInputStream(stream)
                buffer.setVersion(
                    profile.apiLevel,
                    profile.operationsProfiles,
                    profile.supportedOperations,
                )
                initFromBuffer(buffer)
            }
        }

    private data class ComparisonCase(
        val label: String,
        val compose: @Composable () -> Unit,
        val remote: @Composable @RemoteComposable () -> Unit,
    )

    private data class CapturedCase(
        val case: ComparisonCase,
        val viewDoc: CoreDocument,
        val embeddedDoc: CoreDocument,
    )

    companion object {
        private const val GRID_TAG = "three_way_comparison_grid"
    }
}
