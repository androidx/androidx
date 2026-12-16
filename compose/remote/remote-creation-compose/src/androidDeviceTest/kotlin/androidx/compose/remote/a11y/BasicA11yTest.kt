/*
 * Copyright 2025 The Android Open Source Project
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

package androidx.compose.remote.a11y

import androidx.compose.remote.creation.compose.action.valueChangeAction
import androidx.compose.remote.creation.compose.layout.RemoteAlignment
import androidx.compose.remote.creation.compose.layout.RemoteArrangement
import androidx.compose.remote.creation.compose.layout.RemoteBox
import androidx.compose.remote.creation.compose.layout.RemoteColumn
import androidx.compose.remote.creation.compose.layout.RemoteText
import androidx.compose.remote.creation.compose.modifier.RemoteModifier
import androidx.compose.remote.creation.compose.modifier.RemoteRole
import androidx.compose.remote.creation.compose.modifier.background
import androidx.compose.remote.creation.compose.modifier.clickable
import androidx.compose.remote.creation.compose.modifier.fillMaxSize
import androidx.compose.remote.creation.compose.modifier.fillMaxWidth
import androidx.compose.remote.creation.compose.modifier.padding
import androidx.compose.remote.creation.compose.modifier.semantics
import androidx.compose.remote.creation.compose.modifier.text
import androidx.compose.remote.creation.compose.state.MutableRemoteInt
import androidx.compose.remote.creation.compose.state.MutableRemoteString
import androidx.compose.remote.creation.compose.state.RemoteColor
import androidx.compose.remote.creation.compose.state.rf
import androidx.compose.remote.creation.compose.state.ri
import androidx.compose.remote.creation.compose.state.rs
import androidx.compose.remote.creation.compose.state.toRemoteString
import androidx.compose.remote.player.compose.test.utils.RemoteInteractionTestRule
import androidx.compose.runtime.remember
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.MediumTest
import androidx.test.filters.SdkSuppress
import androidx.test.uiautomator.uiAutomator
import com.google.common.truth.Truth.assertThat
import java.text.DecimalFormat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Accessibility integration tests for remote composables. */
@SdkSuppress(minSdkVersion = 35, maxSdkVersion = 35)
@RunWith(AndroidJUnit4::class)
@MediumTest
class BasicA11yTest {
    @get:Rule
    val remoteComposeTestRule =
        RemoteInteractionTestRule(ApplicationProvider.getApplicationContext())

    @Test
    fun textSemantics() {
        remoteComposeTestRule.setContent {
            RemoteBox(
                modifier = RemoteModifier.fillMaxSize(),
                contentAlignment = RemoteAlignment.Center,
            ) {
                RemoteText("Hello World".rs)
            }
        }

        uiAutomator { onElement { text == "Hello World" } }
    }

    @Test
    fun textSemanticHierarchy() {
        remoteComposeTestRule.setContent {
            RemoteColumn(
                modifier = RemoteModifier.fillMaxSize().semantics { text = "Item 1".rs },
                horizontalAlignment = RemoteAlignment.CenterHorizontally,
                verticalArrangement = RemoteArrangement.Center,
            ) {
                RemoteText("Item 1.1".rs)
                RemoteColumn(
                    modifier = RemoteModifier.fillMaxWidth().semantics { text = "Item 1.2".rs },
                    horizontalAlignment = RemoteAlignment.CenterHorizontally,
                    verticalArrangement = RemoteArrangement.Center,
                ) {
                    RemoteText("Item 1.2.1".rs, modifier = RemoteModifier.padding(10.rf))
                    RemoteText("Item 1.2.2".rs, modifier = RemoteModifier.padding(10.rf))
                }
                RemoteText("Item 1.3".rs)
            }
        }

        uiAutomator {
            val item1 = onElement { text == "Item 1" }

            assertThat(item1.childCount).isEqualTo(3)
            assertThat(item1.children.size).isEqualTo(3)

            val item1_1 = item1.children[0]
            assertThat(item1_1.text).isEqualTo("Item 1.1")

            val item1_2 = item1.children[1]
            assertThat(item1_2.text).isEqualTo("Item 1.2")
            assertThat(item1_2.childCount).isEqualTo(2)

            val item1_2_1 = item1_2.children[0]
            assertThat(item1_2_1.text).isEqualTo("Item 1.2.1")

            val item1_2_2 = item1_2.children[1]
            assertThat(item1_2_2.text).isEqualTo("Item 1.2.2")

            val item1_3 = item1.children[2]
            assertThat(item1_3.text).isEqualTo("Item 1.3")
        }
    }

    @Test
    fun textValueChange() {
        remoteComposeTestRule.setContent {
            val text = remember { MutableRemoteString("Initial") }
            RemoteBox(
                modifier =
                    RemoteModifier.fillMaxSize()
                        .clickable(valueChangeAction(text, "Updated".rs), role = RemoteRole.Button)
                        .background(RemoteColor.White),
                contentAlignment = RemoteAlignment.Center,
            ) {
                RemoteText(text)
            }
        }

        uiAutomator {
            val item = onElement { isClickable }
            assertThat(item).isNotNull()

            item.click()
            assertThat(item.text).isEqualTo("Updated")
        }
    }

    @Test
    fun intValueChange() {
        remoteComposeTestRule.setContent {
            val decimalFormat = remember { DecimalFormat("##0") }
            val remoteInt = remember { MutableRemoteInt(0) }
            RemoteBox(
                modifier =
                    RemoteModifier.fillMaxSize()
                        .clickable(
                            valueChangeAction(remoteInt, remoteInt + 1.ri),
                            role = RemoteRole.Button,
                        )
                        .background(RemoteColor.White),
                contentAlignment = RemoteAlignment.Center,
            ) {
                RemoteText("".rs + remoteInt.toRemoteString(decimalFormat))
            }
        }

        uiAutomator {
            val item = onElement { isClickable }
            assertThat(item).isNotNull()

            item.click()
            assertThat(item.text).isEqualTo("1")

            item.click()
            assertThat(item.text).isEqualTo("2")
        }
    }
}
