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
import androidx.compose.remote.core.operations.layout.Component
import androidx.compose.remote.core.operations.layout.PropertyKeys
import androidx.compose.remote.core.operations.layout.managers.BoxLayout
import androidx.compose.remote.core.operations.layout.managers.ColumnLayout
import androidx.compose.remote.core.operations.layout.managers.RowLayout
import androidx.compose.remote.core.operations.layout.managers.TextLayout
import androidx.compose.remote.core.operations.layout.modifiers.FocusActionOperation.FocusDirection
import androidx.compose.remote.core.operations.layout.modifiers.ShapeType
import androidx.compose.remote.core.operations.utilities.AnimatedFloatExpression
import androidx.compose.remote.creation.RemoteComposeWriterAndroid
import androidx.compose.remote.creation.actions.FocusAction
import androidx.compose.remote.creation.compose.capture.rememberRemoteCreationDisplayInfo
import androidx.compose.remote.creation.modifiers.RecordingModifier
import androidx.compose.remote.creation.modifiers.RoundedRectShape
import androidx.compose.remote.creation.platform.AndroidxRcPlatformServices
import androidx.compose.remote.integration.demos.common.RemoteProceduralDemo
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember

private const val HIDDEN_FOCUSED_BOX_ID = 201
private const val DISABLED_VISIBLE_BOX_ID = 202
private const val NO_CANDIDATES_CORNER_RADIUS = 24f
private const val NO_CANDIDATES_BUTTON_RADIUS = 16f

@Suppress("RestrictedApiAndroidX")
@Composable
fun PropertyNoFocusCandidatesDemo(onDocument: (CoreDocument) -> Unit = {}) {
    val creationDisplayInfo = rememberRemoteCreationDisplayInfo()
    val rc =
        remember(creationDisplayInfo.width, creationDisplayInfo.height) {
            val sPlatform: RcPlatformServices = AndroidxRcPlatformServices()
            val writer =
                RemoteComposeWriterAndroid(
                    creationDisplayInfo.width.coerceAtLeast(1),
                    creationDisplayInfo.height.coerceAtLeast(1),
                    "PropertyNoFocusCandidatesDemo",
                    CoreDocument.DOCUMENT_API_LEVEL,
                    PROFILE_ANDROIDX or PROFILE_EXPERIMENTAL,
                    sPlatform,
                )

            val goneVisibilityId =
                (writer.addInteger(Component.Visibility.GONE) - 0x100000000L).toInt()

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
                                NO_CANDIDATES_BUTTON_RADIUS,
                                NO_CANDIDATES_BUTTON_RADIUS,
                                NO_CANDIDATES_BUTTON_RADIUS,
                                NO_CANDIDATES_BUTTON_RADIUS,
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
                        32f,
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
                        .background(0xFFF3F4F6.toInt())
                        .padding(28)
                        .spacedBy(20f),
                    ColumnLayout.START,
                    ColumnLayout.TOP,
                ) {
                    val titleId = writer.addText("No Focus Candidates Demo")
                    writer.textComponent(
                        RecordingModifier(),
                        titleId,
                        Color.BLACK,
                        46f,
                        0,
                        700f,
                        null,
                        TextLayout.TEXT_ALIGN_START,
                        0,
                        1,
                    ) {}

                    val subtitleId =
                        writer.addText(
                            "Component 1 has focused=true but visibility=GONE. " +
                                "Component 2 is visible but has can_focus=false."
                        )
                    writer.textComponent(
                        RecordingModifier(),
                        subtitleId,
                        0xFF455A64.toInt(),
                        30f,
                        0,
                        500f,
                        null,
                        TextLayout.TEXT_ALIGN_START,
                        0,
                        3,
                    ) {}

                    // Component 1: focused=true, visibility=GONE (not a valid focus candidate).
                    val hiddenTitleId = writer.addText("Box 1 (GONE, focused=true)")
                    writer.box(
                        RecordingModifier()
                            .componentId(HIDDEN_FOCUSED_BOX_ID)
                            .visibility(goneVisibilityId)
                            .fillMaxWidth()
                            .height(160)
                            .propertyBundle(
                                /* bundleId = */ 1,
                                /* parentBundleId = */ 0,
                                /* propertyIds = */ intArrayOf(PropertyKeys.FOCUSED),
                                /* values = */ intArrayOf(FocusManager.FOCUSED_TRUE),
                            ),
                        BoxLayout.CENTER,
                        BoxLayout.CENTER,
                    ) {
                        writer.addPropertyBundleLookup(
                            PropertyKeys.FOCUSED,
                            FocusManager.FOCUSED_FALSE,
                        )
                        writer.textComponent(
                            RecordingModifier(),
                            hiddenTitleId,
                            Color.BLACK,
                            36f,
                            0,
                            700f,
                            null,
                            TextLayout.TEXT_ALIGN_CENTER,
                            0,
                            1,
                        ) {}
                    }

                    // Component 2: visible, can_focus=false (not a valid focus candidate).
                    val disabledTitleId = writer.addText("Box 2 (visible)")
                    val disabledNoteId = writer.addText("can_focus = false")
                    val focusedBadgeTextId = writer.addText("FOCUSED")
                    writer.box(
                        RecordingModifier()
                            .componentId(DISABLED_VISIBLE_BOX_ID)
                            .fillMaxWidth()
                            .height(240)
                            .propertyBundle(
                                /* bundleId = */ 2,
                                /* parentBundleId = */ 0,
                                /* propertyIds = */ intArrayOf(
                                    PropertyKeys.FOCUSED,
                                    PropertyKeys.CAN_FOCUS,
                                ),
                                /* values = */ intArrayOf(
                                    FocusManager.FOCUSED_FALSE,
                                    FocusManager.CAN_FOCUS_FALSE,
                                ),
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
                        val bgColorId =
                            writer.addColorExpression(
                                0xFFE5E7EB.toInt(),
                                0xFFE3F2FD.toInt(),
                                focusedFloat,
                            )
                        val borderColorId =
                            writer.addColorExpression(
                                0xFF9CA3AF.toInt(),
                                0xFF1565C0.toInt(),
                                focusedFloat,
                            )
                        val borderWidth =
                            writer.floatExpression(
                                focusedFloat,
                                8f,
                                AnimatedFloatExpression.MUL,
                                3f,
                                AnimatedFloatExpression.ADD,
                            )

                        writer.column(
                            RecordingModifier()
                                .fillMaxSize()
                                .clip(
                                    RoundedRectShape(
                                        NO_CANDIDATES_CORNER_RADIUS,
                                        NO_CANDIDATES_CORNER_RADIUS,
                                        NO_CANDIDATES_CORNER_RADIUS,
                                        NO_CANDIDATES_CORNER_RADIUS,
                                    )
                                )
                                .backgroundId(bgColorId)
                                .dynamicBorder(
                                    borderWidth,
                                    NO_CANDIDATES_CORNER_RADIUS,
                                    borderColorId,
                                    ShapeType.ROUNDED_RECTANGLE,
                                )
                                .padding(24)
                                .spacedBy(12f),
                            ColumnLayout.CENTER,
                            ColumnLayout.CENTER,
                        ) {
                            writer.textComponent(
                                RecordingModifier(),
                                disabledTitleId,
                                0xFF6B7280.toInt(),
                                40f,
                                0,
                                700f,
                                null,
                                TextLayout.TEXT_ALIGN_CENTER,
                                0,
                                1,
                            ) {}
                            writer.textComponent(
                                RecordingModifier(),
                                disabledNoteId,
                                0xFF6B7280.toInt(),
                                30f,
                                0,
                                500f,
                                null,
                                TextLayout.TEXT_ALIGN_CENTER,
                                0,
                                1,
                            ) {}
                            writer.box(
                                RecordingModifier()
                                    .visibility((focusedLookup - 0x100000000L).toInt())
                                    .clip(RoundedRectShape(14f, 14f, 14f, 14f))
                                    .background(0xFF1565C0.toInt())
                                    .padding(16, 6, 16, 6),
                                BoxLayout.CENTER,
                                BoxLayout.CENTER,
                            ) {
                                writer.textComponent(
                                    RecordingModifier(),
                                    focusedBadgeTextId,
                                    Color.WHITE,
                                    24f,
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

                    writer.row(
                        RecordingModifier().fillMaxWidth().spacedBy(16f),
                        RowLayout.START,
                        RowLayout.TOP,
                    ) {
                        actionButton(
                            label = "Request Hidden",
                            backgroundColor = 0xFF1565C0.toInt(),
                            action = FocusAction.requestFocus(HIDDEN_FOCUSED_BOX_ID),
                            modifier = RecordingModifier().horizontalWeight(1f).height(96),
                        )
                        actionButton(
                            label = "Request Disabled",
                            backgroundColor = 0xFF1565C0.toInt(),
                            action = FocusAction.requestFocus(DISABLED_VISIBLE_BOX_ID),
                            modifier = RecordingModifier().horizontalWeight(1f).height(96),
                        )
                    }

                    writer.row(
                        RecordingModifier().fillMaxWidth().spacedBy(16f),
                        RowLayout.START,
                        RowLayout.TOP,
                    ) {
                        actionButton(
                            label = "Previous",
                            backgroundColor = 0xFF283593.toInt(),
                            action = FocusAction.moveFocus(FocusDirection.PREVIOUS),
                            modifier = RecordingModifier().horizontalWeight(1f).height(96),
                        )
                        actionButton(
                            label = "Next",
                            backgroundColor = 0xFF283593.toInt(),
                            action = FocusAction.moveFocus(FocusDirection.NEXT),
                            modifier = RecordingModifier().horizontalWeight(1f).height(96),
                        )
                        actionButton(
                            label = "Clear Focus",
                            backgroundColor = 0xFFC62828.toInt(),
                            action = FocusAction.clearFocus(),
                            modifier = RecordingModifier().horizontalWeight(1f).height(96),
                        )
                    }
                }
            }
            writer
        }

    RemoteProceduralDemo(onDocument = onDocument, writer = rc)
}
