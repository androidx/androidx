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
import androidx.compose.remote.core.operations.layout.managers.BoxLayout
import androidx.compose.remote.core.operations.layout.managers.ColumnLayout
import androidx.compose.remote.creation.RemoteComposeWriterAndroid
import androidx.compose.remote.creation.compose.capture.createTestCreationState
import androidx.compose.remote.creation.compose.focus.RemoteFocusRequester
import androidx.compose.remote.creation.compose.focus.rememberRemoteFocusRequester
import androidx.compose.remote.creation.compose.layout.RemoteBox
import androidx.compose.remote.creation.compose.layout.RemoteColumn
import androidx.compose.remote.creation.platform.AndroidxRcPlatformServices
import androidx.compose.remote.creation.profile.Profile
import androidx.compose.remote.testing.RemoteCaptureTestRule
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Config.TARGET_SDK])
class FocusRequesterModifierTest {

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
    fun remoteFocusRequester_validatesPositiveIdAndStructuralEquality() {
        assertFailsWith<IllegalArgumentException> { RemoteFocusRequester(0) }
        assertFailsWith<IllegalArgumentException> { RemoteFocusRequester(-1) }

        val first = RemoteFocusRequester(1)
        val sameId = RemoteFocusRequester(1)
        val second = RemoteFocusRequester(2)

        assertThat(first).isEqualTo(sameId)
        assertThat(first.hashCode()).isEqualTo(sameId.hashCode())
        assertThat(first).isNotEqualTo(second)
        assertThat(first.toString()).isEqualTo("RemoteFocusRequester(id=1)")
    }

    @Test
    fun focusRequester_setsComponentIdAndStructuralEquality() {
        val requester = RemoteFocusRequester(7)
        val modifier = RemoteModifier.focusRequester(requester)

        val recording = createTestCreationState().toRecordingModifier(modifier)
        assertThat(recording.componentId).isEqualTo(7)
        assertThat(modifier).isEqualTo(RemoteModifier.focusRequester(RemoteFocusRequester(7)))
        assertThat(modifier.hashCode())
            .isEqualTo(RemoteModifier.focusRequester(RemoteFocusRequester(7)).hashCode())
        assertThat(modifier).isEqualTo(RemoteModifier.componentId(7))
    }

    @Test
    fun rememberRemoteFocusRequester_allocatesSequentialIdsAndAssignsComponentIds() = runTest {
        val ids = mutableListOf<Int>()
        val doc =
            captureRule.captureDocument(context, profile = experimentalProfile) {
                val first = rememberRemoteFocusRequester()
                val second = rememberRemoteFocusRequester()
                val third = rememberRemoteFocusRequester()
                if (ids.isEmpty()) {
                    ids.addAll(listOf(first.id, second.id, third.id))
                }
                RemoteColumn {
                    RemoteBox(modifier = RemoteModifier.focusRequester(first))
                    RemoteBox(modifier = RemoteModifier.focusRequester(second))
                    RemoteBox(modifier = RemoteModifier.focusRequester(third))
                }
            }

        assertThat(ids).containsExactly(1000, 1001, 1002).inOrder()
        val root = assertNotNull(doc.rootLayoutComponent)
        val column = root.list.filterIsInstance<ColumnLayout>().single()
        val boxes = column.list.filterIsInstance<BoxLayout>()
        assertThat(boxes.map { it.componentId }).containsExactly(1000, 1001, 1002).inOrder()
        assertThat(doc.getComponent(1000)).isSameInstanceAs(boxes[0])
        assertThat(doc.getComponent(1001)).isSameInstanceAs(boxes[1])
        assertThat(doc.getComponent(1002)).isSameInstanceAs(boxes[2])
    }

    @Test
    fun rememberRemoteFocusRequester_restartsIdCounterAcrossCaptures() = runTest {
        val firstCaptureIds = mutableListOf<Int>()
        val firstDoc =
            captureRule.captureDocument(context, profile = experimentalProfile) {
                val a = rememberRemoteFocusRequester()
                val b = rememberRemoteFocusRequester()
                if (firstCaptureIds.isEmpty()) {
                    firstCaptureIds.addAll(listOf(a.id, b.id))
                }
                RemoteColumn {
                    RemoteBox(modifier = RemoteModifier.focusRequester(a))
                    RemoteBox(modifier = RemoteModifier.focusRequester(b))
                }
            }

        val secondCaptureIds = mutableListOf<Int>()
        val secondDoc =
            captureRule.captureDocument(context, profile = experimentalProfile) {
                val a = rememberRemoteFocusRequester()
                val b = rememberRemoteFocusRequester()
                if (secondCaptureIds.isEmpty()) {
                    secondCaptureIds.addAll(listOf(a.id, b.id))
                }
                RemoteColumn {
                    RemoteBox(modifier = RemoteModifier.focusRequester(a))
                    RemoteBox(modifier = RemoteModifier.focusRequester(b))
                }
            }

        assertThat(firstCaptureIds).containsExactly(1000, 1001).inOrder()
        assertThat(secondCaptureIds).containsExactly(1000, 1001).inOrder()
        assertThat(firstDoc.getComponent(1000)).isNotNull()
        assertThat(firstDoc.getComponent(1001)).isNotNull()
        assertThat(secondDoc.getComponent(1000)).isNotNull()
        assertThat(secondDoc.getComponent(1001)).isNotNull()
    }

    @Test
    fun focusRequester_duplicateChained_outerWins() = runTest {
        val doc =
            captureRule.captureDocument(context, profile = experimentalProfile) {
                val outer = rememberRemoteFocusRequester()
                val inner = rememberRemoteFocusRequester()
                RemoteBox(modifier = RemoteModifier.focusRequester(outer).focusRequester(inner))
            }

        val root = assertNotNull(doc.rootLayoutComponent)
        val box = root.list.filterIsInstance<BoxLayout>().single()
        assertThat(box.componentId).isEqualTo(1000)
        assertThat(doc.getComponent(1000)).isSameInstanceAs(box)
        assertThat(doc.getComponent(1001)).isNull()
    }

    @Test
    fun createRefs_destructuresSequentialIdsWithoutConsumingUnusedSlots() = runTest {
        val ids = mutableListOf<Int>()
        val doc =
            captureRule.captureDocument(context, profile = experimentalProfile) {
                val (first, second, third, fourth) = RemoteFocusRequester.createRefs()
                val fifth = rememberRemoteFocusRequester()
                val (sixth, seventh) = RemoteFocusRequester.createRefs()
                if (ids.isEmpty()) {
                    ids.addAll(
                        listOf(
                            first.id,
                            second.id,
                            third.id,
                            fourth.id,
                            fifth.id,
                            sixth.id,
                            seventh.id,
                        )
                    )
                }
                RemoteColumn {
                    RemoteBox(modifier = RemoteModifier.focusRequester(first))
                    RemoteBox(modifier = RemoteModifier.focusRequester(second))
                    RemoteBox(modifier = RemoteModifier.focusRequester(third))
                    RemoteBox(modifier = RemoteModifier.focusRequester(fourth))
                    RemoteBox(modifier = RemoteModifier.focusRequester(fifth))
                    RemoteBox(modifier = RemoteModifier.focusRequester(sixth))
                    RemoteBox(modifier = RemoteModifier.focusRequester(seventh))
                }
            }

        assertThat(ids).containsExactly(1000, 1001, 1002, 1003, 1004, 1005, 1006).inOrder()
        val root = assertNotNull(doc.rootLayoutComponent)
        val column = root.list.filterIsInstance<ColumnLayout>().single()
        val boxes = column.list.filterIsInstance<BoxLayout>()
        assertThat(boxes.map { it.componentId })
            .containsExactly(1000, 1001, 1002, 1003, 1004, 1005, 1006)
            .inOrder()
    }

    @Test
    fun createRefs_supportsAllSixteenComponents() = runTest {
        var capturedIds: List<Int> = emptyList()
        captureRule.captureDocument(context, profile = experimentalProfile) {
            val (r1, r2, r3, r4, r5, r6, r7, r8, r9, r10, r11, r12, r13, r14, r15, r16) =
                RemoteFocusRequester.createRefs()
            capturedIds =
                listOf(r1, r2, r3, r4, r5, r6, r7, r8, r9, r10, r11, r12, r13, r14, r15, r16).map {
                    it.id
                }
            RemoteBox(modifier = RemoteModifier.focusRequester(r1))
        }

        assertThat(capturedIds).containsExactlyElementsIn((1000..1015).toList()).inOrder()
    }

    @Test
    fun createRefs_restartsIdCounterAcrossCaptures() = runTest {
        val firstCaptureIds = mutableListOf<Int>()
        captureRule.captureDocument(context, profile = experimentalProfile) {
            val (a, b, c) = RemoteFocusRequester.createRefs()
            if (firstCaptureIds.isEmpty()) {
                firstCaptureIds.addAll(listOf(a.id, b.id, c.id))
            }
            RemoteColumn {
                RemoteBox(modifier = RemoteModifier.focusRequester(a))
                RemoteBox(modifier = RemoteModifier.focusRequester(b))
                RemoteBox(modifier = RemoteModifier.focusRequester(c))
            }
        }

        val secondCaptureIds = mutableListOf<Int>()
        captureRule.captureDocument(context, profile = experimentalProfile) {
            val (a, b, c) = RemoteFocusRequester.createRefs()
            if (secondCaptureIds.isEmpty()) {
                secondCaptureIds.addAll(listOf(a.id, b.id, c.id))
            }
            RemoteColumn {
                RemoteBox(modifier = RemoteModifier.focusRequester(a))
                RemoteBox(modifier = RemoteModifier.focusRequester(b))
                RemoteBox(modifier = RemoteModifier.focusRequester(c))
            }
        }

        assertThat(firstCaptureIds).containsExactly(1000, 1001, 1002).inOrder()
        assertThat(secondCaptureIds).containsExactly(1000, 1001, 1002).inOrder()
    }

    @Test
    fun createRefs_preservesInstancesAndIdsAcrossRecomposition() = runTest {
        val observedPairs = mutableListOf<Pair<RemoteFocusRequester, RemoteFocusRequester>>()
        val doc =
            captureRule.captureDocument(context, profile = experimentalProfile) {
                val trigger = remember { mutableIntStateOf(0) }
                LaunchedEffect(Unit) { trigger.intValue = 1 }
                val step = trigger.intValue
                val refs = RemoteFocusRequester.createRefs()
                val (a, b) = refs
                assertThat(refs.component1()).isSameInstanceAs(a)
                assertThat(refs.component2()).isSameInstanceAs(b)
                observedPairs.add(a to b)
                RemoteColumn {
                    if (step >= 0) {
                        RemoteBox(modifier = RemoteModifier.focusRequester(a))
                        RemoteBox(modifier = RemoteModifier.focusRequester(b))
                    }
                }
            }

        assertThat(observedPairs.size).isAtLeast(2)
        val (firstA, firstB) = observedPairs.first()
        for ((a, b) in observedPairs) {
            assertThat(a).isSameInstanceAs(firstA)
            assertThat(b).isSameInstanceAs(firstB)
        }
        assertThat(firstA.id).isEqualTo(1000)
        assertThat(firstB.id).isEqualTo(1001)
        assertThat(doc.getComponent(1000)).isNotNull()
        assertThat(doc.getComponent(1001)).isNotNull()
    }
}
