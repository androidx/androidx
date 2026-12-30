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

import androidx.compose.remote.creation.compose.text.toRemoteTextStyle
import androidx.wear.compose.material3.Typography
import com.google.common.truth.Truth.assertWithMessage
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

@RunWith(JUnit4::class)
class RemoteTypographyTokensTest {

    @Test
    fun tokens_matchWearComposeTypographyDefaults() {
        val typography = Typography()
        val arcPairs =
            listOf(
                "ArcLarge" to (RemoteTypographyTokens.ArcLarge to typography.arcLarge),
                "ArcMedium" to (RemoteTypographyTokens.ArcMedium to typography.arcMedium),
                "ArcSmall" to (RemoteTypographyTokens.ArcSmall to typography.arcSmall),
            )

        for ((name, styles) in arcPairs) {
            val (tokenStyle, wearCurvedStyle) = styles
            val expected = wearCurvedStyle.toRemoteTextStyle()
            assertWithMessage(name).that(tokenStyle).isEqualTo(expected)
            assertWithMessage("$name hashCode")
                .that(tokenStyle.hashCode())
                .isEqualTo(expected.hashCode())
        }

        val textPairs =
            listOf(
                "DisplayLarge" to (RemoteTypographyTokens.DisplayLarge to typography.displayLarge),
                "DisplayMedium" to
                    (RemoteTypographyTokens.DisplayMedium to typography.displayMedium),
                "DisplaySmall" to (RemoteTypographyTokens.DisplaySmall to typography.displaySmall),
                "TitleLarge" to (RemoteTypographyTokens.TitleLarge to typography.titleLarge),
                "TitleMedium" to (RemoteTypographyTokens.TitleMedium to typography.titleMedium),
                "TitleSmall" to (RemoteTypographyTokens.TitleSmall to typography.titleSmall),
                "LabelLarge" to (RemoteTypographyTokens.LabelLarge to typography.labelLarge),
                "LabelMedium" to (RemoteTypographyTokens.LabelMedium to typography.labelMedium),
                "LabelSmall" to (RemoteTypographyTokens.LabelSmall to typography.labelSmall),
                "BodyLarge" to (RemoteTypographyTokens.BodyLarge to typography.bodyLarge),
                "BodyMedium" to (RemoteTypographyTokens.BodyMedium to typography.bodyMedium),
                "BodySmall" to (RemoteTypographyTokens.BodySmall to typography.bodySmall),
                "BodyExtraSmall" to
                    (RemoteTypographyTokens.BodyExtraSmall to typography.bodyExtraSmall),
                "NumeralExtraLarge" to
                    (RemoteTypographyTokens.NumeralExtraLarge to typography.numeralExtraLarge),
                "NumeralLarge" to (RemoteTypographyTokens.NumeralLarge to typography.numeralLarge),
                "NumeralMedium" to
                    (RemoteTypographyTokens.NumeralMedium to typography.numeralMedium),
                "NumeralSmall" to (RemoteTypographyTokens.NumeralSmall to typography.numeralSmall),
                "NumeralExtraSmall" to
                    (RemoteTypographyTokens.NumeralExtraSmall to typography.numeralExtraSmall),
            )

        for ((name, styles) in textPairs) {
            val (tokenStyle, wearStyle) = styles
            val expected = wearStyle.toRemoteTextStyle()
            assertWithMessage(name).that(tokenStyle).isEqualTo(expected)
            assertWithMessage("$name hashCode")
                .that(tokenStyle.hashCode())
                .isEqualTo(expected.hashCode())
        }
    }
}
