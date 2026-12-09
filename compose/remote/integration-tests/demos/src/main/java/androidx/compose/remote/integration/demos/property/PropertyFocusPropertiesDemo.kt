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
import androidx.collection.intSetOf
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
import androidx.compose.remote.core.operations.layout.modifiers.ShapeType
import androidx.compose.remote.core.operations.utilities.AnimatedFloatExpression
import androidx.compose.remote.creation.RemoteComposeWriterAndroid
import androidx.compose.remote.creation.compose.capture.rememberRemoteCreationDisplayInfo
import androidx.compose.remote.creation.modifiers.RecordingModifier
import androidx.compose.remote.creation.modifiers.RoundedRectShape
import androidx.compose.remote.creation.platform.AndroidxRcPlatformServices
import androidx.compose.remote.integration.demos.common.RemoteProceduralDemo
import androidx.compose.remote.integration.demos.settings.LocalPlayerType
import androidx.compose.remote.integration.demos.settings.PLAYER_TYPE_JAVA
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity

private const val GRID_SIZE = 3
private const val CENTER_BOX_NUMBER = 5
private val DISABLED_BOX_NUMBERS = intSetOf(3, 7)
private const val BOX_ID_BASE = 100
private const val CORNER_RADIUS_DP = 12f
private const val BACKGROUND_COLOR = 0xFFF3F4F6.toInt()

private fun boxComponentId(boxNumber: Int): Int = BOX_ID_BASE + boxNumber

@Suppress("RestrictedApiAndroidX")
@Composable
fun PropertyFocusPropertiesDemo(onDocument: (CoreDocument) -> Unit = {}) {
    val creationDisplayInfo = rememberRemoteCreationDisplayInfo()
    val density = LocalDensity.current.density

    val rc =
        remember(creationDisplayInfo.width, creationDisplayInfo.height, density) {
            fun Float.dpPx(): Float = this * density

            val sPlatform: RcPlatformServices = AndroidxRcPlatformServices()
            val writer =
                RemoteComposeWriterAndroid(
                    creationDisplayInfo.width.coerceAtLeast(1),
                    creationDisplayInfo.height.coerceAtLeast(1),
                    "PropertyFocusPropertiesDemo",
                    CoreDocument.DOCUMENT_API_LEVEL,
                    PROFILE_ANDROIDX or PROFILE_EXPERIMENTAL,
                    sPlatform,
                )

            val cornerRadiusPx = CORNER_RADIUS_DP.dpPx()

            writer.root {
                writer.column(
                    RecordingModifier()
                        .fillMaxSize()
                        .background(BACKGROUND_COLOR)
                        .padding(16f.dpPx())
                        .spacedBy(12f.dpPx()),
                    ColumnLayout.START,
                    ColumnLayout.TOP,
                ) {
                    val titleId = writer.addText("Focus Properties Demo")
                    writer.textComponent(
                        RecordingModifier(),
                        titleId,
                        Color.BLACK,
                        20f.dpPx(),
                        0,
                        700f,
                        null,
                        TextLayout.TEXT_ALIGN_START,
                        0,
                        1,
                    ) {}

                    val subtitleId =
                        writer.addText(
                            "Box 5 has inverted directions (Left→6, Right→4, Up→8, Down→2, " +
                                "Next→4, Prev→6). Boxes 3 and 7 have canFocus = 0."
                        )
                    writer.textComponent(
                        RecordingModifier(),
                        subtitleId,
                        0xFF455A64.toInt(),
                        14f.dpPx(),
                        0,
                        500f,
                        null,
                        TextLayout.TEXT_ALIGN_START,
                        0,
                        3,
                    ) {}

                    val focusedBadgeTextId = writer.addText("FOCUSED")
                    val invertedLabelId = writer.addText("INVERTED")
                    val disabledLabelId = writer.addText("canFocus = 0")

                    for (row in 0 until GRID_SIZE) {
                        writer.row(
                            RecordingModifier().fillMaxWidth().spacedBy(12f.dpPx()),
                            RowLayout.START,
                            RowLayout.TOP,
                        ) {
                            for (col in 0 until GRID_SIZE) {
                                val boxNumber = row * GRID_SIZE + col + 1
                                val isCenter = boxNumber == CENTER_BOX_NUMBER
                                val isDisabled = boxNumber in DISABLED_BOX_NUMBERS
                                val boxLabelId = writer.addText("Box $boxNumber")

                                val propertyIds: IntArray
                                val propertyValues: IntArray
                                when {
                                    isCenter -> {
                                        propertyIds =
                                            intArrayOf(
                                                PropertyKeys.FOCUSED,
                                                PropertyKeys.CAN_FOCUS,
                                                PropertyKeys.FOCUS_NEXT_ID,
                                                PropertyKeys.FOCUS_PREVIOUS_ID,
                                                PropertyKeys.FOCUS_LEFT_ID,
                                                PropertyKeys.FOCUS_RIGHT_ID,
                                                PropertyKeys.FOCUS_UP_ID,
                                                PropertyKeys.FOCUS_DOWN_ID,
                                            )
                                        propertyValues =
                                            intArrayOf(
                                                FocusManager.FOCUSED_FALSE,
                                                FocusManager.CAN_FOCUS_TRUE,
                                                boxComponentId(4),
                                                boxComponentId(6),
                                                boxComponentId(6),
                                                boxComponentId(4),
                                                boxComponentId(8),
                                                boxComponentId(2),
                                            )
                                    }
                                    isDisabled -> {
                                        propertyIds =
                                            intArrayOf(PropertyKeys.FOCUSED, PropertyKeys.CAN_FOCUS)
                                        propertyValues =
                                            intArrayOf(
                                                FocusManager.FOCUSED_FALSE,
                                                FocusManager.CAN_FOCUS_FALSE,
                                            )
                                    }
                                    else -> {
                                        propertyIds = intArrayOf(PropertyKeys.FOCUSED)
                                        propertyValues = intArrayOf(FocusManager.FOCUSED_FALSE)
                                    }
                                }

                                writer.box(
                                    RecordingModifier()
                                        .componentId(boxComponentId(boxNumber))
                                        .horizontalWeight(1f)
                                        .height(96f.dpPx())
                                        .propertyBundle(
                                            /* bundleId = */ boxNumber,
                                            /* parentBundleId = */ 0,
                                            /* propertyIds = */ propertyIds,
                                            /* values = */ propertyValues,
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
                                    val unfocusedBg =
                                        when {
                                            isDisabled -> 0xFFE5E7EB.toInt()
                                            isCenter -> 0xFFFFF8E1.toInt()
                                            else -> 0xFFFFFFFF.toInt()
                                        }
                                    val unfocusedBorder =
                                        when {
                                            isDisabled -> 0xFF9CA3AF.toInt()
                                            isCenter -> 0xFFF59E0B.toInt()
                                            else -> 0xFFB0BEC5.toInt()
                                        }
                                    val bgColorId =
                                        writer.addColorExpression(
                                            unfocusedBg,
                                            0xFFE3F2FD.toInt(),
                                            focusedFloat,
                                        )
                                    val borderColorId =
                                        writer.addColorExpression(
                                            unfocusedBorder,
                                            0xFF1565C0.toInt(),
                                            focusedFloat,
                                        )
                                    val borderWidth =
                                        writer.floatExpression(
                                            focusedFloat,
                                            3f.dpPx(),
                                            AnimatedFloatExpression.MUL,
                                            1.5f.dpPx(),
                                            AnimatedFloatExpression.ADD,
                                        )

                                    writer.column(
                                        RecordingModifier()
                                            .fillMaxSize()
                                            .clip(
                                                RoundedRectShape(
                                                    cornerRadiusPx,
                                                    cornerRadiusPx,
                                                    cornerRadiusPx,
                                                    cornerRadiusPx,
                                                )
                                            )
                                            .backgroundId(bgColorId)
                                            .dynamicBorder(
                                                borderWidth,
                                                cornerRadiusPx,
                                                borderColorId,
                                                ShapeType.ROUNDED_RECTANGLE,
                                            )
                                            .padding(8f.dpPx())
                                            .spacedBy(4f.dpPx()),
                                        ColumnLayout.CENTER,
                                        ColumnLayout.CENTER,
                                    ) {
                                        writer.textComponent(
                                            RecordingModifier(),
                                            boxLabelId,
                                            if (isDisabled) {
                                                0xFF6B7280.toInt()
                                            } else {
                                                0xFF1F2937.toInt()
                                            },
                                            16f.dpPx(),
                                            0,
                                            700f,
                                            null,
                                            TextLayout.TEXT_ALIGN_CENTER,
                                            0,
                                            1,
                                        ) {}

                                        if (isCenter || isDisabled) {
                                            writer.textComponent(
                                                RecordingModifier(),
                                                if (isCenter) {
                                                    invertedLabelId
                                                } else {
                                                    disabledLabelId
                                                },
                                                if (isCenter) {
                                                    0xFFB45309.toInt()
                                                } else {
                                                    0xFF6B7280.toInt()
                                                },
                                                11f.dpPx(),
                                                0,
                                                600f,
                                                null,
                                                TextLayout.TEXT_ALIGN_CENTER,
                                                0,
                                                1,
                                            ) {}
                                        }

                                        // Component.Visibility.VISIBLE == 1 and GONE == 0, matching
                                        // FocusManager.FOCUSED_TRUE / FOCUSED_FALSE.
                                        val badgeRadiusPx = 6f.dpPx()
                                        writer.box(
                                            RecordingModifier()
                                                .visibility((focusedLookup - 0x100000000L).toInt())
                                                .clip(
                                                    RoundedRectShape(
                                                        badgeRadiusPx,
                                                        badgeRadiusPx,
                                                        badgeRadiusPx,
                                                        badgeRadiusPx,
                                                    )
                                                )
                                                .background(0xFF1565C0.toInt())
                                                .padding(
                                                    6f.dpPx(),
                                                    2f.dpPx(),
                                                    6f.dpPx(),
                                                    2f.dpPx(),
                                                ),
                                            BoxLayout.CENTER,
                                            BoxLayout.CENTER,
                                        ) {
                                            writer.textComponent(
                                                RecordingModifier(),
                                                focusedBadgeTextId,
                                                Color.WHITE,
                                                10f.dpPx(),
                                                0,
                                                700f,
                                                null,
                                                TextLayout.TEXT_ALIGN_CENTER,
                                                0,
                                                1,
                                            ) {}
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            writer
        }

    // FocusManager key navigation is wired through RemoteComposeView (View player).
    CompositionLocalProvider(LocalPlayerType provides PLAYER_TYPE_JAVA) {
        RemoteProceduralDemo(onDocument = onDocument, writer = rc)
    }
}
