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

package androidx.wear.compose.remote.material3

import androidx.compose.remote.creation.compose.text.RemoteTextStyle
import androidx.compose.remote.creation.compose.text.toRemoteTextStyle
import androidx.wear.compose.material3.Typography

internal object RemoteTypographyTokens {
    private val defaultTypography = Typography()
    val DisplayLarge = defaultTypography.displayLarge.toRemoteTextStyle()
    val DisplayMedium = defaultTypography.displayMedium.toRemoteTextStyle()
    val DisplaySmall = defaultTypography.displaySmall.toRemoteTextStyle()

    val TitleLarge = defaultTypography.titleLarge.toRemoteTextStyle()
    val TitleMedium = defaultTypography.titleMedium.toRemoteTextStyle()
    val TitleSmall = defaultTypography.titleSmall.toRemoteTextStyle()

    val LabelLarge = defaultTypography.labelLarge.toRemoteTextStyle()
    val LabelMedium = defaultTypography.labelMedium.toRemoteTextStyle()
    val LabelSmall = defaultTypography.labelSmall.toRemoteTextStyle()

    val BodyLarge = defaultTypography.bodyLarge.toRemoteTextStyle()
    val BodyMedium = defaultTypography.bodyMedium.toRemoteTextStyle()
    val BodySmall = defaultTypography.bodySmall.toRemoteTextStyle()
    val BodyExtraSmall = defaultTypography.bodyExtraSmall.toRemoteTextStyle()

    val NumeralExtraLarge = defaultTypography.numeralExtraLarge.toRemoteTextStyle()
    val NumeralLarge = defaultTypography.numeralLarge.toRemoteTextStyle()
    val NumeralMedium = defaultTypography.numeralMedium.toRemoteTextStyle()
    val NumeralSmall = defaultTypography.numeralSmall.toRemoteTextStyle()
    val NumeralExtraSmall = defaultTypography.numeralExtraSmall.toRemoteTextStyle()
}
