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

package androidx.credentials.providerevents.internal

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.google.common.truth.Truth.assertThat
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@SmallTest
class UriUtilsTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val transferDir = File(context.cacheDir, "import_export_temp")

    @After
    fun tearDown() {
        transferDir.deleteRecursively()
    }

    @Test
    fun generateCredentialTransferFile_createsEmptyFileInTransferDir() {
        val file = UriUtils.generateCredentialTransferFile(context)

        assertThat(file).isNotNull()
        assertThat(file!!.exists()).isTrue()
        assertThat(file.length()).isEqualTo(0)
        assertThat(file.parentFile).isEqualTo(transferDir)
    }

    @Test
    fun generateCredentialTransferFile_deletesResidualFilesAndUsesUniqueNames() {
        transferDir.mkdirs()
        val residual = File(transferDir, "tempImportedCredentials").apply { writeText("secret") }
        val first = UriUtils.generateCredentialTransferFile(context)!!

        val second = UriUtils.generateCredentialTransferFile(context)!!

        assertThat(residual.exists()).isFalse()
        assertThat(first.exists()).isFalse()
        assertThat(second.exists()).isTrue()
        assertThat(second.name).isNotEqualTo(first.name)
        assertThat(transferDir.listFiles()!!.map { it.name }).containsExactly(second.name)
    }

    @Test
    fun writeToUri_thenReadFromUri_roundTrips() {
        val file = UriUtils.generateCredentialTransferFile(context)!!
        val uri = Uri.fromFile(file)

        UriUtils.writeToUri(uri, PAYLOAD, context)

        assertThat(UriUtils.readFromUri(uri, context)).isEqualTo(PAYLOAD)
    }

    @Test
    fun readFromUri_payloadAtLimit_returnsPayload() {
        val file = UriUtils.generateCredentialTransferFile(context)!!
        val uri = Uri.fromFile(file)
        UriUtils.writeToUri(uri, PAYLOAD, context)

        val result = UriUtils.readFromUri(uri, context, maxBytes = PAYLOAD.length.toLong())

        assertThat(result).isEqualTo(PAYLOAD)
    }

    @Test
    fun readFromUri_payloadExceedsLimit_throwsIOException() {
        val file = UriUtils.generateCredentialTransferFile(context)!!
        val uri = Uri.fromFile(file)
        UriUtils.writeToUri(uri, PAYLOAD, context)

        assertThrows(IOException::class.java) {
            UriUtils.readFromUri(uri, context, maxBytes = PAYLOAD.length.toLong() - 1)
        }
    }

    @Test
    fun readFromUri_missingFile_throwsIOException() {
        val missing = File(transferDir, "missing.json")

        assertThrows(IOException::class.java) {
            UriUtils.readFromUri(Uri.fromFile(missing), context)
        }
    }

    @Test
    fun readBounded_streamExceedsLimit_throwsIOException() {
        val stream = ByteArrayInputStream(PAYLOAD.toByteArray())

        assertThrows(IOException::class.java) {
            UriUtils.readBounded(stream, maxBytes = PAYLOAD.length.toLong() - 1)
        }
    }

    @Test
    fun readBounded_streamAtLimit_returnsPayload() {
        val stream = ByteArrayInputStream(PAYLOAD.toByteArray())

        val result = UriUtils.readBounded(stream, maxBytes = PAYLOAD.length.toLong())

        assertThat(result).isEqualTo(PAYLOAD)
    }

    private companion object {
        const val PAYLOAD = "{\"items\":[{\"id\":\"one\"}]}"
    }
}
