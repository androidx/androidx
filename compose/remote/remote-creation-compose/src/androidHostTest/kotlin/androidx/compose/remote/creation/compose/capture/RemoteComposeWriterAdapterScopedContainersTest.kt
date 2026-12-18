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
import androidx.compose.remote.core.RcProfiles
import androidx.compose.remote.core.RemoteComposeBuffer
import androidx.compose.remote.core.SystemInfo
import androidx.compose.remote.core.operations.layout.RootLayoutComponent
import androidx.compose.remote.creation.RemoteComposeWriterAndroid
import androidx.compose.remote.creation.platform.AndroidxRcPlatformServices
import androidx.compose.remote.creation.profile.Profile
import androidx.compose.remote.document.RemoteDocumentWriter
import com.google.common.truth.Truth.assertThat
import kotlin.test.assertFailsWith
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Config.TARGET_SDK])
class RemoteComposeWriterAdapterScopedContainersTest {

    private val experimentalMask = RcProfiles.PROFILE_ANDROIDX or RcProfiles.PROFILE_EXPERIMENTAL

    private fun createWriter(): RemoteDocumentWriter {
        val profile =
            Profile(
                CoreDocument.DOCUMENT_API_LEVEL,
                experimentalMask,
                AndroidxRcPlatformServices(),
            ) { info, prof, callback ->
                RemoteComposeWriterAndroid(info, null, prof, callback)
            }
        return RemoteComposeCaptureState(
                creationDisplayInfo = RemoteCreationDisplayInfo(450, 450, 320, 1f),
                contentDescription = null,
                profile = profile,
            )
            .document
    }

    private fun parseDocument(writer: RemoteDocumentWriter): CoreDocument {
        val bytes = writer.toByteArray()
        val readBuffer = RemoteComposeBuffer()
        readBuffer.buffer.setSystemInfo(
            SystemInfo(CoreDocument.DOCUMENT_API_LEVEL, experimentalMask)
        )
        readBuffer.buffer.reset(bytes.size)
        for (b in bytes) {
            readBuffer.buffer.writeByte(b.toInt())
        }
        readBuffer.buffer.setIndex(0)
        return CoreDocument().apply { initFromBuffer(readBuffer) }
    }

    @Test
    fun root_emitsBalancedRootComponent() {
        val writer = createWriter()
        writer.root()

        val roots = parseDocument(writer).operations.filterIsInstance<RootLayoutComponent>()
        assertThat(roots).hasSize(1)
    }

    @Test
    fun root_closesContainerWhenContentThrows() {
        val writer = createWriter()
        assertFailsWith<IllegalStateException> { writer.root { error("boom") } }

        val roots = parseDocument(writer).operations.filterIsInstance<RootLayoutComponent>()
        assertThat(roots).hasSize(1)
    }
}
