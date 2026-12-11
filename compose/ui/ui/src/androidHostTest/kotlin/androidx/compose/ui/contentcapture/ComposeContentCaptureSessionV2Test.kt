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

package androidx.compose.ui.contentcapture

import android.view.View
import android.view.autofill.AutofillId
import android.view.contentcapture.ContentCaptureNodeProperties
import android.view.contentcapture.ContentCaptureSession
import androidx.core.view.contentcapture.ContentCaptureSessionCompat
import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4
import org.mockito.MockedConstruction
import org.mockito.Mockito
import org.mockito.Mockito.verifyNoMoreInteractions
import org.mockito.Mockito.withSettings
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

/**
 * Unit tests for the Content Capture v2 calls that [ComposeContentCaptureSessionApiV2] makes on the
 * SDK 37.2 platform APIs.
 *
 * Robolectric has no SDK 37.2 runtime, so this is a plain JVM test. The platform types are the SDK
 * 37.2 `android.jar` that the module compiles against, the [ContentCaptureSession] is a mock, and
 * the [ContentCaptureNodeProperties] that the session under test creates is a mock that records
 * every call made on it. The tests therefore verify the exact calls made on the real SDK 37.2 API
 * surface. They do not verify what the platform does with those calls.
 *
 * The session under test is created directly, because [createComposeContentCaptureSession] only
 * creates it on SDK 37.2+. [ComposeContentCaptureSessionV2FallbackTest] covers that function.
 */
// This is a plain JVM test that links against the SDK 37.2 android.jar and mocks the platform
// session, so no device API level is involved. @SdkSuppress cannot express a minor SDK level.
@Suppress("NewApi")
@RunWith(JUnit4::class)
class ComposeContentCaptureSessionV2Test {

    /** One call made on the reusable [ContentCaptureNodeProperties]. */
    data class PropertyCall(val method: String, val arguments: List<Any?>)

    sealed class SessionEvent {
        /**
         * A [ContentCaptureSession.notifyNodeAppearedOrChanged] call, with the calls that were made
         * on [properties] since the previous event.
         */
        data class AppearedOrChanged(
            val id: AutofillId,
            val properties: ContentCaptureNodeProperties?,
            val propertyCalls: List<PropertyCall>,
        ) : SessionEvent()

        /** A [ContentCaptureSession.notifyNodeDisappeared] call. */
        data class Disappeared(val id: AutofillId) : SessionEvent()
    }

    private val events = mutableListOf<SessionEvent>()
    private var pendingPropertyCalls = mutableListOf<PropertyCall>()
    private lateinit var constructedProperties: MockedConstruction<ContentCaptureNodeProperties>

    private val platformSession = mock<ContentCaptureSession>()
    private val sessionCompat =
        ContentCaptureSessionCompat.toContentCaptureSessionCompat(platformSession, mock<View>())

    @Before
    fun setUp() {
        constructedProperties =
            Mockito.mockConstruction(
                ContentCaptureNodeProperties::class.java,
                withSettings().defaultAnswer { invocation ->
                    if (
                        invocation.method.declaringClass == ContentCaptureNodeProperties::class.java
                    ) {
                        pendingPropertyCalls.add(
                            PropertyCall(invocation.method.name, invocation.arguments.toList())
                        )
                    }
                    Mockito.RETURNS_DEFAULTS.answer(invocation)
                },
            )
        doAnswer { invocation ->
                events.add(
                    SessionEvent.AppearedOrChanged(
                        id = invocation.getArgument(0),
                        properties = invocation.getArgument(1),
                        propertyCalls = pendingPropertyCalls,
                    )
                )
                pendingPropertyCalls = mutableListOf()
            }
            .whenever(platformSession)
            .notifyNodeAppearedOrChanged(any(), anyOrNull())
        doAnswer { invocation ->
                events.add(SessionEvent.Disappeared(invocation.getArgument(0)))
            }
            .whenever(platformSession)
            .notifyNodeDisappeared(any())
    }

    @After
    fun tearDown() {
        constructedProperties.close()
    }

    @Test
    fun sessionReportingVersion1_makesNoV2Calls() {
        whenever(platformSession.contentCaptureVersion).thenReturn(ContentCaptureSession.VERSION_1)
        val wrapper = ComposeContentCaptureSessionApiV2(sessionCompat)
        val hostId = mock<AutofillId>()
        val virtualId = mock<AutofillId>()

        assertThat(wrapper.contentCaptureVersion).isEqualTo(ContentCaptureSessionWrapper.VERSION_1)
        assertThat(wrapper.reusableProperties).isNull()

        wrapper.notifyNodeAppearedOrChanged(
            id = virtualId,
            parentId = hostId,
            left = 0,
            top = 0,
            right = 10,
            bottom = 10,
            text = "t",
            contentDescription = "cd",
            changed = ContentCaptureSessionWrapper.CHANGED_ALL,
        )
        wrapper.notifyNodeAppearedOrChanged(
            id = virtualId,
            left = 1,
            top = 1,
            right = 11,
            bottom = 11,
            changed = ContentCaptureSessionWrapper.CHANGED_BOUNDS,
        )
        wrapper.notifyNodeAppearedOrChanged(
            id = virtualId,
            text = "t2",
            contentDescription = "cd2",
            changed =
                ContentCaptureSessionWrapper.CHANGED_TEXT or
                    ContentCaptureSessionWrapper.CHANGED_CONTENT_DESCRIPTION,
        )
        wrapper.notifyNodeDisappeared(virtualId)

        // No platform properties object is created, and the version query is the only call made
        // on the platform session.
        assertThat(constructedProperties.constructed()).isEmpty()
        assertThat(events).isEmpty()
        verify(platformSession, times(1)).contentCaptureVersion
        verifyNoMoreInteractions(platformSession)
    }

    @Test
    fun sessionReportingVersion2_reusesSinglePropertiesInstance_andAppliesRules() {
        whenever(platformSession.contentCaptureVersion).thenReturn(ContentCaptureSession.VERSION_2)
        val wrapper = ComposeContentCaptureSessionApiV2(sessionCompat)

        // Version is lazily queried on first access (I5)
        verify(platformSession, never()).contentCaptureVersion
        assertThat(wrapper.contentCaptureVersion).isEqualTo(ContentCaptureSessionWrapper.VERSION_2)
        verify(platformSession, times(1)).contentCaptureVersion

        val hostId = mock<AutofillId>()
        val rootChildId = mock<AutofillId>()
        val nestedChildId = mock<AutofillId>()

        // 1. Appearance directly under the host view: parentId is the host view's id
        wrapper.notifyNodeAppearedOrChanged(
            id = rootChildId,
            parentId = hostId,
            left = 10,
            top = 20,
            right = 110,
            bottom = 70,
            text = "RootText",
            contentDescription = "RootCd",
            changed = ContentCaptureSessionWrapper.CHANGED_ALL,
        )

        // 2. Nested child appearance: parentId == rootChildId; null contentDescription is still set
        // explicitly so a slot revived in the same platform frame clears any prior value.
        wrapper.notifyNodeAppearedOrChanged(
            id = nestedChildId,
            parentId = rootChildId,
            left = 5,
            top = 6,
            right = 55,
            bottom = 26,
            text = "NestedText",
            contentDescription = null,
            changed = ContentCaptureSessionWrapper.CHANGED_ALL,
        )

        // 3. Bounds change: only bounds are set; parentId/text/cd are left unset
        wrapper.notifyNodeAppearedOrChanged(
            id = nestedChildId,
            left = 8,
            top = 9,
            right = 58,
            bottom = 29,
            changed = ContentCaptureSessionWrapper.CHANGED_BOUNDS,
        )

        // 4. Content change (text only): only text is set
        wrapper.notifyNodeAppearedOrChanged(
            id = nestedChildId,
            text = "UpdatedNestedText",
            contentDescription = "IgnoredCd",
            changed = ContentCaptureSessionWrapper.CHANGED_TEXT,
        )

        // 5. Content clear (null text/cd with changed flags): sets null, which removes the values
        wrapper.notifyNodeAppearedOrChanged(
            id = nestedChildId,
            text = null,
            contentDescription = null,
            changed =
                ContentCaptureSessionWrapper.CHANGED_TEXT or
                    ContentCaptureSessionWrapper.CHANGED_CONTENT_DESCRIPTION,
        )

        // 6. Disappearance
        wrapper.notifyNodeDisappeared(nestedChildId)

        // Verify a single reusable platform properties object was created and passed to every
        // appeared-or-changed call
        assertThat(constructedProperties.constructed()).hasSize(1)
        val reusableProperties = constructedProperties.constructed().single()
        assertThat(wrapper.reusableProperties).isSameInstanceAs(reusableProperties)

        assertThat(events).hasSize(6)

        val appearRoot = events[0] as SessionEvent.AppearedOrChanged
        assertThat(appearRoot.id).isSameInstanceAs(rootChildId)
        assertThat(appearRoot.properties).isSameInstanceAs(reusableProperties)
        assertThat(appearRoot.propertyCalls)
            .containsExactly(
                setParentId(hostId),
                setBounds(10, 20, 110, 70),
                setText("RootText"),
                setContentDescription("RootCd"),
            )

        val appearNested = events[1] as SessionEvent.AppearedOrChanged
        assertThat(appearNested.id).isSameInstanceAs(nestedChildId)
        assertThat(appearNested.properties).isSameInstanceAs(reusableProperties)
        assertPreviouslyClearedThenSet(
            appearNested,
            setParentId(rootChildId),
            setBounds(5, 6, 55, 26),
            setText("NestedText"),
            setContentDescription(null),
        )

        val boundsEvent = events[2] as SessionEvent.AppearedOrChanged
        assertThat(boundsEvent.id).isSameInstanceAs(nestedChildId)
        assertThat(boundsEvent.properties).isSameInstanceAs(reusableProperties)
        assertPreviouslyClearedThenSet(boundsEvent, setBounds(8, 9, 58, 29))

        val textEvent = events[3] as SessionEvent.AppearedOrChanged
        assertThat(textEvent.id).isSameInstanceAs(nestedChildId)
        assertThat(textEvent.properties).isSameInstanceAs(reusableProperties)
        assertPreviouslyClearedThenSet(textEvent, setText("UpdatedNestedText"))

        val clearContentEvent = events[4] as SessionEvent.AppearedOrChanged
        assertThat(clearContentEvent.id).isSameInstanceAs(nestedChildId)
        assertThat(clearContentEvent.properties).isSameInstanceAs(reusableProperties)
        assertPreviouslyClearedThenSet(
            clearContentEvent,
            setText(null),
            setContentDescription(null),
        )

        val disappearEvent = events[5] as SessionEvent.Disappeared
        assertThat(disappearEvent.id).isSameInstanceAs(nestedChildId)

        // The last appeared-or-changed call cleared the reusable properties right after notifying
        // so no node references are retained at rest, the version was queried only once, and no
        // other call reached the platform session.
        assertThat(pendingPropertyCalls).containsExactly(clear())
        verify(platformSession, times(1)).contentCaptureVersion
        verify(platformSession, times(5)).notifyNodeAppearedOrChanged(any(), anyOrNull())
        verify(platformSession, times(1)).notifyNodeDisappeared(any())
        verifyNoMoreInteractions(platformSession)
    }

    @Test
    fun sessionReportingVersion2_changeWithoutFlags_makesNoCall() {
        whenever(platformSession.contentCaptureVersion).thenReturn(ContentCaptureSession.VERSION_2)
        val wrapper = ComposeContentCaptureSessionApiV2(sessionCompat)

        wrapper.notifyNodeAppearedOrChanged(
            id = mock<AutofillId>(),
            text = "t",
            contentDescription = "cd",
            changed = 0,
        )
        wrapper.notifyNodeAppearedOrChanged(
            id = mock<AutofillId>(),
            parentId = null,
            changed = ContentCaptureSessionWrapper.CHANGED_PARENT_ID,
        )

        assertThat(events).isEmpty()
        assertThat(pendingPropertyCalls).isEmpty()
    }

    @Test
    fun sessionReportingVersion2_contentDescriptionOnlyChange_setsOnlyContentDescription() {
        whenever(platformSession.contentCaptureVersion).thenReturn(ContentCaptureSession.VERSION_2)
        val wrapper = ComposeContentCaptureSessionApiV2(sessionCompat)
        val nodeId = mock<AutofillId>()

        wrapper.notifyNodeAppearedOrChanged(
            id = nodeId,
            text = "IgnoredText",
            contentDescription = "UpdatedCd",
            changed = ContentCaptureSessionWrapper.CHANGED_CONTENT_DESCRIPTION,
        )

        assertThat(events).hasSize(1)
        val event = events.single() as SessionEvent.AppearedOrChanged
        assertThat(event.id).isSameInstanceAs(nodeId)
        assertSetThenClearedAfterNotify(event, setContentDescription("UpdatedCd"))
    }

    @Test
    fun sessionReportingVersion2_reparentAndBoundsChange_setsOnlyParentIdAndBounds() {
        whenever(platformSession.contentCaptureVersion).thenReturn(ContentCaptureSession.VERSION_2)
        val wrapper = ComposeContentCaptureSessionApiV2(sessionCompat)
        val newParentId = mock<AutofillId>()
        val nodeId = mock<AutofillId>()

        wrapper.notifyNodeAppearedOrChanged(
            id = nodeId,
            parentId = newParentId,
            left = 3,
            top = 4,
            right = 33,
            bottom = 44,
            text = "IgnoredText",
            contentDescription = "IgnoredCd",
            changed =
                ContentCaptureSessionWrapper.CHANGED_PARENT_ID or
                    ContentCaptureSessionWrapper.CHANGED_BOUNDS,
        )

        assertThat(events).hasSize(1)
        val event = events.single() as SessionEvent.AppearedOrChanged
        assertThat(event.id).isSameInstanceAs(nodeId)
        assertSetThenClearedAfterNotify(event, setParentId(newParentId), setBounds(3, 4, 33, 44))
    }

    @Test
    fun sessionReportingVersion2_appearWithNullTextAndContentDescription_setsAllFourFields() {
        whenever(platformSession.contentCaptureVersion).thenReturn(ContentCaptureSession.VERSION_2)
        val wrapper = ComposeContentCaptureSessionApiV2(sessionCompat)
        val hostId = mock<AutofillId>()
        val nodeId = mock<AutofillId>()

        wrapper.notifyNodeAppearedOrChanged(
            id = nodeId,
            parentId = hostId,
            left = 1,
            top = 2,
            right = 11,
            bottom = 22,
            text = null,
            contentDescription = null,
            changed = ContentCaptureSessionWrapper.CHANGED_ALL,
        )

        assertThat(events).hasSize(1)
        val event = events.single() as SessionEvent.AppearedOrChanged
        assertThat(event.id).isSameInstanceAs(nodeId)
        assertSetThenClearedAfterNotify(
            event,
            setParentId(hostId),
            setBounds(1, 2, 11, 22),
            setText(null),
            setContentDescription(null),
        )
    }

    @Test
    fun sessionReportingVersion2_whenNotifyThrows_clearsPropertiesInFinally() {
        whenever(platformSession.contentCaptureVersion).thenReturn(ContentCaptureSession.VERSION_2)
        doAnswer { invocation ->
                events.add(
                    SessionEvent.AppearedOrChanged(
                        id = invocation.getArgument(0),
                        properties = invocation.getArgument(1),
                        propertyCalls = pendingPropertyCalls,
                    )
                )
                pendingPropertyCalls = mutableListOf()
                throw IllegalStateException("platform notify failed")
            }
            .whenever(platformSession)
            .notifyNodeAppearedOrChanged(any(), anyOrNull())

        val wrapper = ComposeContentCaptureSessionApiV2(sessionCompat)
        val hostId = mock<AutofillId>()
        val nodeId = mock<AutofillId>()

        val thrown = runCatching {
            wrapper.notifyNodeAppearedOrChanged(
                id = nodeId,
                parentId = hostId,
                left = 1,
                top = 2,
                right = 11,
                bottom = 22,
                text = "LeakedText",
                contentDescription = "LeakedCd",
                changed = ContentCaptureSessionWrapper.CHANGED_ALL,
            )
        }
            .exceptionOrNull()

        assertThat(thrown).isInstanceOf(IllegalStateException::class.java)
        assertThat(events).hasSize(1)
        val event = events.single() as SessionEvent.AppearedOrChanged
        assertSetThenClearedAfterNotify(
            event,
            setParentId(hostId),
            setBounds(1, 2, 11, 22),
            setText("LeakedText"),
            setContentDescription("LeakedCd"),
        )
    }

    /**
     * Asserts that the previous appeared-or-changed call cleared the reusable properties right
     * after notifying, and that exactly [setters] were then called before [event].
     */
    private fun assertPreviouslyClearedThenSet(
        event: SessionEvent.AppearedOrChanged,
        vararg setters: PropertyCall,
    ) {
        assertThat(event.propertyCalls.first()).isEqualTo(clear())
        assertThat(event.propertyCalls.drop(1)).containsExactly(*setters)
    }

    /**
     * Asserts that exactly [setters] were called before [event] and that `clear()` ran immediately
     * after `notifyNodeAppearedOrChanged` returned.
     */
    private fun assertSetThenClearedAfterNotify(
        event: SessionEvent.AppearedOrChanged,
        vararg setters: PropertyCall,
    ) {
        assertThat(event.propertyCalls).containsExactly(*setters)
        assertThat(pendingPropertyCalls).containsExactly(clear())
    }

    private fun clear() = PropertyCall("clear", emptyList())

    private fun setParentId(parentId: AutofillId) = PropertyCall("setParentId", listOf(parentId))

    private fun setBounds(left: Int, top: Int, right: Int, bottom: Int) =
        PropertyCall("setBounds", listOf(left, top, right, bottom))

    private fun setText(text: String?) = PropertyCall("setText", listOf(text))

    private fun setContentDescription(contentDescription: String?) =
        PropertyCall("setContentDescription", listOf(contentDescription))
}
