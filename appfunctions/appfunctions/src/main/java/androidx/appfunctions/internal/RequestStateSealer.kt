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

package androidx.appfunctions.internal

import android.os.Build
import android.os.PersistableBundle
import androidx.annotation.RequiresApi
import androidx.appfunctions.AppFunctionData
import androidx.appfunctions.AppFunctionInvalidArgumentException
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec

/**
 * Seals and verifies per-round elicitation [PersistableBundle] state using AES-256-GCM.
 *
 * Sealed bytes bind the state to the function identifier, a canonical digest of the function
 * parameters, and an optional expiration timestamp.
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal class RequestStateSealer(
    private val keyProvider: RequestStateKeyProvider = AndroidKeyStoreRequestStateKeyProvider,
    private val clock: () -> Long = System::currentTimeMillis,
) {

    /**
     * Encrypts and authenticates [state] bound to [functionIdentifier], a canonical digest of
     * [functionParameters], and an optional [ttlMillis].
     *
     * @param ttlMillis optional positive time-to-live in milliseconds; if `null`, the sealed state
     *   does not expire. Must be at least `1` when provided.
     * @throws IllegalArgumentException if [ttlMillis] is not positive, or if [functionParameters]
     *   cannot be canonically encoded.
     */
    fun seal(
        state: PersistableBundle,
        functionIdentifier: String,
        functionParameters: AppFunctionData,
        ttlMillis: Long? = null,
    ): ByteArray {
        val expiresAtMillis =
            if (ttlMillis != null) {
                require(ttlMillis >= 1L) { "ttlMillis must be positive, got $ttlMillis" }
                val now = clock()
                if (now >= 0 && Long.MAX_VALUE - now < ttlMillis) Long.MAX_VALUE
                else now + ttlMillis
            } else {
                null
            }
        val bundleBytes = serializeBundle(state)
        val argsDigest = sha256(AppFunctionDataCanonicalizer.canonicalBytes(functionParameters))

        val envelope =
            encodeEnvelope(
                expiresAtMillis = expiresAtMillis,
                functionIdentifier = functionIdentifier,
                argsDigest = argsDigest,
                bundleBytes = bundleBytes,
            )

        val cipher = Cipher.getInstance(CIPHER_TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, keyProvider.getOrCreateKey())
        cipher.updateAAD(AAD)
        val iv = cipher.iv
        check(iv != null && iv.size == GCM_IV_LENGTH_BYTES) {
            "Expected $GCM_IV_LENGTH_BYTES-byte GCM IV, got ${iv?.size}"
        }
        val ciphertext = cipher.doFinal(envelope)
        return iv + ciphertext
    }

    /**
     * Verifies and decrypts [sealedBytes] against [functionIdentifier], [functionParameters], and
     * the optional expiration timestamp.
     *
     * @throws AppFunctionInvalidArgumentException if decryption, authentication, binding, or
     *   expiration checks fail.
     */
    fun unseal(
        sealedBytes: ByteArray,
        functionIdentifier: String,
        functionParameters: AppFunctionData,
    ): PersistableBundle {
        if (sealedBytes.size <= GCM_IV_LENGTH_BYTES + GCM_TAG_LENGTH_BYTES) {
            throw AppFunctionInvalidArgumentException(INVALID_REQUEST_STATE_MESSAGE)
        }

        val iv = sealedBytes.copyOfRange(0, GCM_IV_LENGTH_BYTES)
        val ciphertext = sealedBytes.copyOfRange(GCM_IV_LENGTH_BYTES, sealedBytes.size)
        val key = keyProvider.getOrCreateKey()

        val plaintext =
            try {
                val cipher = Cipher.getInstance(CIPHER_TRANSFORMATION)
                cipher.init(
                    Cipher.DECRYPT_MODE,
                    key,
                    GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv),
                )
                cipher.updateAAD(AAD)
                cipher.doFinal(ciphertext)
            } catch (_: GeneralSecurityException) {
                throw AppFunctionInvalidArgumentException(INVALID_REQUEST_STATE_MESSAGE)
            }

        val envelope =
            decodeEnvelope(plaintext)
                ?: throw AppFunctionInvalidArgumentException(INVALID_REQUEST_STATE_MESSAGE)

        if (envelope.functionIdentifier != functionIdentifier) {
            throw AppFunctionInvalidArgumentException(
                "requestState does not match function '$functionIdentifier'"
            )
        }
        val canonicalParameters =
            try {
                AppFunctionDataCanonicalizer.canonicalBytes(functionParameters)
            } catch (_: IllegalArgumentException) {
                throw AppFunctionInvalidArgumentException(INVALID_REQUEST_STATE_MESSAGE)
            }
        val expectedArgsDigest = sha256(canonicalParameters)
        if (!MessageDigest.isEqual(envelope.argsDigest, expectedArgsDigest)) {
            throw AppFunctionInvalidArgumentException(
                "requestState does not match functionParameters for function '$functionIdentifier'"
            )
        }
        val expiresAtMillis = envelope.expiresAtMillis
        if (expiresAtMillis != null && clock() >= expiresAtMillis) {
            throw AppFunctionInvalidArgumentException(
                "requestState for function '$functionIdentifier' has expired"
            )
        }

        return try {
            PersistableBundle.readFromStream(ByteArrayInputStream(envelope.bundleBytes))
        } catch (_: Exception) {
            throw AppFunctionInvalidArgumentException(INVALID_REQUEST_STATE_MESSAGE)
        }
    }

    private fun serializeBundle(bundle: PersistableBundle): ByteArray {
        val baos = ByteArrayOutputStream()
        bundle.writeToStream(baos)
        return baos.toByteArray()
    }

    private fun encodeEnvelope(
        expiresAtMillis: Long?,
        functionIdentifier: String,
        argsDigest: ByteArray,
        bundleBytes: ByteArray,
    ): ByteArray {
        val baos = ByteArrayOutputStream()
        DataOutputStream(baos).use { out ->
            out.writeByte(ENVELOPE_VERSION)
            out.writeBoolean(expiresAtMillis != null)
            if (expiresAtMillis != null) {
                out.writeLong(expiresAtMillis)
            }
            val idBytes = functionIdentifier.toByteArray(Charsets.UTF_8)
            out.writeInt(idBytes.size)
            out.write(idBytes)
            out.writeInt(argsDigest.size)
            out.write(argsDigest)
            out.writeInt(bundleBytes.size)
            out.write(bundleBytes)
        }
        return baos.toByteArray()
    }

    private fun decodeEnvelope(plaintext: ByteArray): Envelope? {
        return try {
            val bais = ByteArrayInputStream(plaintext)
            DataInputStream(bais).use { input ->
                val version = input.readByte().toInt()
                if (version != ENVELOPE_VERSION) return null
                val hasExpiration = input.readBoolean()
                val expiresAtMillis = if (hasExpiration) input.readLong() else null
                val idBytes = readLengthPrefixedBytes(input, bais.available()) ?: return null
                val functionIdentifier = String(idBytes, Charsets.UTF_8)
                val argsDigest = readLengthPrefixedBytes(input, SHA256_LENGTH_BYTES) ?: return null
                if (argsDigest.size != SHA256_LENGTH_BYTES) return null
                val bundleBytes = readLengthPrefixedBytes(input, bais.available()) ?: return null
                // Reject trailing unexpected bytes.
                if (bais.available() != 0) return null
                Envelope(
                    expiresAtMillis = expiresAtMillis,
                    functionIdentifier = functionIdentifier,
                    argsDigest = argsDigest,
                    bundleBytes = bundleBytes,
                )
            }
        } catch (_: IOException) {
            null
        }
    }

    private fun readLengthPrefixedBytes(input: DataInputStream, maxLength: Int): ByteArray? {
        val length = input.readInt()
        if (length < 0 || length > maxLength) return null
        val bytes = ByteArray(length)
        input.readFully(bytes)
        return bytes
    }

    private fun sha256(bytes: ByteArray): ByteArray =
        MessageDigest.getInstance("SHA-256").digest(bytes)

    private class Envelope(
        val expiresAtMillis: Long?,
        val functionIdentifier: String,
        val argsDigest: ByteArray,
        val bundleBytes: ByteArray,
    )

    internal companion object {
        internal const val ENVELOPE_VERSION: Int = 1
        internal const val INVALID_REQUEST_STATE_MESSAGE: String = "Invalid requestState"

        private const val CIPHER_TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_IV_LENGTH_BYTES = 12
        private const val GCM_TAG_LENGTH_BITS = 128
        private const val GCM_TAG_LENGTH_BYTES = GCM_TAG_LENGTH_BITS / 8
        private const val SHA256_LENGTH_BYTES = 32
        private val AAD: ByteArray =
            "androidx.appfunctions.requestState.v1".toByteArray(Charsets.UTF_8)
    }
}
