/*
 * Copyright 2025 The Android Open Source Project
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
import android.util.Log
import androidx.annotation.RestrictTo
import java.io.BufferedWriter
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStreamWriter
import java.nio.charset.StandardCharsets

/** A util class for reading or writing credentials to URI */
@RestrictTo(RestrictTo.Scope.LIBRARY)
public class UriUtils {
    public companion object {
        private const val CREDENTIAL_TRANSFER_FILE_PATH = "import_export_temp"
        private const val CREDENTIAL_TRANSFER_FILE_PREFIX = "tempImportedCredentials"
        private const val TAG = "UriUtils"

        /**
         * Upper bound on the size of a credential transfer payload read from the importer-owned
         * `Uri`. The payload is read into memory as a single string and validated/parsed as JSON,
         * so the cap must stay well below a standard 192 MB Android app heap limit to prevent
         * `OutOfMemoryError` when an exporter writes an oversized payload.
         */
        private const val MAX_CREDENTIAL_TRANSFER_BYTES: Long = 25L * 1024 * 1024

        /** Write the credentials json into the provided uri. */
        public fun writeToUri(uri: Uri, responseJson: String, context: Context) {
            context.contentResolver.openOutputStream(uri)?.use {
                val writer = BufferedWriter(OutputStreamWriter(it, StandardCharsets.UTF_8))
                writer.write(responseJson)
                writer.flush()
                writer.close()
            }
        }

        /**
         * Read the credentials json from the provided uri.
         *
         * @throws java.io.IOException if the uri cannot be opened or read, or if the payload
         *   exceeds [MAX_CREDENTIAL_TRANSFER_BYTES]
         */
        public fun readFromUri(uri: Uri, context: Context): String =
            readFromUri(uri, context, MAX_CREDENTIAL_TRANSFER_BYTES)

        internal fun readFromUri(uri: Uri, context: Context, maxBytes: Long): String {
            val afd = context.contentResolver.openAssetFileDescriptor(uri, "r") ?: return ""
            afd.use { descriptor ->
                val declaredLength = descriptor.length
                if (declaredLength > maxBytes) {
                    throw IOException("Credential transfer payload exceeds $maxBytes bytes")
                }
                val initialCapacity =
                    if (declaredLength in 1..Int.MAX_VALUE) {
                        declaredLength.toInt()
                    } else {
                        DEFAULT_BUFFER_SIZE
                    }
                descriptor.createInputStream().use { stream ->
                    return readBounded(stream, maxBytes, initialCapacity)
                }
            }
        }

        internal fun readBounded(
            stream: InputStream,
            maxBytes: Long,
            initialCapacity: Int = DEFAULT_BUFFER_SIZE,
        ): String {
            val buffer = ByteArrayOutputStream(initialCapacity)
            val chunk = ByteArray(DEFAULT_BUFFER_SIZE)
            var total = 0L
            while (true) {
                val read = stream.read(chunk)
                if (read < 0) {
                    break
                }
                total += read
                if (total > maxBytes) {
                    throw IOException("Credential transfer payload exceeds $maxBytes bytes")
                }
                buffer.write(chunk, 0, read)
            }
            return buffer.toString(StandardCharsets.UTF_8.name())
        }

        /**
         * Creates a new, uniquely named temp file responsible for credential transfer and returns
         * it. Residual files left behind by earlier sessions (for example when the importer process
         * was killed before the transfer completed) are deleted first so that plaintext credentials
         * do not linger in the cache directory.
         */
        public fun generateCredentialTransferFile(context: Context): File? {
            try {
                val importExportDir = File(context.cacheDir, CREDENTIAL_TRANSFER_FILE_PATH)
                importExportDir.mkdir()
                clearResidualTransferFiles(importExportDir)
                return File.createTempFile(CREDENTIAL_TRANSFER_FILE_PREFIX, null, importExportDir)
            } catch (e: Exception) {
                Log.d(
                    TAG,
                    "Encountered an exception while trying to set up the transfer medium.",
                    e,
                )
            }
            return null
        }

        private fun clearResidualTransferFiles(importExportDir: File) {
            importExportDir.listFiles()?.forEach { residual ->
                if (!residual.delete()) {
                    Log.d(TAG, "Unable to delete residual transfer file ${residual.name}")
                }
            }
        }
    }
}
