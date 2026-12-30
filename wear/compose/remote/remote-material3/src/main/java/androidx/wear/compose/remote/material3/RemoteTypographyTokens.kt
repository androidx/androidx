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

import androidx.compose.remote.creation.compose.state.RemoteTextUnit
import androidx.compose.remote.creation.compose.state.rf
import androidx.compose.remote.creation.compose.state.rsp
import androidx.compose.remote.creation.compose.text.RemoteFontVariation
import androidx.compose.remote.creation.compose.text.RemoteFontWeight
import androidx.compose.remote.creation.compose.text.RemoteTextStyle

internal object RemoteTypographyTokens {
    val ArcLarge: RemoteTextStyle =
        wearTypographyStyle(
            fontSize = 18.rsp,
            lineHeight = 22.rsp,
            letterSpacing = 0.4f.rsp,
            weight = 599,
            width = 100f,
            fontFeatureSettings = null,
        )
    val ArcMedium: RemoteTextStyle =
        wearTypographyStyle(
            fontSize = 15.rsp,
            lineHeight = 18.rsp,
            letterSpacing = 0.6f.rsp,
            weight = 599,
            width = 100f,
            fontFeatureSettings = null,
        )
    val ArcSmall: RemoteTextStyle =
        wearTypographyStyle(
            fontSize = 14.rsp,
            lineHeight = 16.rsp,
            letterSpacing = 0.6f.rsp,
            weight = 560,
            width = 100f,
            fontFeatureSettings = null,
        )

    val DisplayLarge: RemoteTextStyle =
        wearTypographyStyle(
            fontSize = 40.rsp,
            lineHeight = 44.rsp,
            letterSpacing = 0.2f.rsp,
            weight = 500,
            width = 110f,
        )
    val DisplayMedium: RemoteTextStyle =
        wearTypographyStyle(
            fontSize = 30.rsp,
            lineHeight = 34.rsp,
            letterSpacing = 0.2f.rsp,
            weight = 520,
            width = 110f,
        )
    val DisplaySmall: RemoteTextStyle =
        wearTypographyStyle(
            fontSize = 24.rsp,
            lineHeight = 26.rsp,
            letterSpacing = 0.2f.rsp,
            weight = 550,
            width = 110f,
        )

    val TitleLarge: RemoteTextStyle =
        wearTypographyStyle(
            fontSize = 18.rsp,
            lineHeight = 20.rsp,
            letterSpacing = 0.2f.rsp,
            weight = 500,
            width = 110f,
        )
    val TitleMedium: RemoteTextStyle =
        wearTypographyStyle(
            fontSize = 16.rsp,
            lineHeight = 18.rsp,
            letterSpacing = 0.4f.rsp,
            weight = 550,
            width = 110f,
        )
    val TitleSmall: RemoteTextStyle =
        wearTypographyStyle(
            fontSize = 14.rsp,
            lineHeight = 16.rsp,
            letterSpacing = 0.4f.rsp,
            weight = 550,
            width = 110f,
        )

    val LabelLarge: RemoteTextStyle =
        wearTypographyStyle(
            fontSize = 20.rsp,
            lineHeight = 22.rsp,
            letterSpacing = 0.4f.rsp,
            weight = 500,
            width = 110f,
        )
    val LabelMedium: RemoteTextStyle =
        wearTypographyStyle(
            fontSize = 15.rsp,
            lineHeight = 18.rsp,
            letterSpacing = 0.4f.rsp,
            weight = 500,
            width = 110f,
        )
    val LabelSmall: RemoteTextStyle =
        wearTypographyStyle(
            fontSize = 13.rsp,
            lineHeight = 16.rsp,
            letterSpacing = 0.4f.rsp,
            weight = 500,
            width = 110f,
        )

    val BodyLarge: RemoteTextStyle =
        wearTypographyStyle(
            fontSize = 16.rsp,
            lineHeight = 18.rsp,
            letterSpacing = 0.4f.rsp,
            weight = 450,
            width = 110f,
        )
    val BodyMedium: RemoteTextStyle =
        wearTypographyStyle(
            fontSize = 14.rsp,
            lineHeight = 16.rsp,
            letterSpacing = 0.4f.rsp,
            weight = 450,
            width = 110f,
        )
    val BodySmall: RemoteTextStyle =
        wearTypographyStyle(
            fontSize = 12.rsp,
            lineHeight = 14.rsp,
            letterSpacing = 0.4f.rsp,
            weight = 500,
            width = 110f,
        )
    val BodyExtraSmall: RemoteTextStyle =
        wearTypographyStyle(
            fontSize = 10.rsp,
            lineHeight = 12.rsp,
            letterSpacing = 0.2f.rsp,
            weight = 500,
            width = 104f,
        )

    val NumeralExtraLarge: RemoteTextStyle =
        wearTypographyStyle(
            fontSize = 60.rsp,
            lineHeight = 60.rsp,
            letterSpacing = 0.rsp,
            weight = 560,
            width = 110f,
        )
    val NumeralLarge: RemoteTextStyle =
        wearTypographyStyle(
            fontSize = 50.rsp,
            lineHeight = 50.rsp,
            letterSpacing = 0.rsp,
            weight = 580,
            width = 110f,
        )
    val NumeralMedium: RemoteTextStyle =
        wearTypographyStyle(
            fontSize = 40.rsp,
            lineHeight = 40.rsp,
            letterSpacing = 0.rsp,
            weight = 580,
            width = 100f,
        )
    val NumeralSmall: RemoteTextStyle =
        wearTypographyStyle(
            fontSize = 30.rsp,
            lineHeight = 30.rsp,
            letterSpacing = 0.rsp,
            weight = 550,
            width = 100f,
        )
    val NumeralExtraSmall: RemoteTextStyle =
        wearTypographyStyle(
            fontSize = 24.rsp,
            lineHeight = 24.rsp,
            letterSpacing = 0.rsp,
            weight = 550,
            width = 100f,
        )
}

// fontFamily is left null so that RemoteTypography's defaultFontFamily applies (the player's
// system font unless overridden).
// TODO(b/601798292): Use "roboto-flex" like Wear Material 3 once every player resolves it by name.
private fun wearTypographyStyle(
    fontSize: RemoteTextUnit,
    lineHeight: RemoteTextUnit,
    letterSpacing: RemoteTextUnit,
    weight: Int,
    width: Float,
    fontFeatureSettings: String? = "pnum",
): RemoteTextStyle =
    RemoteTextStyle(
        fontSize = fontSize,
        lineHeight = lineHeight,
        letterSpacing = letterSpacing,
        fontWeight = RemoteFontWeight(weight),
        fontFeatureSettings = fontFeatureSettings,
        fontVariationSettings =
            RemoteFontVariation.Settings(
                RemoteFontVariation.weight(weight.rf),
                RemoteFontVariation.width(width.rf),
            ),
    )
