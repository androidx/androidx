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

import androidx.compose.remote.creation.compose.capture.RemoteComposeCaptureState
import androidx.compose.remote.creation.compose.capture.RemoteComposeCreationState
import androidx.compose.remote.creation.compose.capture.createTestCreationState
import androidx.compose.remote.creation.compose.layout.RemoteLayoutDirection
import androidx.compose.remote.creation.compose.state.rdp
import androidx.compose.remote.creation.modifiers.OffsetModifier as CoreOffsetModifier
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Config.TARGET_SDK])
class OffsetModifierTest {

    private fun createState(layoutDirection: RemoteLayoutDirection): RemoteComposeCaptureState {
        val base = createTestCreationState()
        return RemoteComposeCreationState(
            creationDisplayInfo = base.creationDisplayInfo,
            profile = base.profile,
            writerCallback = null,
            layoutDirection = layoutDirection,
        )
    }

    @Test
    fun offset_ltr_keepsPositiveX() {
        val state = createState(RemoteLayoutDirection.Ltr)
        val recording = state.toRecordingModifier(RemoteModifier.offset(x = 10.rdp, y = 20.rdp))

        assertThat(recording.list).hasSize(1)
        val element = recording.list[0] as CoreOffsetModifier
        assertThat(element.x).isEqualTo(10f)
        assertThat(element.y).isEqualTo(20f)
    }

    @Test
    fun offset_rtl_mirrorsX() {
        val state = createState(RemoteLayoutDirection.Rtl)
        val recording = state.toRecordingModifier(RemoteModifier.offset(x = 10.rdp, y = 20.rdp))

        assertThat(recording.list).hasSize(1)
        val element = recording.list[0] as CoreOffsetModifier
        assertThat(element.x).isEqualTo(-10f)
        assertThat(element.y).isEqualTo(20f)
    }

    @Test
    fun absoluteOffset_rtl_doesNotMirrorX() {
        val state = createState(RemoteLayoutDirection.Rtl)
        val recording =
            state.toRecordingModifier(RemoteModifier.absoluteOffset(x = 10.rdp, y = 20.rdp))

        assertThat(recording.list).hasSize(1)
        val element = recording.list[0] as CoreOffsetModifier
        assertThat(element.x).isEqualTo(10f)
        assertThat(element.y).isEqualTo(20f)
    }
}
