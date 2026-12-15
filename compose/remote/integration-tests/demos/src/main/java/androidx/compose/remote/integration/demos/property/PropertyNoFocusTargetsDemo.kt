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

private const val NO_TARGETS_BOX_1_ID = 101
private const val NO_TARGETS_BOX_2_ID = 102
private const val NO_TARGETS_CORNER_RADIUS = 24f
private const val NO_TARGETS_BUTTON_RADIUS = 16f

@Suppress("RestrictedApiAndroidX")
@Composable
fun PropertyNoFocusTargetsDemo(onDocument: (CoreDocument) -> Unit = {}) {
    val creationDisplayInfo = rememberRemoteCreationDisplayInfo()
    val rc =
        remember(creationDisplayInfo.width, creationDisplayInfo.height) {
            val sPlatform: RcPlatformServices = AndroidxRcPlatformServices()
            val writer =
                RemoteComposeWriterAndroid(
                    creationDisplayInfo.width.coerceAtLeast(1),
                    creationDisplayInfo.height.coerceAtLeast(1),
                    "PropertyNoFocusTargetsDemo",
                    CoreDocument.DOCUMENT_API_LEVEL,
                    PROFILE_ANDROIDX or PROFILE_EXPERIMENTAL,
                    sPlatform,
                )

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
                                NO_TARGETS_BUTTON_RADIUS,
                                NO_TARGETS_BUTTON_RADIUS,
                                NO_TARGETS_BUTTON_RADIUS,
                                NO_TARGETS_BUTTON_RADIUS,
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

            fun plainBox(componentId: Int, title: String, note: String) {
                val titleId = writer.addText(title)
                val noteId = writer.addText(note)
                writer.column(
                    RecordingModifier()
                        .componentId(componentId)
                        .fillMaxWidth()
                        .height(220)
                        .clip(
                            RoundedRectShape(
                                NO_TARGETS_CORNER_RADIUS,
                                NO_TARGETS_CORNER_RADIUS,
                                NO_TARGETS_CORNER_RADIUS,
                                NO_TARGETS_CORNER_RADIUS,
                            )
                        )
                        .background(Color.WHITE)
                        .border(
                            3f,
                            NO_TARGETS_CORNER_RADIUS,
                            0xFFB0BEC5.toInt(),
                            ShapeType.ROUNDED_RECTANGLE,
                        )
                        .padding(24)
                        .spacedBy(12f),
                    ColumnLayout.CENTER,
                    ColumnLayout.CENTER,
                ) {
                    writer.textComponent(
                        RecordingModifier(),
                        titleId,
                        0xFF1F2937.toInt(),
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
                        noteId,
                        0xFF546E7A.toInt(),
                        30f,
                        0,
                        500f,
                        null,
                        TextLayout.TEXT_ALIGN_CENTER,
                        0,
                        2,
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
                    val titleId = writer.addText("No Focus Targets Demo")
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
                            "No component defines PropertyKeys.FOCUSED. Focus actions and " +
                                "keyboard navigation should be no-ops."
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

                    plainBox(
                        componentId = NO_TARGETS_BOX_1_ID,
                        title = "Box 1",
                        note = "No focused property",
                    )
                    plainBox(
                        componentId = NO_TARGETS_BOX_2_ID,
                        title = "Box 2",
                        note = "No focused property",
                    )

                    writer.row(
                        RecordingModifier().fillMaxWidth().spacedBy(16f),
                        RowLayout.START,
                        RowLayout.TOP,
                    ) {
                        actionButton(
                            label = "Request Box 1",
                            backgroundColor = 0xFF1565C0.toInt(),
                            action = FocusAction.requestFocus(NO_TARGETS_BOX_1_ID),
                            modifier = RecordingModifier().horizontalWeight(1f).height(96),
                        )
                        actionButton(
                            label = "Request Box 2",
                            backgroundColor = 0xFF1565C0.toInt(),
                            action = FocusAction.requestFocus(NO_TARGETS_BOX_2_ID),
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
