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

package androidx.compose.remote.creation.compose.capture

import androidx.compose.remote.core.CoreDocument
import androidx.compose.remote.core.operations.Header
import androidx.compose.remote.creation.RemoteComposeWriter
import androidx.compose.remote.creation.RemoteComposeWriterAndroid
import androidx.compose.remote.creation.compose.layout.RemoteLayoutDirection
import androidx.compose.remote.creation.compose.state.rf
import androidx.compose.remote.creation.platform.AndroidxRcPlatformServices
import androidx.compose.remote.creation.profile.Profile
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Config.TARGET_SDK])
class RemoteComposeCaptureStateTest {

    private val platform = AndroidxRcPlatformServices()
    private val profile =
        Profile(
            CoreDocument.DOCUMENT_API_LEVEL,
            0,
            platform,
            { dInfo, p, callback -> RemoteComposeWriterAndroid(dInfo, null, p, callback) },
        )

    private fun createWriter(): RemoteComposeWriterAndroid =
        RemoteComposeWriterAndroid(100, 100, "", platform)

    @Test
    fun commonConstructors_initializeFieldsCorrectly() {
        val customDensity = RemoteDensity(2f.rf, 1.5f.rf)
        val writer1 = createWriter()
        val state1 =
            RemoteComposeCaptureState(
                profile = profile,
                writer = writer1,
                remoteDensity = customDensity,
                layoutDirection = RemoteLayoutDirection.Rtl,
            )
        assertThat(state1.profile).isSameInstanceAs(profile)
        assertThat(state1.writer).isSameInstanceAs(writer1)
        assertThat(state1.remoteDensity).isEqualTo(customDensity)
        assertThat(state1.layoutDirection).isEqualTo(RemoteLayoutDirection.Rtl)
        assertThat(state1.densityBehavior).isEqualTo(RemoteDensityBehavior.Legacy)
        assertThat(state1.platform).isSameInstanceAs(platform)

        val defaultDensity = RemoteDensity(1f.rf, 1f.rf)
        val dpWriter =
            RemoteComposeWriter(
                profile,
                RemoteComposeWriter.hTag(Header.DOC_WIDTH, 100),
                RemoteComposeWriter.hTag(Header.DOC_HEIGHT, 100),
                RemoteComposeWriter.hTag(
                    Header.DOC_DENSITY_BEHAVIOR,
                    CoreDocument.DENSITY_BEHAVIOR_DP,
                ),
            )
        val state2 =
            RemoteComposeCaptureState(
                profile = profile,
                writer = dpWriter,
                remoteDensity = defaultDensity,
            )
        assertThat(state2.writer).isSameInstanceAs(dpWriter)
        assertThat(state2.layoutDirection).isEqualTo(RemoteLayoutDirection.Ltr)
        assertThat(state2.densityBehavior).isEqualTo(RemoteDensityBehavior.Dp)

        val adapter = RemoteComposeWriterAdapter(dpWriter)
        val state3 =
            RemoteComposeCaptureState(
                profile = profile,
                writer = adapter,
                remoteDensity = defaultDensity,
            )
        assertThat(state3.document).isSameInstanceAs(adapter)
        assertThat(state3.densityBehavior).isEqualTo(RemoteDensityBehavior.Dp)

        val displayInfo =
            RemoteCreationDisplayInfo(
                width = 100,
                height = 100,
                densityDpi = 320,
                fontScale = 1.25f,
                densityBehavior = RemoteDensityBehavior.Pixels,
            )
        val state4 =
            RemoteComposeCaptureState(
                creationDisplayInfo = displayInfo,
                profile = profile,
                writerCallback = null,
                layoutDirection = RemoteLayoutDirection.Rtl,
            )
        assertThat(state4.profile).isSameInstanceAs(profile)
        assertThat(state4.remoteDensity).isEqualTo(RemoteDensity(2f.rf, 1.25f.rf))
        assertThat(state4.layoutDirection).isEqualTo(RemoteLayoutDirection.Rtl)
        assertThat(state4.densityBehavior).isEqualTo(RemoteDensityBehavior.Pixels)

        val state5 =
            RemoteComposeCaptureState(
                creationDisplayInfo = displayInfo,
                contentDescription = "test",
                profile = profile,
            )
        assertThat(state5.remoteDensity).isEqualTo(RemoteDensity(2f.rf, 1.25f.rf))
        assertThat(state5.layoutDirection).isEqualTo(RemoteLayoutDirection.Ltr)
        assertThat(state5.densityBehavior).isEqualTo(RemoteDensityBehavior.Pixels)

        val state6 =
            RemoteComposeCaptureState(
                creationDisplayInfo = displayInfo,
                profile = profile,
                writer = dpWriter,
            )
        assertThat(state6.writer).isSameInstanceAs(dpWriter)
        assertThat(state6.remoteDensity).isEqualTo(RemoteDensity(2f.rf, 1.25f.rf))
        assertThat(state6.densityBehavior).isEqualTo(RemoteDensityBehavior.Dp)
    }

    @Test
    fun creationState_extensionProperties() {
        val writer = createWriter()
        val state: RemoteComposeCreationState =
            RemoteComposeCaptureState(
                profile = profile,
                writer = writer,
                remoteDensity = RemoteDensity(1f.rf, 1f.rf),
            )
        assertThat(state.profile).isSameInstanceAs(profile)
        assertThat(state.platform).isSameInstanceAs(platform)
        assertThat(state.writer).isSameInstanceAs(writer)
    }

    @Test
    fun noRemoteCompose() {
        val noRemote = NoRemoteCompose()
        assertThat(noRemote.layoutDirection).isEqualTo(RemoteLayoutDirection.Ltr)
    }

    @Test
    fun adapterAddMutableText_allocatesDistinctIds() {
        val adapter = RemoteComposeWriterAdapter(createWriter())
        val constId = adapter.addText("same")
        val mutableA = adapter.addMutableText("same")
        val mutableB = adapter.addMutableText("same")

        assertThat(mutableA).isNotEqualTo(mutableB)
        assertThat(mutableA).isNotEqualTo(constId)
        assertThat(mutableB).isNotEqualTo(constId)
    }
}
