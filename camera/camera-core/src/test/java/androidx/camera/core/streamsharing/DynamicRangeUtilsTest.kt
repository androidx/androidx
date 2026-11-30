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

package androidx.camera.core.streamsharing

import androidx.camera.core.DynamicRange
import androidx.camera.core.DynamicRange.HDR10_10_BIT
import androidx.camera.core.DynamicRange.HLG_10_BIT
import androidx.camera.core.DynamicRange.SDR
import androidx.camera.core.impl.ImageInputConfig.OPTION_INPUT_SUPPORTED_DYNAMIC_RANGES
import androidx.camera.core.impl.UseCaseConfig
import androidx.camera.testing.impl.fakes.FakeUseCaseConfig
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.internal.DoNotInstrument

@RunWith(RobolectricTestRunner::class)
@DoNotInstrument
@Config(sdk = [Config.TARGET_SDK])
class DynamicRangeUtilsTest {

    @Test
    fun resolveSupportedDynamicRanges_noConfigSetsIt_returnsNull() {
        val configs = setOf(createConfig(), createConfig())

        assertThat(DynamicRangeUtils.resolveSupportedDynamicRanges(configs)).isNull()
    }

    @Test
    fun resolveSupportedDynamicRanges_someConfigsNotSettingIt_ignoresThem() {
        val configs = setOf(createConfig(), createConfig(setOf(SDR, HLG_10_BIT)))

        assertThat(DynamicRangeUtils.resolveSupportedDynamicRanges(configs))
            .containsExactly(SDR, HLG_10_BIT)
    }

    @Test
    fun resolveSupportedDynamicRanges_multipleConfigsSetIt_returnsIntersection() {
        val configs =
            setOf(
                createConfig(setOf(SDR, HLG_10_BIT, HDR10_10_BIT)),
                createConfig(setOf(SDR, HLG_10_BIT)),
            )

        assertThat(DynamicRangeUtils.resolveSupportedDynamicRanges(configs))
            .containsExactly(SDR, HLG_10_BIT)
    }

    @Test
    fun resolveSupportedDynamicRanges_noCommonDynamicRange_returnsEmptySet() {
        val configs = setOf(createConfig(setOf(SDR)), createConfig(setOf(HLG_10_BIT)))

        assertThat(DynamicRangeUtils.resolveSupportedDynamicRanges(configs)).isEmpty()
    }

    private fun createConfig(supportedDynamicRanges: Set<DynamicRange>? = null): UseCaseConfig<*> =
        FakeUseCaseConfig.Builder()
            .apply {
                supportedDynamicRanges?.let {
                    mutableConfig.insertOption(OPTION_INPUT_SUPPORTED_DYNAMIC_RANGES, it)
                }
            }
            .useCaseConfig
}
