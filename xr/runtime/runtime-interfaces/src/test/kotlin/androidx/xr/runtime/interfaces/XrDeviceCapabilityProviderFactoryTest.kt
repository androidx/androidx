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

package androidx.xr.runtime.interfaces

import android.content.Context
import com.google.common.truth.Truth.assertThat
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4
import org.mockito.kotlin.mock

@RunWith(JUnit4::class)
class XrDeviceCapabilityProviderFactoryTest {

    private val context = mock<Context>()
    private val backgroundContext = CoroutineName("background")
    private val nativeInstanceProvider = mock<XrNativeInstanceProvider>()
    private val provider = mock<XrDeviceCapabilityProvider>()

    @Test
    fun createProvider_byDefault_returnsProviderFromCreate() = runTest {
        val factory = CreateOnlyFactory(provider)

        val result = factory.createProvider(context, backgroundContext, nativeInstanceProvider)

        assertThat(result).isSameInstanceAs(provider)
    }

    @Test
    fun createProvider_byDefault_passesItsArgumentsToCreate() = runTest {
        val factory = CreateOnlyFactory(provider)

        factory.createProvider(context, backgroundContext, nativeInstanceProvider)

        assertThat(factory.createContext).isSameInstanceAs(context)
        assertThat(factory.createCoroutineContext).isSameInstanceAs(backgroundContext)
        assertThat(factory.createNativeInstanceProvider).isSameInstanceAs(nativeInstanceProvider)
    }

    /** A factory that only implements [create], and records the arguments it was called with. */
    private class CreateOnlyFactory(private val provider: XrDeviceCapabilityProvider) :
        XrDeviceCapabilityProviderFactory {
        override val requirements: Set<Feature> = emptySet()

        var createContext: Context? = null
        var createCoroutineContext: CoroutineContext? = null
        var createNativeInstanceProvider: XrNativeInstanceProvider? = null

        @Suppress("OVERRIDE_DEPRECATION")
        override fun create(
            context: Context,
            coroutineContext: CoroutineContext,
            nativeInstanceProvider: XrNativeInstanceProvider?,
        ): XrDeviceCapabilityProvider {
            createContext = context
            createCoroutineContext = coroutineContext
            createNativeInstanceProvider = nativeInstanceProvider
            return provider
        }
    }
}
