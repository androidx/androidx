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

package androidx.compose.remote.creation.compose.state

import android.content.Context
import android.icu.text.DecimalFormat
import androidx.compose.remote.creation.compose.SCREENSHOT_GOLDEN_DIRECTORY
import androidx.compose.remote.creation.compose.capture.RemoteCreationDisplayInfo
import androidx.compose.remote.creation.compose.layout.RemoteArrangement
import androidx.compose.remote.creation.compose.layout.RemoteColumn
import androidx.compose.remote.creation.compose.layout.RemoteText
import androidx.compose.remote.creation.compose.modifier.RemoteModifier
import androidx.compose.remote.creation.compose.modifier.fillMaxSize
import androidx.compose.remote.creation.compose.modifier.padding
import androidx.compose.remote.player.compose.test.utils.ComposableWrappers
import androidx.compose.remote.player.compose.test.utils.RemoteScreenshotTestRule
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.MediumTest
import androidx.test.filters.SdkSuppress
import androidx.test.screenshot.matchers.MSSIMMatcher
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Screenshot tests for [RemoteFloat.toRemoteString] and [RemoteInt.toRemoteString] formatting
 * across integer, decimal, grouped, negative, padded, and expression values.
 */
@MediumTest
@SdkSuppress(minSdkVersion = 35, maxSdkVersion = 35)
@RunWith(AndroidJUnit4::class)
class RemoteNumberFormattingScreenshotTest {
    @get:Rule
    val remoteComposeTestRule =
        RemoteScreenshotTestRule(
            moduleDirectory = SCREENSHOT_GOLDEN_DIRECTORY,
            context = ApplicationProvider.getApplicationContext(),
            matcher = MSSIMMatcher(threshold = 0.999),
        )

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun toRemoteString_floatAndIntFormats() {
        val width = 620
        val height = 640

        remoteComposeTestRule.runScreenshotTest(
            remoteCreationDisplayInfo =
                RemoteCreationDisplayInfo(
                    width,
                    height,
                    context.resources.displayMetrics.densityDpi,
                    context.resources.configuration.fontScale,
                ),
            playComposableWrapper = ComposableWrappers.blackBackground,
        ) {
            val dynamicFloat = rememberNamedRemoteFloat("distance", 1234.56f.rf)
            val dynamicInt = rememberNamedRemoteInt("steps", 12345)
            val negativeFloat = rememberNamedRemoteFloat("temp", (-42.5f).rf)
            val smallInt = rememberNamedRemoteInt("seconds", 7)
            val sumFloat = 12.34f.rf + 5.66f.rf

            val rows =
                listOf(
                    "int #0: ".rs + dynamicInt.toRemoteString(DecimalFormat("#0")),
                    "int #,##0: ".rs + dynamicInt.toRemoteString(DecimalFormat("#,##0")),
                    "int 000: ".rs + smallInt.toRemoteString(DecimalFormat("000")),
                    "float 0.0: ".rs + dynamicFloat.toRemoteString(DecimalFormat("0.0")),
                    "float #,##0.00: ".rs + dynamicFloat.toRemoteString(DecimalFormat("#,##0.00")),
                    "float 0.##: ".rs + sumFloat.toRemoteString(DecimalFormat("0.##")),
                    "neg 0.0: ".rs + negativeFloat.toRemoteString(DecimalFormat("0.0")),
                    "expr int: ".rs + (dynamicInt + 55.ri).toRemoteString(DecimalFormat("#,##0")),
                    "default float: ".rs + (3.5f.rf * 2f.rf).toRemoteString(),
                )

            RemoteColumn(
                modifier = RemoteModifier.fillMaxSize().padding(12.rdp),
                verticalArrangement = RemoteArrangement.spacedBy(6.rdp),
            ) {
                rows.forEach { formatted ->
                    RemoteText(text = formatted, color = RemoteColor.White, fontSize = 14.rsp)
                }
            }
        }
    }
}
