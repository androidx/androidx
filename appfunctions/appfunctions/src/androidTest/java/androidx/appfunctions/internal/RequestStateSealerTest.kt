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
import androidx.appfunctions.AppFunctionData
import androidx.appfunctions.metadata.AppFunctionComponentsMetadata
import androidx.appfunctions.metadata.AppFunctionParameterMetadata
import androidx.appfunctions.metadata.AppFunctionStringTypeMetadata
import androidx.test.filters.SdkSuppress
import com.google.common.truth.Truth.assertThat
import java.security.KeyStore
import org.junit.After
import org.junit.Before
import org.junit.Test

@SdkSuppress(minSdkVersion = Build.VERSION_CODES.TIRAMISU)
class RequestStateSealerTest {

    @Before
    fun setUp() {
        deleteTestKey()
    }

    @After
    fun tearDown() {
        deleteTestKey()
    }

    @Test
    fun sealAndUnseal_withAndroidKeyStore_roundTripsWithFreshIv() {
        val sealer = RequestStateSealer(AndroidKeyStoreRequestStateKeyProvider)
        val params =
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
                .setString("title", "Groceries")
                .build()
        val state = PersistableBundle().apply { putString("step", "disambiguate") }

        val sealed1 = sealer.seal(state, "com.example#deleteNote", params)
        val sealed2 = sealer.seal(state, "com.example#deleteNote", params)

        assertThat(sealed1).isNotEqualTo(sealed2)
        assertThat(sealer.unseal(sealed1, "com.example#deleteNote", params).getString("step"))
            .isEqualTo("disambiguate")
        assertThat(sealer.unseal(sealed2, "com.example#deleteNote", params).getString("step"))
            .isEqualTo("disambiguate")
    }

    private fun deleteTestKey() {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        if (keyStore.containsAlias(AndroidKeyStoreRequestStateKeyProvider.KEY_ALIAS)) {
            keyStore.deleteEntry(AndroidKeyStoreRequestStateKeyProvider.KEY_ALIAS)
        }
    }
}
