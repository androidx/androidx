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

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import java.security.UnrecoverableEntryException
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/**
 * Production [RequestStateKeyProvider] backed by Android Keystore.
 *
 * Generates a per-install AES-256-GCM key on first use under [KEY_ALIAS] with randomized encryption
 * enabled so Keystore generates a fresh IV on every encryption.
 */
internal object AndroidKeyStoreRequestStateKeyProvider : RequestStateKeyProvider {
    // Standard Android platform JCA provider name (must be "AndroidKeyStore"); AppFunctions keys
    // are isolated per-UID by Keystore and namespaced via KEY_ALIAS.
    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    internal const val KEY_ALIAS = "androidx.appfunctions.requestState.v1"
    private const val KEY_SIZE_BITS = 256
    private val lock = Any()

    override fun getOrCreateKey(): SecretKey =
        synchronized(lock) {
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            val existingKey =
                try {
                    (keyStore.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)?.secretKey
                } catch (_: UnrecoverableEntryException) {
                    null
                }
            if (existingKey != null) {
                return existingKey
            }
            if (keyStore.containsAlias(KEY_ALIAS)) {
                keyStore.deleteEntry(KEY_ALIAS)
            }
            val keyGenerator =
                KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
            val spec =
                KeyGenParameterSpec.Builder(
                        KEY_ALIAS,
                        KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                    )
                    .setKeySize(KEY_SIZE_BITS)
                    // GCM provides authenticated encryption (confidentiality + integrity) so
                    // callers can neither read the app's requestState nor tamper with the sealed
                    // bytes or bound function identifier/parameters.
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    // Required for GCM.
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    // Forces Keystore to generate a fresh random IV on every encryption so sealing
                    // identical requestState across rounds produces distinct ciphertexts and avoids
                    // catastrophic GCM nonce reuse.
                    .setRandomizedEncryptionRequired(true)
                    .build()
            keyGenerator.init(spec)
            keyGenerator.generateKey()
        }
}
