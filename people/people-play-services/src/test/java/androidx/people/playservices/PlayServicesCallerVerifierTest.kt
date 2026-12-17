/*
 * Copyright (C) 2026 The Android Open Source Project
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

package androidx.people.playservices

import android.os.Process
import androidx.people.internal.PeopleProviderCallerVerifier
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Config.TARGET_SDK])
class PlayServicesCallerVerifierTest {

    private val context = RuntimeEnvironment.getApplication()

    @Test
    fun isPeopleProvider_forAnAppThatIsNotGooglePlayServices_returnsFalse() {
        assertThat(PlayServicesCallerVerifier().isPeopleProvider(context, Process.myUid()))
            .isFalse()
    }

    @Test
    fun verifier_canBeLoadedByTheNameAndConstructorThatPeopleUses() {
        // Mirrors androidx.people:people, which cannot reference this artifact at compile time.
        val verifier =
            Class.forName("androidx.people.playservices.PlayServicesCallerVerifier")
                .getDeclaredConstructor()
                .newInstance()

        assertThat(verifier).isInstanceOf(PeopleProviderCallerVerifier::class.java)
    }
}
