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
import android.graphics.Paint
import androidx.compose.remote.core.CoreDocument
import androidx.compose.remote.core.RcPlatformServices
import androidx.compose.remote.core.RcProfiles.PROFILE_ANDROIDX
import androidx.compose.remote.core.RcProfiles.PROFILE_EXPERIMENTAL
import androidx.compose.remote.core.operations.TextFromFloat
import androidx.compose.remote.core.operations.layout.Component
import androidx.compose.remote.core.operations.layout.managers.BoxLayout
import androidx.compose.remote.core.operations.layout.managers.ColumnLayout
import androidx.compose.remote.core.operations.layout.managers.TextLayout
import androidx.compose.remote.creation.RemoteComposeWriterAndroid
import androidx.compose.remote.creation.compose.capture.rememberRemoteCreationDisplayInfo
import androidx.compose.remote.creation.drawWithContent
import androidx.compose.remote.creation.modifiers.RecordingModifier
import androidx.compose.remote.creation.platform.AndroidxRcPlatformServices
import androidx.compose.remote.integration.demos.common.RemoteProceduralDemo
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember

private const val PROP_WIDTH = 1
private const val PROP_HEIGHT = 2
private const val PROP_PADDING = 3
private const val PROP_VISIBLE = 4
private const val PROP_CORNER_RADIUS = 5
private const val PROP_STROKE_WIDTH = 6
private const val PROP_BADGE_RADIUS = 7

@Suppress("RestrictedApiAndroidX")
@Composable
fun PropertySimpleDemo(onDocument: (CoreDocument) -> Unit = {}) {
    val creationDisplayInfo = rememberRemoteCreationDisplayInfo()
    val rc =
        remember(creationDisplayInfo.width, creationDisplayInfo.height) {
            val sPlatform: RcPlatformServices = AndroidxRcPlatformServices()
            val writer =
                RemoteComposeWriterAndroid(
                    creationDisplayInfo.width.coerceAtLeast(1),
                    creationDisplayInfo.height.coerceAtLeast(1),
                    "PropertySimpleDemo",
                    CoreDocument.DOCUMENT_API_LEVEL,
                    PROFILE_ANDROIDX or PROFILE_EXPERIMENTAL,
                    sPlatform,
                )

            val intFormatFlags = TextFromFloat.PAD_PRE_NONE or TextFromFloat.PAD_AFTER_NONE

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
                    val titleId = writer.addText("PropertyBundle Lookup Demo")
                    writer.textComponent(
                        RecordingModifier(),
                        titleId,
                        Color.BLACK,
                        52f,
                        0,
                        700f,
                        null,
                        TextLayout.TEXT_ALIGN_START,
                        0,
                        1,
                    ) {}

                    // 1. Lookup properties attached to the same component's PropertyBundle
                    val selfWidth = writer.nextId()
                    val selfHeight = writer.nextId()
                    val selfPadding = writer.nextId()
                    writer.box(
                        RecordingModifier()
                            .propertyBundle(
                                /* bundleId = */ 1,
                                /* parentBundleId = */ 0,
                                /* propertyIds = */ intArrayOf(
                                    PROP_WIDTH,
                                    PROP_HEIGHT,
                                    PROP_PADDING,
                                ),
                                /* values = */ intArrayOf(680, 160, 28),
                            )
                            .width(writer.asFloatId(selfWidth.toLong()))
                            .height(writer.asFloatId(selfHeight.toLong()))
                            .background(0xFF1E88E5.toInt())
                            .padding(writer.asFloatId(selfPadding.toLong())),
                        BoxLayout.START,
                        BoxLayout.CENTER,
                    ) {
                        writer.addPropertyBundleLookupOperation(selfWidth, PROP_WIDTH, 200)
                        writer.addPropertyBundleLookupOperation(selfHeight, PROP_HEIGHT, 80)
                        writer.addPropertyBundleLookupOperation(selfPadding, PROP_PADDING, 8)
                        val selfLabelId =
                            writer.textMerge(
                                writer.textMerge(
                                    writer.addText("Self bundle: "),
                                    writer.createTextFromFloat(
                                        writer.asFloatId(selfWidth.toLong()),
                                        6,
                                        0,
                                        intFormatFlags,
                                    ),
                                ),
                                writer.textMerge(
                                    writer.addText(" x "),
                                    writer.createTextFromFloat(
                                        writer.asFloatId(selfHeight.toLong()),
                                        6,
                                        0,
                                        intFormatFlags,
                                    ),
                                ),
                            )
                        writer.textComponent(
                            RecordingModifier(),
                            selfLabelId,
                            Color.WHITE,
                            38f,
                            0,
                            500f,
                            null,
                            TextLayout.TEXT_ALIGN_START,
                            0,
                            1,
                        ) {}
                    }

                    // 2. Child box looking up parent's PropertyBundle (explicit componentId) +
                    // defaultValue fallback when PROP_HEIGHT is absent
                    val parentComponentId = 10
                    writer.column(
                        RecordingModifier()
                            .componentId(parentComponentId)
                            .propertyBundle(
                                /* bundleId = */ 2,
                                /* parentBundleId = */ 0,
                                /* propertyIds = */ intArrayOf(PROP_WIDTH),
                                /* values = */ intArrayOf(580),
                            ),
                        ColumnLayout.START,
                        ColumnLayout.TOP,
                    ) {
                        val inheritedWidth =
                            writer.addPropertyBundleLookup(parentComponentId, PROP_WIDTH, 200)
                        val fallbackHeight =
                            writer.addPropertyBundleLookup(parentComponentId, PROP_HEIGHT, 140)
                        val parentLabelId =
                            writer.textMerge(
                                writer.textMerge(
                                    writer.addText("Parent width="),
                                    writer.createTextFromFloat(
                                        writer.asFloatId(inheritedWidth),
                                        6,
                                        0,
                                        intFormatFlags,
                                    ),
                                ),
                                writer.textMerge(
                                    writer.addText(", default h="),
                                    writer.createTextFromFloat(
                                        writer.asFloatId(fallbackHeight),
                                        6,
                                        0,
                                        intFormatFlags,
                                    ),
                                ),
                            )
                        writer.box(
                            RecordingModifier()
                                .width(writer.asFloatId(inheritedWidth))
                                .height(writer.asFloatId(fallbackHeight))
                                .background(0xFF2E7D32.toInt())
                                .padding(24),
                            BoxLayout.START,
                            BoxLayout.CENTER,
                        ) {
                            writer.textComponent(
                                RecordingModifier(),
                                parentLabelId,
                                Color.WHITE,
                                36f,
                                0,
                                500f,
                                null,
                                TextLayout.TEXT_ALIGN_START,
                                0,
                                1,
                            ) {}
                        }
                    }

                    // 3. Component visibility controlled via addPropertyBundleLookupOperation
                    val visibleFlag = writer.nextId()
                    val visibleTextId =
                        writer.addText("Visible via bundle (PROP_VISIBLE = VISIBLE)")
                    writer.box(
                        RecordingModifier()
                            .propertyBundle(
                                /* bundleId = */ 3,
                                /* parentBundleId = */ 0,
                                /* propertyIds = */ intArrayOf(PROP_VISIBLE),
                                /* values = */ intArrayOf(Component.Visibility.VISIBLE),
                            )
                            .visibility(visibleFlag)
                            .background(0xFF6A1B9A.toInt())
                            .padding(24),
                        BoxLayout.START,
                        BoxLayout.CENTER,
                    ) {
                        writer.addPropertyBundleLookupOperation(
                            visibleFlag,
                            PROP_VISIBLE,
                            Component.Visibility.GONE,
                        )
                        writer.textComponent(
                            RecordingModifier(),
                            visibleTextId,
                            Color.WHITE,
                            36f,
                            0,
                            500f,
                            null,
                            TextLayout.TEXT_ALIGN_START,
                            0,
                            1,
                        ) {}
                    }

                    val hiddenFlag = writer.nextId()
                    val hiddenTextId = writer.addText("Hidden via bundle (should not appear)")
                    writer.box(
                        RecordingModifier()
                            .propertyBundle(
                                /* bundleId = */ 4,
                                /* parentBundleId = */ 0,
                                /* propertyIds = */ intArrayOf(PROP_VISIBLE),
                                /* values = */ intArrayOf(Component.Visibility.GONE),
                            )
                            .visibility(hiddenFlag)
                            .background(0xFFC62828.toInt())
                            .padding(24),
                        BoxLayout.START,
                        BoxLayout.CENTER,
                    ) {
                        writer.addPropertyBundleLookupOperation(
                            hiddenFlag,
                            PROP_VISIBLE,
                            Component.Visibility.VISIBLE,
                        )
                        writer.textComponent(
                            RecordingModifier(),
                            hiddenTextId,
                            Color.WHITE,
                            36f,
                            0,
                            500f,
                            null,
                            TextLayout.TEXT_ALIGN_START,
                            0,
                            1,
                        ) {}
                    }

                    // 4. Custom drawing with drawWithContent driven by PropertyBundle properties
                    val cornerRadius = writer.nextId()
                    val strokeWidth = writer.nextId()
                    val badgeRadius = writer.nextId()
                    writer.box(
                        RecordingModifier()
                            .propertyBundle(
                                /* bundleId = */ 5,
                                /* parentBundleId = */ 0,
                                /* propertyIds = */ intArrayOf(
                                    PROP_CORNER_RADIUS,
                                    PROP_STROKE_WIDTH,
                                    PROP_BADGE_RADIUS,
                                ),
                                /* values = */ intArrayOf(32, 10, 24),
                            )
                            .fillMaxWidth()
                            .height(170)
                            .drawWithContent(
                                onDraw = {
                                    val w = ComponentWidth()
                                    val h = ComponentHeight()
                                    val cornerRadiusFloat = asFloatId(cornerRadius.toLong())
                                    val strokeWidthFloat = asFloatId(strokeWidth.toLong())
                                    val badgeRadiusFloat = asFloatId(badgeRadius.toLong())
                                    val halfStroke = (rf(strokeWidthFloat) / 2f).flush()
                                    val badge = rf(badgeRadiusFloat)

                                    // Background rounded card using PROP_CORNER_RADIUS
                                    writer.painter
                                        .setAntiAlias(true)
                                        .setColor(0xFFFFF3E0.toInt())
                                        .setStyle(Paint.Style.FILL)
                                        .commit()
                                    drawRoundRect(
                                        0f,
                                        0f,
                                        w.toFloat(),
                                        h.toFloat(),
                                        cornerRadiusFloat,
                                        cornerRadiusFloat,
                                    )

                                    // Component children
                                    drawContent()

                                    // Foreground rounded border using PROP_STROKE_WIDTH and
                                    // PROP_CORNER_RADIUS
                                    writer.painter
                                        .setAntiAlias(true)
                                        .setColor(0xFFEF6C00.toInt())
                                        .setStyle(Paint.Style.STROKE)
                                        .setStrokeWidth(strokeWidthFloat)
                                        .commit()
                                    drawRoundRect(
                                        halfStroke.toFloat(),
                                        halfStroke.toFloat(),
                                        (w - halfStroke).toFloat(),
                                        (h - halfStroke).toFloat(),
                                        cornerRadiusFloat,
                                        cornerRadiusFloat,
                                    )

                                    // Foreground badge circle using PROP_BADGE_RADIUS
                                    writer.painter
                                        .setAntiAlias(true)
                                        .setColor(0xFFE65100.toInt())
                                        .setStyle(Paint.Style.FILL)
                                        .commit()
                                    drawCircle(
                                        (w - badge - 32f).toFloat(),
                                        (h / 2f).toFloat(),
                                        badgeRadiusFloat,
                                    )
                                }
                            ),
                        BoxLayout.START,
                        BoxLayout.CENTER,
                    ) {
                        writer.addPropertyBundleLookupOperation(cornerRadius, PROP_CORNER_RADIUS, 8)
                        writer.addPropertyBundleLookupOperation(strokeWidth, PROP_STROKE_WIDTH, 2)
                        writer.addPropertyBundleLookupOperation(badgeRadius, PROP_BADGE_RADIUS, 12)
                        val drawLabelId =
                            writer.textMerge(
                                writer.textMerge(
                                    writer.addText("drawWithContent: r="),
                                    writer.createTextFromFloat(
                                        writer.asFloatId(cornerRadius.toLong()),
                                        4,
                                        0,
                                        intFormatFlags,
                                    ),
                                ),
                                writer.textMerge(
                                    writer.textMerge(
                                        writer.addText(", stroke="),
                                        writer.createTextFromFloat(
                                            writer.asFloatId(strokeWidth.toLong()),
                                            4,
                                            0,
                                            intFormatFlags,
                                        ),
                                    ),
                                    writer.textMerge(
                                        writer.addText(", badge="),
                                        writer.createTextFromFloat(
                                            writer.asFloatId(badgeRadius.toLong()),
                                            4,
                                            0,
                                            intFormatFlags,
                                        ),
                                    ),
                                ),
                            )
                        writer.textComponent(
                            RecordingModifier().padding(32, 0, 96, 0),
                            drawLabelId,
                            0xFFBF360C.toInt(),
                            34f,
                            0,
                            600f,
                            null,
                            TextLayout.TEXT_ALIGN_START,
                            0,
                            1,
                        ) {}
                    }
                }
            }
            writer
        }

    RemoteProceduralDemo(onDocument = onDocument, writer = rc)
}
