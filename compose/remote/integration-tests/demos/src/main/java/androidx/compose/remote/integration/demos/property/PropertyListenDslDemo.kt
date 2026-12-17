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

import androidx.compose.remote.core.CoreDocument
import androidx.compose.remote.core.operations.Header
import androidx.compose.remote.core.operations.layout.PropertyKeys
import androidx.compose.remote.creation.compose.capture.rememberRemoteCreationDisplayInfo
import androidx.compose.remote.creation.dsl.Modifier
import androidx.compose.remote.creation.dsl.RcColumnVerticalPositioning
import androidx.compose.remote.creation.dsl.RcComponentId
import androidx.compose.remote.creation.dsl.RcHeaderTag
import androidx.compose.remote.creation.dsl.RcHorizontalPositioning
import androidx.compose.remote.creation.dsl.RcProfile
import androidx.compose.remote.creation.dsl.RcVerticalPositioning
import androidx.compose.remote.creation.dsl.background
import androidx.compose.remote.creation.dsl.componentId
import androidx.compose.remote.creation.dsl.createRcBuffer
import androidx.compose.remote.creation.dsl.fillMaxSize
import androidx.compose.remote.creation.dsl.onClick
import androidx.compose.remote.creation.dsl.padding
import androidx.compose.remote.creation.dsl.propertyListener
import androidx.compose.remote.creation.dsl.size
import androidx.compose.remote.creation.profile.RcPlatformProfiles
import androidx.compose.remote.integration.demos.common.RemoteProceduralDemo
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember

/**
 * Demo for listening to the pressed property of a component and reading its current value via
 * [propertyValue][androidx.compose.remote.creation.dsl.RcScope.propertyValue] (`OP_P_DEREF`), built
 * with the RemoteCompose Kotlin DSL ([createRcBuffer]).
 *
 * The box is red when not pressed and turns blue while pressed.
 */
@Suppress("RestrictedApiAndroidX")
@Composable
fun PropertyListenDslDemo(onDocument: (CoreDocument) -> Unit = {}) {
    val creationDisplayInfo = rememberRemoteCreationDisplayInfo()
    val capturedBytes =
        remember(creationDisplayInfo.width, creationDisplayInfo.height) {
            propertyListenDslBuffer(
                width = creationDisplayInfo.width,
                height = creationDisplayInfo.height,
            )
        }

    RemoteProceduralDemo(onDocument = onDocument, capturedBytes = capturedBytes)
}

@Suppress("RestrictedApiAndroidX")
internal fun propertyListenDslBuffer(width: Int, height: Int): ByteArray =
    createRcBuffer(
        RcProfile(RcPlatformProfiles.ANDROIDX, isExperimental = true),
        RcHeaderTag.docWidth(width.coerceAtLeast(1)),
        RcHeaderTag.docHeight(height.coerceAtLeast(1)),
        RcHeaderTag.contentDescription("PropertyListenDslDemo"),
        RcHeaderTag.raw(Header.FEATURE_UNIFIED_POINTER_INPUT, 1),
    ) {
        val boxId = RcComponentId.of(123)
        val boxPressedProperty = global {
            propertyValue(boxId, PropertyKeys.PROPERTY_PRESSED, defaultValue = 0).flush()
        }
        val backgroundColorState = global { remoteFloat(0f) }
        val backgroundColor = global {
            // HSV hue: 0 is red (when not pressed), 2/3 is blue (when pressed).
            remoteColorExpression(
                alpha = 0xFF,
                hue = backgroundColorState * (2f / 3f),
                saturation = 1f,
                value = 1f,
            )
        }

        Column(
            modifier = Modifier.fillMaxSize().background(0xFFF3F4F6).padding(32f),
            horizontal = RcHorizontalPositioning.Start,
            vertical = RcColumnVerticalPositioning.Top,
        ) {
            Box(
                modifier =
                    Modifier.componentId(boxId)
                        .size(200f)
                        .background(backgroundColor)
                        .onClick {}
                        .propertyListener(PropertyKeys.PROPERTY_PRESSED) {
                            setValue(backgroundColorState, boxPressedProperty)
                        },
                horizontal = RcHorizontalPositioning.Start,
                vertical = RcVerticalPositioning.Top,
            ) {}
        }
    }
