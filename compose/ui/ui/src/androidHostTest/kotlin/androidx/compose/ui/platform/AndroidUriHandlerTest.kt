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

package androidx.compose.ui.platform

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, minSdk = 24)
class AndroidUriHandlerTest {

    @Test
    fun openUri_realApplicationContext_startsActivityWithNewTaskFlag() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val uriHandler = AndroidUriHandler(context)
        val uri = "https://example.com"

        uriHandler.openUri(uri)

        val shadowApp = shadowOf(context as android.app.Application)
        val intent = shadowApp.nextStartedActivity
        assertThat(intent).isNotNull()
        assertThat(intent.action).isEqualTo(Intent.ACTION_VIEW)
        assertThat(intent.data).isEqualTo(Uri.parse(uri))
        assertThat(intent.flags and Intent.FLAG_ACTIVITY_NEW_TASK).isNotEqualTo(0)
    }

    @Test
    fun openUri_activityContext_startsActivityWithoutNewTaskFlag() {
        val context = mock<Activity>()
        val uriHandler = AndroidUriHandler(context)
        val uri = "https://example.com"

        uriHandler.openUri(uri)

        val captor = argumentCaptor<Intent>()
        verify(context).startActivity(captor.capture())
        assertThat(captor.firstValue.action).isEqualTo(Intent.ACTION_VIEW)
        assertThat(captor.firstValue.data).isEqualTo(Uri.parse(uri))
        assertThat(captor.firstValue.flags and Intent.FLAG_ACTIVITY_NEW_TASK).isEqualTo(0)
    }

    @Test
    fun openUri_nonActivityContext_startsActivityWithNewTaskFlag() {
        val context = mock<Context>()
        val uriHandler = AndroidUriHandler(context)
        val uri = "https://example.com"

        uriHandler.openUri(uri)

        val captor = argumentCaptor<Intent>()
        verify(context).startActivity(captor.capture())
        assertThat(captor.firstValue.action).isEqualTo(Intent.ACTION_VIEW)
        assertThat(captor.firstValue.data).isEqualTo(Uri.parse(uri))
        assertThat(captor.firstValue.flags and Intent.FLAG_ACTIVITY_NEW_TASK).isNotEqualTo(0)
    }

    @Test
    fun openUri_wrappedActivityContext_startsActivityWithoutNewTaskFlag() {
        val activity = mock<Activity>()
        val context = ContextWrapper(activity)
        val uriHandler = AndroidUriHandler(context)
        val uri = "https://example.com"

        uriHandler.openUri(uri)

        val captor = argumentCaptor<Intent>()
        // ContextWrapper delegates to its baseContext
        verify(activity).startActivity(captor.capture())
        assertThat(captor.firstValue.action).isEqualTo(Intent.ACTION_VIEW)
        assertThat(captor.firstValue.data).isEqualTo(Uri.parse(uri))
        assertThat(captor.firstValue.flags and Intent.FLAG_ACTIVITY_NEW_TASK).isEqualTo(0)
    }

    @Test
    fun openUri_wrappedNonActivityContext_startsActivityWithNewTaskFlag() {
        val baseContext = mock<Context>()
        val context = ContextWrapper(baseContext)
        val uriHandler = AndroidUriHandler(context)
        val uri = "https://example.com"

        uriHandler.openUri(uri)

        val captor = argumentCaptor<Intent>()
        verify(baseContext).startActivity(captor.capture())
        assertThat(captor.firstValue.action).isEqualTo(Intent.ACTION_VIEW)
        assertThat(captor.firstValue.data).isEqualTo(Uri.parse(uri))
        assertThat(captor.firstValue.flags and Intent.FLAG_ACTIVITY_NEW_TASK).isNotEqualTo(0)
    }

    @Test
    fun openUri_activityNotFound_throwsIllegalArgumentException() {
        val context = mock<Context>()
        val uri = "https://example.com"
        org.mockito.kotlin
            .whenever(context.startActivity(org.mockito.kotlin.any()))
            .thenThrow(ActivityNotFoundException())

        val uriHandler = AndroidUriHandler(context)

        val exception =
            org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
                uriHandler.openUri(uri)
            }
        assertThat(exception.message).isEqualTo("Can't open https://example.com.")
        assertThat(exception.cause).isInstanceOf(ActivityNotFoundException::class.java)
    }
}
