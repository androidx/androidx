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

import android.content.Context
import android.os.Build
import android.view.View
import android.view.contentcapture.ContentCaptureSession
import androidx.compose.ui.AndroidComposeUiFlags
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.input.nestedscroll.NestedScrollDispatcher
import androidx.compose.ui.platform.AndroidViewsHandler
import androidx.compose.ui.viewinterop.AndroidViewHolder
import androidx.core.view.ViewCompat
import androidx.core.view.contentcapture.ContentCaptureSessionCompat
import androidx.test.filters.SdkSuppress
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.kotlin.mock
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * Unit tests for [createComposeContentCaptureSession] on platforms that do not have the Content
 * Capture v2 APIs. SDK 37 is included because Robolectric's SDK 37 runtime is SDK 37.0: it has the
 * major version that the v2 APIs belong to, but not the 37.2 minor version that added them.
 */
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.Q) // ContentCaptureSession
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [33, 37])
class ComposeContentCaptureSessionV2FallbackTest {

    @Test
    fun belowSdk37_2_createsV1Session_thatReportsVersion1AndNoOpsSafely() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
            assertWithMessage(
                    "This test expects a runtime below SDK 37.2. If Robolectric now provides " +
                        "SDK 37.2, createComposeContentCaptureSession creates the v2 session here."
                )
                .that(Build.VERSION.SDK_INT_FULL)
                .isLessThan(Build.VERSION_CODES_FULL.CINNAMON_BUN_2)
        }
        val context: Context = RuntimeEnvironment.getApplication()
        val platformSession = mock<ContentCaptureSession>()
        val sessionCompat =
            ContentCaptureSessionCompat.toContentCaptureSessionCompat(
                platformSession,
                View(context),
            )

        val wrapper = createComposeContentCaptureSession(sessionCompat)

        // The v1-only session is created, never the SDK 37.2 one, and it reports VERSION_1
        assertThat(wrapper.javaClass).isEqualTo(ComposeContentCaptureSession::class.java)
        assertThat(wrapper.contentCaptureVersion).isEqualTo(ContentCaptureSessionWrapper.VERSION_1)

        val virtualId = checkNotNull(ViewCompat.getAutofillId(View(context))).toAutofillId()

        // All v2 wrapper methods must be safe no-ops when version is VERSION_1
        val hostId = checkNotNull(ViewCompat.getAutofillId(View(context))).toAutofillId()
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
            contentDescription = null,
            changed = ContentCaptureSessionWrapper.CHANGED_TEXT,
        )
        wrapper.notifyNodeDisappeared(virtualId)

        verifyNoInteractions(platformSession)
    }

    @OptIn(ExperimentalComposeUiApi::class)
    @Test
    fun androidViewsHandlerAndHolder_disableSelfReportingOnlyWhenV2FlagEnabled() {
        val context: Context = RuntimeEnvironment.getApplication()
        val handler = AndroidViewsHandler(context)
        val holder =
            AndroidViewHolder(
                context = context,
                parentContext = null,
                compositeKeyHash = 0,
                dispatcher = NestedScrollDispatcher(),
                view = View(context),
                owner = mock(),
            )
        val saved = AndroidComposeUiFlags.isContentCaptureV2Enabled
        try {
            AndroidComposeUiFlags.isContentCaptureV2Enabled = false
            assertThat(handler.isContentCaptureSelfReportingEnabled()).isTrue()
            assertThat(holder.isContentCaptureSelfReportingEnabled()).isTrue()

            AndroidComposeUiFlags.isContentCaptureV2Enabled = true
            assertThat(handler.isContentCaptureSelfReportingEnabled()).isFalse()
            assertThat(holder.isContentCaptureSelfReportingEnabled()).isFalse()
        } finally {
            AndroidComposeUiFlags.isContentCaptureV2Enabled = saved
        }
    }
}
