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

package androidx.compose.remote.creation.compose.modifier

import android.content.Context
import androidx.compose.remote.core.CoreDocument
import androidx.compose.remote.core.RcProfiles
import androidx.compose.remote.core.focus.FocusManager
import androidx.compose.remote.core.operations.layout.PropertyBundleModifierOperation
import androidx.compose.remote.core.operations.layout.PropertyKeys
import androidx.compose.remote.core.operations.layout.managers.BoxLayout
import androidx.compose.remote.core.operations.layout.managers.ColumnLayout
import androidx.compose.remote.core.operations.layout.modifiers.BackgroundModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.PaddingModifierOperation
import androidx.compose.remote.creation.RemoteComposeWriterAndroid
import androidx.compose.remote.creation.compose.focus.RemoteFocusRequester
import androidx.compose.remote.creation.compose.focus.rememberRemoteFocusRequester
import androidx.compose.remote.creation.compose.layout.RemoteBox
import androidx.compose.remote.creation.compose.layout.RemoteColumn
import androidx.compose.remote.creation.compose.state.RemoteColor
import androidx.compose.remote.creation.compose.state.rdp
import androidx.compose.remote.creation.platform.AndroidxRcPlatformServices
import androidx.compose.remote.creation.profile.Profile
import androidx.compose.remote.testing.RemoteCaptureTestRule
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import kotlin.test.assertNotNull
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Config.TARGET_SDK])
class FocusPropertiesModifierTest {

    @get:Rule val captureRule = RemoteCaptureTestRule()

    private val context: Context = ApplicationProvider.getApplicationContext()

    private val experimentalProfile: Profile
        get() =
            Profile(
                CoreDocument.DOCUMENT_API_LEVEL,
                RcProfiles.PROFILE_ANDROIDX or RcProfiles.PROFILE_EXPERIMENTAL,
                AndroidxRcPlatformServices(),
            ) { creationDisplayInfo, profile, callback ->
                RemoteComposeWriterAndroid(creationDisplayInfo, null, profile, callback)
            }

    @Test
    fun focusProperties_allNull_returnsOriginalModifierWithoutBundle() = runTest {
        assertThat(RemoteModifier.focusProperties()).isSameInstanceAs(RemoteModifier)
        val base = RemoteModifier.padding(8.rdp)
        assertThat(base.focusProperties()).isSameInstanceAs(base)

        val doc =
            captureRule.captureDocument(context, profile = experimentalProfile) {
                RemoteBox(modifier = RemoteModifier.focusProperties())
            }
        val root = assertNotNull(doc.rootLayoutComponent)
        val box = root.list.filterIsInstance<BoxLayout>().single()
        assertThat(box.propertyBundle).isNull()
    }

    @Test
    fun focusProperties_equalsEquivalentPropertyBundle() {
        val next = RemoteFocusRequester(2)
        val left = RemoteFocusRequester(4)
        val modifier = RemoteModifier.focusProperties(canFocus = false, next = next, left = left)
        val equivalent =
            RemoteModifier.propertyBundle(
                propertyIds =
                    intArrayOf(
                        PropertyKeys.CAN_FOCUS,
                        PropertyKeys.FOCUS_NEXT_ID,
                        PropertyKeys.FOCUS_LEFT_ID,
                    ),
                values = intArrayOf(FocusManager.CAN_FOCUS_FALSE, 2, 4),
            )

        assertThat(modifier)
            .isEqualTo(RemoteModifier.focusProperties(canFocus = false, next = next, left = left))
        assertThat(modifier.hashCode())
            .isEqualTo(
                RemoteModifier.focusProperties(canFocus = false, next = next, left = left)
                    .hashCode()
            )
        assertThat(modifier).isEqualTo(equivalent)
        assertThat(modifier.hashCode()).isEqualTo(equivalent.hashCode())
    }

    @Test
    fun focusProperties_canFocusValues_serializeAndInflate() = runTest {
        val doc =
            captureRule.captureDocument(context, profile = experimentalProfile) {
                RemoteColumn {
                    RemoteBox(modifier = RemoteModifier.focusProperties(canFocus = false))
                    RemoteBox(modifier = RemoteModifier.focusProperties(canFocus = true))
                }
            }

        val root = assertNotNull(doc.rootLayoutComponent)
        val column = root.list.filterIsInstance<ColumnLayout>().single()
        val boxes = column.list.filterIsInstance<BoxLayout>()
        assertThat(boxes).hasSize(2)

        val disabledBundle = assertNotNull(boxes[0].propertyBundle)
        assertThat(disabledBundle.getValue(PropertyKeys.CAN_FOCUS))
            .isEqualTo(FocusManager.CAN_FOCUS_FALSE)
        assertThat(disabledBundle.hasProperty(PropertyKeys.FOCUS_NEXT_ID)).isFalse()

        val enabledBundle = assertNotNull(boxes[1].propertyBundle)
        assertThat(enabledBundle.getValue(PropertyKeys.CAN_FOCUS))
            .isEqualTo(FocusManager.CAN_FOCUS_TRUE)
        assertThat(enabledBundle.hasProperty(PropertyKeys.FOCUS_NEXT_ID)).isFalse()
    }

    @Test
    fun focusProperties_allParameters_serializeAndInflate() = runTest {
        val doc =
            captureRule.captureDocument(context, profile = experimentalProfile) {
                val (next, previous, left, right, up, down) = RemoteFocusRequester.createRefs()
                RemoteBox(
                    modifier =
                        RemoteModifier.focusProperties(
                            canFocus = true,
                            next = next,
                            previous = previous,
                            left = left,
                            right = right,
                            up = up,
                            down = down,
                        )
                )
            }

        val root = assertNotNull(doc.rootLayoutComponent)
        val box = root.list.filterIsInstance<BoxLayout>().single()
        val bundle = assertNotNull(box.propertyBundle)
        assertThat(bundle.getValue(PropertyKeys.CAN_FOCUS)).isEqualTo(FocusManager.CAN_FOCUS_TRUE)
        assertThat(bundle.getValue(PropertyKeys.FOCUS_NEXT_ID)).isEqualTo(1000)
        assertThat(bundle.getValue(PropertyKeys.FOCUS_PREVIOUS_ID)).isEqualTo(1001)
        assertThat(bundle.getValue(PropertyKeys.FOCUS_LEFT_ID)).isEqualTo(1002)
        assertThat(bundle.getValue(PropertyKeys.FOCUS_RIGHT_ID)).isEqualTo(1003)
        assertThat(bundle.getValue(PropertyKeys.FOCUS_UP_ID)).isEqualTo(1004)
        assertThat(bundle.getValue(PropertyKeys.FOCUS_DOWN_ID)).isEqualTo(1005)
    }

    @Test
    fun focusProperties_subsetOfDirections_emitsOnlySpecifiedKeys() = runTest {
        val doc =
            captureRule.captureDocument(context, profile = experimentalProfile) {
                val left = rememberRemoteFocusRequester()
                val down = rememberRemoteFocusRequester()
                RemoteBox(modifier = RemoteModifier.focusProperties(left = left, down = down))
            }

        val root = assertNotNull(doc.rootLayoutComponent)
        val box = root.list.filterIsInstance<BoxLayout>().single()
        val bundle = assertNotNull(box.propertyBundle)
        assertThat(bundle.hasProperty(PropertyKeys.CAN_FOCUS)).isFalse()
        assertThat(bundle.hasProperty(PropertyKeys.FOCUS_NEXT_ID)).isFalse()
        assertThat(bundle.hasProperty(PropertyKeys.FOCUS_PREVIOUS_ID)).isFalse()
        assertThat(bundle.getValue(PropertyKeys.FOCUS_LEFT_ID)).isEqualTo(1000)
        assertThat(bundle.hasProperty(PropertyKeys.FOCUS_RIGHT_ID)).isFalse()
        assertThat(bundle.hasProperty(PropertyKeys.FOCUS_UP_ID)).isFalse()
        assertThat(bundle.getValue(PropertyKeys.FOCUS_DOWN_ID)).isEqualTo(1001)
    }

    @Test
    fun focusProperties_chainsInOrderWithFocusRequesterAndOtherModifiers() = runTest {
        val doc =
            captureRule.captureDocument(context, profile = experimentalProfile) {
                val self = rememberRemoteFocusRequester()
                val target = rememberRemoteFocusRequester()
                RemoteBox(
                    modifier =
                        RemoteModifier.padding(8.rdp)
                            .focusRequester(self)
                            .focusProperties(canFocus = false, next = target)
                            .background(RemoteColor(0xFF00FF00.toInt()))
                )
            }

        val root = assertNotNull(doc.rootLayoutComponent)
        val box = root.list.filterIsInstance<BoxLayout>().single()
        assertThat(box.componentId).isEqualTo(1000)
        assertThat(box.componentModifiers.modifiersList.map { it.javaClass })
            .containsExactly(
                PaddingModifierOperation::class.java,
                PropertyBundleModifierOperation::class.java,
                BackgroundModifierOperation::class.java,
            )
            .inOrder()
        val bundle = assertNotNull(box.propertyBundle)
        assertThat(bundle.getValue(PropertyKeys.CAN_FOCUS)).isEqualTo(FocusManager.CAN_FOCUS_FALSE)
        assertThat(bundle.getValue(PropertyKeys.FOCUS_NEXT_ID)).isEqualTo(1001)
    }
}
