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

package androidx.compose.remote.integration.demos.property

import android.graphics.Color
import androidx.compose.remote.core.CoreDocument
import androidx.compose.remote.core.RcPlatformServices
import androidx.compose.remote.core.RcProfiles.PROFILE_ANDROIDX
import androidx.compose.remote.core.RcProfiles.PROFILE_EXPERIMENTAL
import androidx.compose.remote.core.focus.FocusManager
import androidx.compose.remote.core.operations.layout.PropertyKeys
import androidx.compose.remote.core.operations.layout.managers.BoxLayout
import androidx.compose.remote.core.operations.layout.managers.ColumnLayout
import androidx.compose.remote.core.operations.layout.managers.RowLayout
import androidx.compose.remote.core.operations.layout.managers.TextLayout
import androidx.compose.remote.core.operations.layout.modifiers.FocusActionOperation.FocusDirection
import androidx.compose.remote.core.operations.layout.modifiers.ShapeType
import androidx.compose.remote.creation.RemoteComposeWriterAndroid
import androidx.compose.remote.creation.actions.FocusAction
import androidx.compose.remote.creation.compose.capture.rememberRemoteCreationDisplayInfo
import androidx.compose.remote.creation.modifiers.RecordingModifier
import androidx.compose.remote.creation.modifiers.RoundedRectShape
import androidx.compose.remote.creation.platform.AndroidxRcPlatformServices
import androidx.compose.remote.integration.demos.common.RemoteProceduralDemo
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity

private const val MOVE_CANVAS_WIDTH_DP = 330f
private const val MOVE_CANVAS_HEIGHT_DP = 280f
private const val MOVE_BORDER_WIDTH_DP = 2f
private const val MOVE_BUTTON_RADIUS_DP = 8f

@Suppress("RestrictedApiAndroidX")
@Composable
fun PropertyMoveAndClearFocusDemo(onDocument: (CoreDocument) -> Unit = {}) {
    val creationDisplayInfo = rememberRemoteCreationDisplayInfo()
    val density = LocalDensity.current.density
    val rc =
        remember(creationDisplayInfo.width, creationDisplayInfo.height, density) {
            val widthPx = creationDisplayInfo.width.coerceAtLeast(1)
            val heightPx = creationDisplayInfo.height.coerceAtLeast(1)
            // Keep 1:1 dp scaling on normal screens and scale down on narrow viewports to avoid
            // clipping the 330dp canvas.
            val dpScale = minOf(density, widthPx / (MOVE_CANVAS_WIDTH_DP + 24f))
            fun Float.dpPx(): Float = this * dpScale

            val sPlatform: RcPlatformServices = AndroidxRcPlatformServices()
            val writer =
                RemoteComposeWriterAndroid(
                    widthPx,
                    heightPx,
                    "PropertyMoveAndClearFocusDemo",
                    CoreDocument.DOCUMENT_API_LEVEL,
                    PROFILE_ANDROIDX or PROFILE_EXPERIMENTAL,
                    sPlatform,
                )

            var nextBundleId = 1
            val buttonRadiusPx = MOVE_BUTTON_RADIUS_DP.dpPx()

            fun positioned(xDp: Float, yDp: Float, content: () -> Unit) {
                writer.box(
                    RecordingModifier().padding(xDp.dpPx(), yDp.dpPx(), 0f, 0f),
                    BoxLayout.START,
                    BoxLayout.TOP,
                    content,
                )
            }

            fun focusableBox(widthDp: Float, heightDp: Float, content: () -> Unit = {}) {
                val bundleId = nextBundleId++
                writer.box(
                    RecordingModifier()
                        .width(widthDp.dpPx())
                        .height(heightDp.dpPx())
                        .propertyBundle(
                            /* bundleId = */ bundleId,
                            /* parentBundleId = */ 0,
                            /* propertyIds = */ intArrayOf(PropertyKeys.FOCUSED),
                            /* values = */ intArrayOf(FocusManager.FOCUSED_FALSE),
                        ),
                    BoxLayout.START,
                    BoxLayout.TOP,
                ) {
                    val focusedLookup =
                        writer.addPropertyBundleLookup(
                            PropertyKeys.FOCUSED,
                            FocusManager.FOCUSED_FALSE,
                        )
                    val focusedFloat = writer.asFloatId(focusedLookup)
                    val borderColorId =
                        writer.addColorExpression(Color.BLACK, Color.RED, focusedFloat)
                    writer.box(
                        RecordingModifier()
                            .fillMaxSize()
                            .dynamicBorder(
                                MOVE_BORDER_WIDTH_DP.dpPx(),
                                0f,
                                borderColorId,
                                ShapeType.RECTANGLE,
                            ),
                        BoxLayout.START,
                        BoxLayout.TOP,
                        content,
                    )
                }
            }

            fun actionButton(
                label: String,
                backgroundColor: Int,
                action: FocusAction,
                modifier: RecordingModifier,
            ) {
                val labelId = writer.addText(label)
                writer.box(
                    modifier
                        .clip(
                            RoundedRectShape(
                                buttonRadiusPx,
                                buttonRadiusPx,
                                buttonRadiusPx,
                                buttonRadiusPx,
                            )
                        )
                        .background(backgroundColor)
                        .onClick(action),
                    BoxLayout.CENTER,
                    BoxLayout.CENTER,
                ) {
                    writer.textComponent(
                        RecordingModifier(),
                        labelId,
                        Color.WHITE,
                        13f.dpPx(),
                        0,
                        600f,
                        null,
                        TextLayout.TEXT_ALIGN_CENTER,
                        0,
                        1,
                    ) {}
                }
            }

            writer.root {
                writer.column(
                    RecordingModifier()
                        .fillMaxSize()
                        .background(Color.WHITE)
                        .padding(12f.dpPx())
                        .spacedBy(8f.dpPx()),
                    ColumnLayout.START,
                    ColumnLayout.TOP,
                ) {
                    val titleId =
                        writer.addText(
                            "Tap buttons below (or use DPad/Arrow keys, Enter/Esc) to move or " +
                                "clear focus:"
                        )
                    writer.textComponent(
                        RecordingModifier(),
                        titleId,
                        Color.BLACK,
                        15f.dpPx(),
                        0,
                        500f,
                        null,
                        TextLayout.TEXT_ALIGN_START,
                        0,
                        2,
                    ) {}

                    writer.box(
                        RecordingModifier()
                            .width(MOVE_CANVAS_WIDTH_DP.dpPx())
                            .height(MOVE_CANVAS_HEIGHT_DP.dpPx()),
                        BoxLayout.START,
                        BoxLayout.TOP,
                    ) {
                        positioned(10f, 10f) { focusableBox(40f, 40f) }
                        positioned(60f, 10f) { focusableBox(40f, 40f) }
                        positioned(110f, 10f) {
                            writer.row(
                                RecordingModifier().spacedBy(10f.dpPx()),
                                RowLayout.START,
                                RowLayout.TOP,
                            ) {
                                focusableBox(23f, 20f)
                                focusableBox(23f, 20f)
                                focusableBox(23f, 20f)
                            }
                        }
                        positioned(210f, 10f) { focusableBox(40f, 120f) }
                        positioned(260f, 10f) {
                            focusableBox(60f, 260f) {
                                positioned(10f, 10f) { focusableBox(40f, 40f) }
                                positioned(10f, 60f) { focusableBox(40f, 40f) }
                                positioned(10f, 110f) { focusableBox(40f, 40f) }
                                positioned(10f, 160f) { focusableBox(40f, 40f) }
                                positioned(10f, 210f) { focusableBox(40f, 40f) }
                            }
                        }
                        positioned(60f, 60f) { focusableBox(18f, 18f) }
                        positioned(82f, 60f) { focusableBox(18f, 18f) }
                        positioned(110f, 40f) { focusableBox(40f, 40f) }
                        positioned(160f, 40f) { focusableBox(40f, 40f) }
                        positioned(10f, 60f) { focusableBox(40f, 210f) }
                        positioned(60f, 90f) { focusableBox(140f, 40f) }
                        positioned(60f, 140f) {
                            focusableBox(190f, 130f) {
                                positioned(10f, 10f) {
                                    focusableBox(170f, 110f) {
                                        positioned(10f, 10f) {
                                            focusableBox(150f, 90f) {
                                                positioned(10f, 10f) {
                                                    focusableBox(130f, 70f) {
                                                        positioned(10f, 15f) {
                                                            focusableBox(40f, 40f)
                                                        }
                                                        positioned(58f, 15f) {
                                                            focusableBox(15f, 15f)
                                                        }
                                                        positioned(58f, 40f) {
                                                            focusableBox(15f, 15f)
                                                        }
                                                        positioned(80f, 15f) {
                                                            focusableBox(40f, 40f)
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    writer.row(
                        RecordingModifier().fillMaxWidth().spacedBy(8f.dpPx()),
                        RowLayout.START,
                        RowLayout.TOP,
                    ) {
                        actionButton(
                            label = "Up",
                            backgroundColor = 0xFF1565C0.toInt(),
                            action = FocusAction.moveFocus(FocusDirection.UP),
                            modifier = RecordingModifier().horizontalWeight(1f).height(40f.dpPx()),
                        )
                        actionButton(
                            label = "Down",
                            backgroundColor = 0xFF1565C0.toInt(),
                            action = FocusAction.moveFocus(FocusDirection.DOWN),
                            modifier = RecordingModifier().horizontalWeight(1f).height(40f.dpPx()),
                        )
                        actionButton(
                            label = "Left",
                            backgroundColor = 0xFF1565C0.toInt(),
                            action = FocusAction.moveFocus(FocusDirection.LEFT),
                            modifier = RecordingModifier().horizontalWeight(1f).height(40f.dpPx()),
                        )
                        actionButton(
                            label = "Right",
                            backgroundColor = 0xFF1565C0.toInt(),
                            action = FocusAction.moveFocus(FocusDirection.RIGHT),
                            modifier = RecordingModifier().horizontalWeight(1f).height(40f.dpPx()),
                        )
                    }

                    writer.row(
                        RecordingModifier().fillMaxWidth().spacedBy(8f.dpPx()),
                        RowLayout.START,
                        RowLayout.TOP,
                    ) {
                        actionButton(
                            label = "Previous",
                            backgroundColor = 0xFF283593.toInt(),
                            action = FocusAction.moveFocus(FocusDirection.PREVIOUS),
                            modifier = RecordingModifier().horizontalWeight(1f).height(40f.dpPx()),
                        )
                        actionButton(
                            label = "Next",
                            backgroundColor = 0xFF283593.toInt(),
                            action = FocusAction.moveFocus(FocusDirection.NEXT),
                            modifier = RecordingModifier().horizontalWeight(1f).height(40f.dpPx()),
                        )
                    }

                    writer.row(
                        RecordingModifier().fillMaxWidth().spacedBy(8f.dpPx()),
                        RowLayout.START,
                        RowLayout.TOP,
                    ) {
                        actionButton(
                            label = "Enter",
                            backgroundColor = 0xFF00695C.toInt(),
                            action = FocusAction.moveFocus(FocusDirection.ENTER),
                            modifier = RecordingModifier().horizontalWeight(1f).height(40f.dpPx()),
                        )
                        actionButton(
                            label = "Exit",
                            backgroundColor = 0xFF00695C.toInt(),
                            action = FocusAction.moveFocus(FocusDirection.EXIT),
                            modifier = RecordingModifier().horizontalWeight(1f).height(40f.dpPx()),
                        )
                    }

                    actionButton(
                        label = "Clear Focus",
                        backgroundColor = 0xFFC62828.toInt(),
                        action = FocusAction.clearFocus(),
                        modifier = RecordingModifier().fillMaxWidth().height(40f.dpPx()),
                    )
                }
            }
            writer
        }

    RemoteProceduralDemo(onDocument = onDocument, writer = rc)
}
