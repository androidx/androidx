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
import androidx.compose.remote.core.operations.NamedVariable
import androidx.compose.remote.creation.RemoteComposeWriterAndroid
import androidx.compose.remote.creation.platform.AndroidxRcPlatformServices
import androidx.compose.remote.creation.profile.Profile
import androidx.compose.remote.document.RemoteDocumentWriter
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Config.TARGET_SDK])
class RemoteComposeWriterAdapterNamedVariableTest {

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

    private fun parseNamedVariables(writer: RemoteDocumentWriter): List<NamedVariable> {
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
        return CoreDocument()
            .apply { initFromBuffer(readBuffer) }
            .operations
            .filterIsInstance<NamedVariable>()
    }

    @Test
    fun setNamedFloat_writesFloatTypeNamedVariable() {
        val writer = createWriter()
        val floatId = writer.addFloatExpression(1.5f)
        writer.setNamedFloat(floatId, "USER:progress")

        val named = parseNamedVariables(writer).single()
        assertThat(named.mVarId).isEqualTo(floatId.id)
        assertThat(named.mVarName).isEqualTo("USER:progress")
        assertThat(named.mVarType).isEqualTo(NamedVariable.FLOAT_TYPE)
    }

    @Test
    fun setNamedColor_writesColorTypeNamedVariable() {
        val writer = createWriter()
        val colorId = writer.addColorConstant(0xFF112233.toInt())
        writer.setNamedColor(colorId, "USER:accent")

        val named = parseNamedVariables(writer).single()
        assertThat(named.mVarId).isEqualTo(colorId.id)
        assertThat(named.mVarName).isEqualTo("USER:accent")
        assertThat(named.mVarType).isEqualTo(NamedVariable.COLOR_TYPE)
    }

    @Test
    fun setNamedFloatArray_writesFloatArrayTypeNamedVariable() {
        val writer = createWriter()
        val arrayId = writer.addFloatArray(floatArrayOf(1f, 2f, 3f))
        writer.setNamedFloatArray(arrayId, "USER:points")

        val named = parseNamedVariables(writer).single()
        assertThat(named.mVarId).isEqualTo(arrayId.id)
        assertThat(named.mVarName).isEqualTo("USER:points")
        assertThat(named.mVarType).isEqualTo(NamedVariable.FLOAT_ARRAY_TYPE)
    }

    @Test
    fun setNamedBitmap_writesImageTypeNamedVariable() {
        val writer = createWriter()
        val bitmapId = writer.createBitmap(32, 32)
        writer.setNamedBitmap(bitmapId, "USER:icon")

        val named = parseNamedVariables(writer).single()
        assertThat(named.mVarId).isEqualTo(bitmapId.id)
        assertThat(named.mVarName).isEqualTo("USER:icon")
        assertThat(named.mVarType).isEqualTo(NamedVariable.IMAGE_TYPE)
    }
}
