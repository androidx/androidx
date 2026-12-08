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
import androidx.compose.remote.core.Limits
import androidx.compose.remote.core.RcProfiles
import androidx.compose.remote.core.operations.layout.PropertyBundleModifierOperation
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
import kotlin.test.assertFailsWith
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
class PropertyBundleModifierTest {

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
    fun toRecordingModifier_producesCorePropertyBundleModifierWithUnsetBundleIds() {
        val state = createTestCreationState()
        val modifier =
            RemoteModifier.propertyBundle(
                propertyIds = intArrayOf(15, 20),
                values = intArrayOf(1, 2),
            )

        val recording = state.toRecordingModifier(modifier)
        assertThat(recording.list).hasSize(1)
        val element = assertIs<CorePropertyBundleModifier>(recording.list.single())
        assertThat(element.bundleId).isEqualTo(-1)
        assertThat(element.parentBundleId).isEqualTo(-1)
    }

    @Test
    fun propertyBundle_serializesAndInflatesOnComponent() = runTest {
        val doc =
            captureRule.captureDocument(context, profile = experimentalProfile) {
                RemoteBox(
                    modifier =
                        RemoteModifier.propertyBundle(
                            propertyIds = intArrayOf(15, 20),
                            values = intArrayOf(1, 0),
                        )
                )
            }

        val root = assertNotNull(doc.rootLayoutComponent)
        val box = root.list.filterIsInstance<BoxLayout>().single()
        val op =
            box.componentModifiers.modifiersList
                .filterIsInstance<PropertyBundleModifierOperation>()
                .single()
        assertThat(box.list.filterIsInstance<PropertyBundleModifierOperation>()).isEmpty()
        assertThat(op.bundleId).isEqualTo(-1)
        assertThat(op.parentBundleId).isEqualTo(-1)
        assertThat(op.hasProperty(15)).isTrue()
        assertThat(op.hasProperty(20)).isTrue()
        assertThat(op.hasProperty(99)).isFalse()
        assertThat(op.getValue(15)).isEqualTo(1)
        assertThat(op.getValue(20)).isEqualTo(0)
        assertThat(op.getValue(99)).isNull()

        val bundle = assertNotNull(box.propertyBundle)
        assertThat(bundle).isSameInstanceAs(op)
        assertThat(bundle.getValue(99, -1)).isEqualTo(-1)
    }

    @Test
    fun propertyBundle_emptyArrays_serializesAndInflates() = runTest {
        val doc =
            captureRule.captureDocument(context, profile = experimentalProfile) {
                RemoteBox(
                    modifier =
                        RemoteModifier.propertyBundle(
                            propertyIds = intArrayOf(),
                            values = intArrayOf(),
                        )
                )
            }

        val root = assertNotNull(doc.rootLayoutComponent)
        val box = root.list.filterIsInstance<BoxLayout>().single()
        val bundle = assertNotNull(box.propertyBundle)
        assertThat(bundle.bundleId).isEqualTo(-1)
        assertThat(bundle.parentBundleId).isEqualTo(-1)
        assertThat(bundle.hasProperty(0)).isFalse()
    }

    @Test
    fun propertyBundle_chainsInOrderWithOtherModifiers() = runTest {
        val doc =
            captureRule.captureDocument(context, profile = experimentalProfile) {
                RemoteBox(
                    modifier =
                        RemoteModifier.padding(8.rdp)
                            .propertyBundle(propertyIds = intArrayOf(42), values = intArrayOf(99))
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
        assertThat(bundle.bundleId).isEqualTo(-1)
        assertThat(bundle.parentBundleId).isEqualTo(-1)
        assertThat(bundle.getValue(42)).isEqualTo(99)
    }

    @Test
    fun propertyBundle_multipleChained_preservedInOrder() = runTest {
        val doc =
            captureRule.captureDocument(context, profile = experimentalProfile) {
                RemoteBox(
                    modifier =
                        RemoteModifier.propertyBundle(intArrayOf(10), intArrayOf(100))
                            .propertyBundle(intArrayOf(20), intArrayOf(200))
                )
            }

        val root = assertNotNull(doc.rootLayoutComponent)
        val box = root.list.filterIsInstance<BoxLayout>().single()
        val ops =
            box.componentModifiers.modifiersList.filterIsInstance<PropertyBundleModifierOperation>()
        assertThat(ops).hasSize(2)
        assertThat(ops[0].getValue(10)).isEqualTo(100)
        assertThat(ops[1].getValue(20)).isEqualTo(200)
        assertThat(box.propertyBundle).isSameInstanceAs(ops.last())
        assertThat(box.propertyBundle?.hasProperty(10)).isFalse()
    }

    @Test
    fun propertyBundle_defensivelyCopiesInputArrays() = runTest {
        val propertyIds = intArrayOf(15, 20)
        val values = intArrayOf(1, 2)
        val modifier = RemoteModifier.propertyBundle(propertyIds, values)

        propertyIds[0] = 999
        values[1] = 888

        assertThat(modifier)
            .isEqualTo(RemoteModifier.propertyBundle(intArrayOf(15, 20), intArrayOf(1, 2)))

        val doc =
            captureRule.captureDocument(context, profile = experimentalProfile) {
                RemoteBox(modifier = modifier)
            }
        val root = assertNotNull(doc.rootLayoutComponent)
        val box = root.list.filterIsInstance<BoxLayout>().single()
        val bundle = assertNotNull(box.propertyBundle)
        assertThat(bundle.getValue(15)).isEqualTo(1)
        assertThat(bundle.getValue(20)).isEqualTo(2)
        assertThat(bundle.hasProperty(999)).isFalse()
    }

    @Test
    fun propertyBundle_mismatchedArrayLengths_throwsIllegalArgumentException() {
        val error =
            assertFailsWith<IllegalArgumentException> {
                RemoteModifier.propertyBundle(intArrayOf(1, 2), intArrayOf(10))
            }
        assertThat(error).hasMessageThat().contains("Parallel arrays must have identical lengths")
    }

    @Test
    fun propertyBundle_exceedingMaxEntries_throwsIllegalArgumentException() {
        val tooMany = IntArray(Limits.MAX_PROPERTY_BUNDLE_ENTRIES + 1)
        val error =
            assertFailsWith<IllegalArgumentException> {
                RemoteModifier.propertyBundle(tooMany, tooMany)
            }
        assertThat(error).hasMessageThat().contains("Too many property bundle entries")
    }

    @Test
    fun propertyBundle_maxEntries_isAllowed() {
        val ids = IntArray(Limits.MAX_PROPERTY_BUNDLE_ENTRIES) { it }
        val values = IntArray(Limits.MAX_PROPERTY_BUNDLE_ENTRIES) { it * 2 }
        val modifier = RemoteModifier.propertyBundle(ids, values)
        val recording = createTestCreationState().toRecordingModifier(modifier)
        assertThat(recording.list).hasSize(1)
        assertIs<CorePropertyBundleModifier>(recording.list.single())
    }
}
