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

import android.app.appsearch.GenericDocument
import android.os.Bundle
import android.os.PersistableBundle
import androidx.appfunctions.AppFunctionData
import androidx.appfunctions.AppFunctionInvalidArgumentException
import androidx.appfunctions.metadata.AppFunctionComponentsMetadata
import androidx.appfunctions.metadata.AppFunctionParameterMetadata
import androidx.appfunctions.metadata.AppFunctionStringTypeMetadata
import com.google.common.truth.Truth.assertThat
import java.io.Serializable
import java.security.KeyStoreException
import java.util.concurrent.TimeUnit
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import kotlin.test.assertFailsWith
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(minSdk = 33)
class RequestStateSealerTest {

    private var currentTimeMillis: Long = 1_700_000_000_000L
    private lateinit var sealer: RequestStateSealer

    @Before
    fun setUp() {
        val key: SecretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        sealer =
            RequestStateSealer(
                keyProvider =
                    object : RequestStateKeyProvider {
                        override fun getOrCreateKey(): SecretKey = key
                    },
                clock = { currentTimeMillis },
            )
    }

    @Test
    fun roundTrip_preservesPersistableBundleTypes() {
        val original =
            PersistableBundle().apply {
                putString("step", "disambiguate")
                putInt("attempt", 2)
                putStringArray("candidates", arrayOf("note-1", "note-2"))
                putPersistableBundle(
                    "nested",
                    PersistableBundle().apply {
                        putString("label", "Groceries")
                        putLong("timestamp", 42L)
                    },
                )
            }
        val params = buildTitleParams("Groceries")

        val sealed = sealer.seal(original, "com.example#deleteNote", params)
        val unsealed = sealer.unseal(sealed, "com.example#deleteNote", params)

        assertThat(unsealed.getString("step")).isEqualTo("disambiguate")
        assertThat(unsealed.getInt("attempt")).isEqualTo(2)
        assertThat(unsealed.getStringArray("candidates"))
            .asList()
            .containsExactly("note-1", "note-2")
            .inOrder()
        val nested = unsealed.getPersistableBundle("nested")
        assertThat(nested).isNotNull()
        assertThat(nested!!.getString("label")).isEqualTo("Groceries")
        assertThat(nested.getLong("timestamp")).isEqualTo(42L)
    }

    @Test
    fun unseal_tamperedByte_throwsInvalidArgument() {
        val params = buildTitleParams("Groceries")
        val sealed =
            sealer.seal(
                PersistableBundle().apply { putString("k", "v") },
                "com.example#deleteNote",
                params,
            )

        // Flip a byte in the ciphertext / GCM tag.
        val tampered =
            sealed.copyOf().apply { this[size - 1] = (this[size - 1].toInt() xor 0x01).toByte() }
        val error =
            assertFailsWith<AppFunctionInvalidArgumentException> {
                sealer.unseal(tampered, "com.example#deleteNote", params)
            }
        assertThat(error.errorMessage).isEqualTo(RequestStateSealer.INVALID_REQUEST_STATE_MESSAGE)

        // Flip a byte in the IV.
        val tamperedIv = sealed.copyOf().apply { this[0] = (this[0].toInt() xor 0x01).toByte() }
        val ivError =
            assertFailsWith<AppFunctionInvalidArgumentException> {
                sealer.unseal(tamperedIv, "com.example#deleteNote", params)
            }
        assertThat(ivError.errorMessage).isEqualTo(RequestStateSealer.INVALID_REQUEST_STATE_MESSAGE)
    }

    @Test
    fun unseal_differentParameters_throwsInvalidArgument() {
        val groceries = buildTitleParams("Groceries")
        val taxReturn = buildTitleParams("Tax Return")

        val sealed =
            sealer.seal(
                PersistableBundle().apply { putString("k", "v") },
                "com.example#deleteNote",
                groceries,
            )

        val error =
            assertFailsWith<AppFunctionInvalidArgumentException> {
                sealer.unseal(sealed, "com.example#deleteNote", taxReturn)
            }
        assertThat(error.errorMessage)
            .isEqualTo(
                "requestState does not match functionParameters for function 'com.example#deleteNote'"
            )
    }

    @Test
    fun unseal_differentFunctionIdentifier_throwsInvalidArgument() {
        val params = buildTitleParams("Groceries")
        val sealed =
            sealer.seal(
                PersistableBundle().apply { putString("k", "v") },
                "com.example#deleteNote",
                params,
            )

        val error =
            assertFailsWith<AppFunctionInvalidArgumentException> {
                sealer.unseal(sealed, "com.example#archiveNote", params)
            }
        assertThat(error.errorMessage)
            .isEqualTo("requestState does not match function 'com.example#archiveNote'")
    }

    @Test
    fun unseal_noTtl_doesNotExpire() {
        val params = buildTitleParams("Groceries")
        val sealed =
            sealer.seal(
                PersistableBundle().apply { putString("k", "v") },
                "com.example#deleteNote",
                params,
            )

        currentTimeMillis += TimeUnit.DAYS.toMillis(30)
        val unsealed = sealer.unseal(sealed, "com.example#deleteNote", params)
        assertThat(unsealed.getString("k")).isEqualTo("v")
    }

    @Test
    fun unseal_withTtl_expiresAtDeadline() {
        val params = buildTitleParams("Groceries")
        val ttlMillis = TimeUnit.MINUTES.toMillis(10)
        val sealed =
            sealer.seal(
                PersistableBundle().apply { putString("k", "v") },
                "com.example#deleteNote",
                params,
                ttlMillis = ttlMillis,
            )

        // Just before expiry: still valid.
        currentTimeMillis += ttlMillis - 1
        val stillValid = sealer.unseal(sealed, "com.example#deleteNote", params)
        assertThat(stillValid.getString("k")).isEqualTo("v")

        // At expiry: rejected.
        currentTimeMillis += 1
        val error =
            assertFailsWith<AppFunctionInvalidArgumentException> {
                sealer.unseal(sealed, "com.example#deleteNote", params)
            }
        assertThat(error.errorMessage)
            .isEqualTo("requestState for function 'com.example#deleteNote' has expired")
    }

    @Test
    fun unseal_expiredStateForDifferentFunction_checksBindingBeforeExpiration() {
        val params = buildTitleParams("Groceries")
        val ttlMillis = TimeUnit.MINUTES.toMillis(10)
        val sealed =
            sealer.seal(
                PersistableBundle().apply { putString("k", "v") },
                "com.example#deleteNote",
                params,
                ttlMillis = ttlMillis,
            )

        currentTimeMillis += ttlMillis
        val error =
            assertFailsWith<AppFunctionInvalidArgumentException> {
                sealer.unseal(sealed, "com.example#archiveNote", params)
            }
        assertThat(error.errorMessage)
            .isEqualTo("requestState does not match function 'com.example#archiveNote'")
    }

    @Test
    fun seal_nonPositiveTtl_throwsIllegalArgument() {
        val params = buildTitleParams("Groceries")
        val state = PersistableBundle().apply { putString("k", "v") }

        assertFailsWith<IllegalArgumentException> {
            sealer.seal(state, "com.example#deleteNote", params, ttlMillis = 0)
        }
        assertFailsWith<IllegalArgumentException> {
            sealer.seal(state, "com.example#deleteNote", params, ttlMillis = -1)
        }
    }

    @Test
    fun unseal_keyProviderFailure_isNotSwallowedAsInvalidArgument() {
        val params = buildTitleParams("Groceries")
        val sealed =
            sealer.seal(
                PersistableBundle().apply { putString("k", "v") },
                "com.example#deleteNote",
                params,
            )
        val failingSealer =
            RequestStateSealer(
                keyProvider =
                    object : RequestStateKeyProvider {
                        override fun getOrCreateKey(): SecretKey {
                            throw KeyStoreException("Keystore unavailable")
                        }
                    }
            )

        assertFailsWith<KeyStoreException> {
            failingSealer.unseal(sealed, "com.example#deleteNote", params)
        }
    }

    @Test
    fun unseal_uncanonicalizableParameters_throwsInvalidArgument() {
        val params = buildTitleParams("Groceries")
        val sealed =
            sealer.seal(
                PersistableBundle().apply { putString("k", "v") },
                "com.example#deleteNote",
                params,
            )
        val unsupportedParams =
            AppFunctionData(
                GenericDocument.Builder<GenericDocument.Builder<*>>("", "", "").build(),
                Bundle().apply { putSerializable("unsupported", DummySerializable("x")) },
            )

        val error =
            assertFailsWith<AppFunctionInvalidArgumentException> {
                sealer.unseal(sealed, "com.example#deleteNote", unsupportedParams)
            }
        assertThat(error.errorMessage).isEqualTo(RequestStateSealer.INVALID_REQUEST_STATE_MESSAGE)
    }

    private fun buildTitleParams(title: String): AppFunctionData =
        AppFunctionData.Builder(
                listOf(
                    AppFunctionParameterMetadata(
                        name = "title",
                        isRequired = true,
                        dataType = AppFunctionStringTypeMetadata(isNullable = false),
                    )
                ),
                AppFunctionComponentsMetadata(),
            )
            .setString("title", title)
            .build()

    private class DummySerializable(val value: String) : Serializable
}
