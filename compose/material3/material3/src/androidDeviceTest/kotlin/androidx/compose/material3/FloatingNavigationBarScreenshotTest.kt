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

package androidx.compose.material3

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.testutils.assertAgainstGolden
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.filters.LargeTest
import androidx.test.filters.SdkSuppress
import androidx.test.screenshot.AndroidXScreenshotTestRule
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

@LargeTest
@RunWith(Parameterized::class)
@SdkSuppress(minSdkVersion = 35, maxSdkVersion = 35)
class FloatingNavigationBarScreenshotTest(private val scheme: ColorSchemeWrapper) {

    @get:Rule val rule = createComposeRule()

    @get:Rule val screenshotRule = AndroidXScreenshotTestRule(GOLDEN_MATERIAL3)

    @Test
    fun floatingNavigationBarItem_default() {
        assertItemMatches(goldenIdentifier = "floatingNavigationBarItem_default_${scheme.name}")
    }

    @Test
    fun floatingNavigationBarItem_startIcon() {
        assertItemMatches(
            iconPosition = NavigationItemIconPosition.Start,
            goldenIdentifier = "floatingNavigationBarItem_startIcon_${scheme.name}",
        )
    }

    @Test
    fun floatingNavigationBarItem_customSizeAndPadding() {
        assertItemMatches(
            modifier =
                Modifier.size(width = 160.dp, height = 72.dp)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            goldenIdentifier = "floatingNavigationBarItem_customSizeAndPadding_${scheme.name}",
        )
    }

    @Test
    fun floatingNavigationBarItem_startIcon_customSizeAndPadding() {
        assertItemMatches(
            modifier =
                Modifier.size(width = 160.dp, height = 72.dp)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            iconPosition = NavigationItemIconPosition.Start,
            goldenIdentifier =
                "floatingNavigationBarItem_startIcon_customSizeAndPadding_${scheme.name}",
        )
    }

    private fun assertItemMatches(
        goldenIdentifier: String,
        modifier: Modifier = Modifier,
        iconPosition: NavigationItemIconPosition = NavigationItemIconPosition.Top,
    ) {
        rule.setMaterialContent(scheme.colorScheme) {
            Surface(Modifier.testTag(Tag)) {
                Box(Modifier.padding(8.dp)) {
                    FloatingNavigationBarItem(
                        selected = true,
                        onClick = {},
                        modifier = modifier,
                        icon = { Icon(Icons.Filled.Home, contentDescription = null) },
                        label = { Text("Home") },
                        iconPosition = iconPosition,
                    )
                }
            }
        }

        rule
            .onNodeWithTag(Tag)
            .captureToImage()
            .assertAgainstGolden(screenshotRule, goldenIdentifier)
    }

    companion object {
        @Parameterized.Parameters(name = "{0}")
        @JvmStatic
        fun parameters() =
            arrayOf(
                ColorSchemeWrapper("lightTheme", lightColorScheme()),
                ColorSchemeWrapper("darkTheme", darkColorScheme()),
            )
    }

    class ColorSchemeWrapper(val name: String, val colorScheme: ColorScheme) {
        override fun toString(): String = name
    }
}

private const val Tag = "FloatingNavigationBar"
