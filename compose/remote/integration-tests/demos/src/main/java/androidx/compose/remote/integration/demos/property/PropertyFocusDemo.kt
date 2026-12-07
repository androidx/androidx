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

private const val GRID_ROWS = 3
private const val GRID_COLS = 2
private const val CORNER_RADIUS = 28f

@Suppress("RestrictedApiAndroidX")
@Composable
fun PropertyFocusDemo(onDocument: (CoreDocument) -> Unit = {}) {
    val creationDisplayInfo = rememberRemoteCreationDisplayInfo()
    val rc =
        remember(creationDisplayInfo.width, creationDisplayInfo.height) {
            val sPlatform: RcPlatformServices = AndroidxRcPlatformServices()
            val writer =
                RemoteComposeWriterAndroid(
                    creationDisplayInfo.width.coerceAtLeast(1),
                    creationDisplayInfo.height.coerceAtLeast(1),
                    "PropertyFocusDemo",
                    CoreDocument.DOCUMENT_API_LEVEL,
                    PROFILE_ANDROIDX or PROFILE_EXPERIMENTAL,
                    sPlatform,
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
                    val titleId = writer.addText("Focus System Demo")
                    writer.textComponent(
                        RecordingModifier(),
                        titleId,
                        Color.BLACK,
                        50f,
                        0,
                        700f,
                        null,
                        TextLayout.TEXT_ALIGN_START,
                        0,
                        1,
                    ) {}

                    val subtitleId =
                        writer.addText("Use TAB, Shift+TAB, or arrow keys to move focus")
                    writer.textComponent(
                        RecordingModifier(),
                        subtitleId,
                        0xFF455A64.toInt(),
                        34f,
                        0,
                        500f,
                        null,
                        TextLayout.TEXT_ALIGN_START,
                        0,
                        2,
                    ) {}

                    val focusedBadgeTextId = writer.addText("FOCUSED")
                    var itemIndex = 0

                    for (row in 0 until GRID_ROWS) {
                        writer.row(
                            RecordingModifier().fillMaxWidth().spacedBy(24f),
                            RowLayout.START,
                            RowLayout.TOP,
                        ) {
                            for (col in 0 until GRID_COLS) {
                                val index = itemIndex++
                                val boxLabelId = writer.addText("Box ${index + 1}")

                                writer.box(
                                    RecordingModifier()
                                        .horizontalWeight(1f)
                                        .height(240)
                                        .propertyBundle(
                                            /* bundleId = */ index + 1,
                                            /* parentBundleId = */ 0,
                                            /* propertyIds = */ intArrayOf(PropertyKeys.FOCUSED),
                                            /* values = */ intArrayOf(0),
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
                                            0xFFFFFFFF.toInt(),
                                            0xFFE3F2FD.toInt(),
                                            focusedFloat,
                                        )
                                    val borderColorId =
                                        writer.addColorExpression(
                                            0xFFB0BEC5.toInt(),
                                            0xFF1565C0.toInt(),
                                            focusedFloat,
                                        )
                                    val borderWidth =
                                        writer.floatExpression(
                                            focusedFloat,
                                            10f,
                                            AnimatedFloatExpression.MUL,
                                            3f,
                                            AnimatedFloatExpression.ADD,
                                        )

                                    writer.column(
                                        RecordingModifier()
                                            .fillMaxSize()
                                            .clip(
                                                RoundedRectShape(
                                                    CORNER_RADIUS,
                                                    CORNER_RADIUS,
                                                    CORNER_RADIUS,
                                                    CORNER_RADIUS,
                                                )
                                            )
                                            .backgroundId(bgColorId)
                                            .dynamicBorder(
                                                borderWidth,
                                                CORNER_RADIUS,
                                                borderColorId,
                                                ShapeType.ROUNDED_RECTANGLE,
                                            )
                                            .padding(24)
                                            .spacedBy(16f),
                                        ColumnLayout.CENTER,
                                        ColumnLayout.CENTER,
                                    ) {
                                        writer.textComponent(
                                            RecordingModifier(),
                                            boxLabelId,
                                            0xFF1F2937.toInt(),
                                            40f,
                                            0,
                                            700f,
                                            null,
                                            TextLayout.TEXT_ALIGN_CENTER,
                                            0,
                                            1,
                                        ) {}

                                        // Component.Visibility.VISIBLE == 1 and GONE == 0, matching
                                        // FocusManager.FOCUSED_TRUE / FOCUSED_FALSE.
                                        writer.box(
                                            RecordingModifier()
                                                .visibility((focusedLookup - 0x100000000L).toInt())
                                                .clip(RoundedRectShape(16f, 16f, 16f, 16f))
                                                .background(0xFF1565C0.toInt())
                                                .padding(20, 8, 20, 8),
                                            BoxLayout.CENTER,
                                            BoxLayout.CENTER,
                                        ) {
                                            writer.textComponent(
                                                RecordingModifier(),
                                                focusedBadgeTextId,
                                                Color.WHITE,
                                                26f,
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
