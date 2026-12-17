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
import androidx.compose.remote.core.operations.Header
import androidx.compose.remote.core.operations.TextFromFloat
import androidx.compose.remote.core.operations.layout.PropertyBundleListenerOperation
import androidx.compose.remote.core.operations.layout.PropertyKeys
import androidx.compose.remote.core.operations.layout.managers.BoxLayout
import androidx.compose.remote.core.operations.layout.managers.ColumnLayout
import androidx.compose.remote.core.operations.layout.managers.TextLayout
import androidx.compose.remote.creation.Rc
import androidx.compose.remote.creation.RemoteComposeWriter
import androidx.compose.remote.creation.RemoteComposeWriterAndroid
import androidx.compose.remote.creation.actions.ValueIntegerExpressionChange
import androidx.compose.remote.creation.compose.capture.rememberRemoteCreationDisplayInfo
import androidx.compose.remote.creation.modifiers.RecordingModifier
import androidx.compose.remote.creation.platform.AndroidxRcPlatformServices
import androidx.compose.remote.integration.demos.common.RemoteProceduralDemo
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember

/**
 * Demo for listening to the pressed property of a component. It shows one box in the center of the
 * screen that can be pressed. The box is blue, and fades to red while it is pressed.
 *
 * The click modifier keeps its pressed state in the property bundle of the box. A property bundle
 * listener runs a [ValueIntegerExpressionChange] action on each change to increment a counter
 * displayed below the box. Because [PropertyKeys.PROPERTY_PRESSED] starts at 0 and alternates on
 * every change, `changeCountId % 2` tracks the pressed state (0 or 1) and drives the background
 * color fade.
 *
 * The document turns on the unified pointer input, so the click is handled by the new click
 * modifier.
 */
@Suppress("RestrictedApiAndroidX")
@Composable
fun PropertyListenPressedDemo(onDocument: (CoreDocument) -> Unit = {}) {
    val creationDisplayInfo = rememberRemoteCreationDisplayInfo()
    val rc =
        remember(creationDisplayInfo.width, creationDisplayInfo.height) {
            val sPlatform: RcPlatformServices = AndroidxRcPlatformServices()
            val writer =
                RemoteComposeWriterAndroid(
                    sPlatform,
                    CoreDocument.DOCUMENT_API_LEVEL,
                    RemoteComposeWriter.HTag(
                        Header.DOC_WIDTH,
                        creationDisplayInfo.width.coerceAtLeast(1),
                    ),
                    RemoteComposeWriter.HTag(
                        Header.DOC_HEIGHT,
                        creationDisplayInfo.height.coerceAtLeast(1),
                    ),
                    RemoteComposeWriter.HTag(
                        Header.DOC_CONTENT_DESCRIPTION,
                        "PropertyListenPressedDemo",
                    ),
                    RemoteComposeWriter.HTag(
                        Header.DOC_PROFILES,
                        PROFILE_ANDROIDX or PROFILE_EXPERIMENTAL,
                    ),
                    RemoteComposeWriter.HTag(Header.FEATURE_UNIFIED_POINTER_INPUT, 1),
                )

            // Counter incremented by the listener's action every time the pressed property changes.
            val changeCountId = writer.addInteger(0)
            val nextChangeCountId =
                writer.integerExpression(changeCountId, 1L, Rc.IntegerExpression.L_ADD)
            val intFormatFlags = TextFromFloat.PAD_PRE_NONE or TextFromFloat.PAD_AFTER_NONE
            val countTextId =
                writer.createTextFromFloat(writer.asFloatId(changeCountId), 6, 0, intFormatFlags)
            val countLabelId = writer.textMerge(writer.addText("Pressed changes: "), countTextId)

            // PROPERTY_PRESSED starts at 0 and flips on every change (0 -> 1 on press, 1 -> 0 on
            // release), so changeCountId % 2 is 1 while the box is pressed and 0 otherwise.
            val pressedId = writer.integerExpression(changeCountId, 2L, Rc.IntegerExpression.L_MOD)
            // Follows pressedId, but takes a moment to get there, so the color fades.
            val pressedAmount =
                writer.floatExpression(
                    floatArrayOf(writer.asFloatId(pressedId)),
                    writer.anim(0.2f),
                )
            // Blue when the amount is 0, red when it is 1.
            val colorId = writer.addColorExpression(Color.BLUE, Color.RED, pressedAmount)

            writer.root {
                writer.column(
                    RecordingModifier().fillMaxSize().background(0xFFF3F4F6.toInt()).spacedBy(32f),
                    ColumnLayout.CENTER,
                    ColumnLayout.CENTER,
                ) {
                    writer.box(
                        RecordingModifier()
                            .size(400)
                            .backgroundId(colorId)
                            .onClick()
                            .propertyListener(
                                PropertyBundleListenerOperation.SELF_COMPONENT_ID,
                                PropertyKeys.PROPERTY_PRESSED,
                                ValueIntegerExpressionChange(changeCountId, nextChangeCountId),
                            ),
                        BoxLayout.CENTER,
                        BoxLayout.CENTER,
                    ) {
                        val labelId = writer.addText("Press Me")
                        writer.textComponent(
                            RecordingModifier(),
                            labelId,
                            Color.WHITE,
                            48f,
                            0,
                            600f,
                            null,
                            TextLayout.TEXT_ALIGN_CENTER,
                            0,
                            1,
                        ) {}
                    }
                    writer.textComponent(
                        RecordingModifier(),
                        countLabelId,
                        Color.BLACK,
                        44f,
                        0,
                        600f,
                        null,
                        TextLayout.TEXT_ALIGN_CENTER,
                        0,
                        1,
                    ) {}
                }
            }
            writer
        }

    RemoteProceduralDemo(onDocument = onDocument, writer = rc)
}
