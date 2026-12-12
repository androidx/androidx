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

package androidx.xr.runtime.testing.internal

import android.content.Context
import androidx.xr.runtime.interfaces.Feature
import androidx.xr.runtime.interfaces.XrDeviceCapabilityProvider
import androidx.xr.runtime.interfaces.XrDeviceCapabilityProviderFactory
import androidx.xr.runtime.interfaces.XrNativeInstanceProvider
import androidx.xr.runtime.testing.XrDeviceTestRule
import kotlin.coroutines.CoroutineContext

internal class FakeXrDeviceCapabilityProviderFactory : XrDeviceCapabilityProviderFactory {

    companion object {
        var xrDeviceTestRule: XrDeviceTestRule? = null
    }

    override var requirements: Set<Feature> = emptySet()

    @Suppress("OVERRIDE_DEPRECATION")
    override fun create(
        context: Context,
        coroutineContext: CoroutineContext,
        nativeInstanceProvider: XrNativeInstanceProvider?,
    ): XrDeviceCapabilityProvider {
        val provider = FakeXrDeviceCapabilityProvider(context)
        xrDeviceTestRule?.capabilityProvider = provider
        return provider
    }
}
