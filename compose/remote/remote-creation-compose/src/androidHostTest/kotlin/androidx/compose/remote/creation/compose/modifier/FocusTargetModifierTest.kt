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
import androidx.compose.remote.core.operations.layout.modifiers.BackgroundModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.PaddingModifierOperation
import androidx.compose.remote.creation.RemoteComposeWriterAndroid
import androidx.compose.remote.creation.compose.capture.createTestCreationState
import androidx.compose.remote.creation.compose.layout.RemoteBox
import androidx.compose.remote.creation.compose.state.RemoteColor
import androidx.compose.remote.creation.compose.state.rdp
import androidx.compose.remote.creation.modifiers.PropertyBundleModifier as CorePropertyBundleModifier
import androidx.compose.remote.creation.platform.AndroidxRcPlatformServices
import androidx.compose.remote.creation.profile.Profile
import androidx.compose.remote.testing.RemoteCaptureTestRule
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Config.TARGET_SDK])
class FocusTargetModifierTest {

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
    fun focusTarget_equalsEquivalentPropertyBundle() {
        val focusTarget = RemoteModifier.focusTarget()
        val equivalent =
            RemoteModifier.propertyBundle(
                propertyIds = intArrayOf(PropertyKeys.FOCUSED),
                values = intArrayOf(FocusManager.FOCUSED_FALSE),
            )

        assertThat(focusTarget).isEqualTo(RemoteModifier.focusTarget())
        assertThat(focusTarget.hashCode()).isEqualTo(RemoteModifier.focusTarget().hashCode())
        assertThat(focusTarget).isEqualTo(equivalent)
        assertThat(focusTarget.hashCode()).isEqualTo(equivalent.hashCode())
    }

    @Test
    fun focusTarget_toRecordingModifier_producesCorePropertyBundleModifier() {
        val recording = createTestCreationState().toRecordingModifier(RemoteModifier.focusTarget())

        assertThat(recording.list).hasSize(1)
        val element = assertIs<CorePropertyBundleModifier>(recording.list.single())
        assertThat(element.bundleId).isEqualTo(-1)
        assertThat(element.parentBundleId).isEqualTo(-1)
    }

    @Test
    fun focusTarget_serializesAndInflatesUnfocusedProperty() = runTest {
        val doc =
            captureRule.captureDocument(context, profile = experimentalProfile) {
                RemoteBox(modifier = RemoteModifier.focusTarget())
            }

        val root = assertNotNull(doc.rootLayoutComponent)
        val box = root.list.filterIsInstance<BoxLayout>().single()
        val bundle = assertNotNull(box.propertyBundle)
        assertThat(bundle.bundleId).isEqualTo(-1)
        assertThat(bundle.parentBundleId).isEqualTo(-1)
        assertThat(bundle.hasProperty(PropertyKeys.FOCUSED)).isTrue()
        assertThat(bundle.getValue(PropertyKeys.FOCUSED)).isEqualTo(FocusManager.FOCUSED_FALSE)
    }

    @Test
    fun focusTarget_chainsInOrderWithOtherModifiers() = runTest {
        val doc =
            captureRule.captureDocument(context, profile = experimentalProfile) {
                RemoteBox(
                    modifier =
                        RemoteModifier.padding(8.rdp)
                            .focusTarget()
                            .background(RemoteColor(0xFF00FF00.toInt()))
                )
            }

        val root = assertNotNull(doc.rootLayoutComponent)
        val box = root.list.filterIsInstance<BoxLayout>().single()
        assertThat(box.componentModifiers.modifiersList.map { it.javaClass })
            .containsExactly(
                PaddingModifierOperation::class.java,
                PropertyBundleModifierOperation::class.java,
                BackgroundModifierOperation::class.java,
            )
            .inOrder()
        val bundle = assertNotNull(box.propertyBundle)
        assertThat(bundle.getValue(PropertyKeys.FOCUSED)).isEqualTo(FocusManager.FOCUSED_FALSE)
    }
}
