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
import androidx.compose.remote.core.operations.Utils
import androidx.compose.remote.core.operations.layout.PropertyKeys
import androidx.compose.remote.core.operations.layout.managers.BoxLayout
import androidx.compose.remote.core.operations.layout.managers.ColumnLayout
import androidx.compose.remote.core.operations.utilities.AnimatedFloatExpression
import androidx.compose.remote.creation.RemoteComposeWriter
import androidx.compose.remote.creation.RemoteComposeWriterAndroid
import androidx.compose.remote.creation.actions.ValueFloatExpressionChange
import androidx.compose.remote.creation.compose.capture.rememberRemoteCreationDisplayInfo
import androidx.compose.remote.creation.modifiers.RecordingModifier
import androidx.compose.remote.creation.platform.AndroidxRcPlatformServices
import androidx.compose.remote.integration.demos.common.RemoteProceduralDemo
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember

@Suppress("RestrictedApiAndroidX")
@Composable
fun PropertyListenDemo(onDocument: (CoreDocument) -> Unit = {}) {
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
                        "PropertyFocusDemo",
                    ),
                    RemoteComposeWriter.HTag(
                        Header.DOC_PROFILES,
                        PROFILE_ANDROIDX or PROFILE_EXPERIMENTAL,
                    ),
                    RemoteComposeWriter.HTag(Header.FEATURE_UNIFIED_POINTER_INPUT, 1),
                )

            val boxId = 123
            val boxPressedProperty =
                writer.floatExpression(
                    boxId.toFloat(),
                    PropertyKeys.PROPERTY_PRESSED.toFloat(),
                    0f,
                    AnimatedFloatExpression.P_DEREF,
                )

            val backgroundColorState = writer.addFloatConstant(0f)
            val backgroundColorId =
                writer.addColorExpression(
                    Color.RED,
                    Color.BLUE,
                    backgroundColorState,
                )

            writer.root {
                writer.column(
                    RecordingModifier()
                        .fillMaxSize()
                        .background(0xFFF3F4F6.toInt())
                        .padding(32)
                        .spacedBy(24f),
                    ColumnLayout.START,
                    ColumnLayout.TOP,
                ) {
                    writer.box(
                        RecordingModifier()
                            .componentId(boxId)
                            .size(200)
                            .backgroundId(backgroundColorId)
                            .onClick(),
                        BoxLayout.START,
                        BoxLayout.TOP,
                    ) {
                        writer.addPropertyBundleListener(
                            PropertyKeys.PROPERTY_PRESSED,
                            ValueFloatExpressionChange(
                                Utils.idFromNan(backgroundColorState),
                                Utils.idFromNan(boxPressedProperty),
                            ),
                        )
                    }
                }
            }

            writer
        }

    RemoteProceduralDemo(onDocument = onDocument, writer = rc)
}
