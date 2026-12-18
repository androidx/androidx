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

package androidx.xr.runtime

import androidx.xr.runtime.interfaces.XrFlags as XrFlagsInterface
import com.google.common.truth.Truth.assertThat
import kotlin.test.assertFailsWith
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

@OptIn(ExperimentalXrFlagsApi::class)
@RunWith(JUnit4::class)
class XrFlagsTest {

    @After
    fun tearDown() {
        XrFlags.resetForTesting()
    }

    @Test
    fun freezeAndPublish_copiesDefaultFlagValues() {
        XrFlags.freezeAndPublish()

        assertThat(XrFlagsInterface.instance.isLegacyOpenXrEnabled)
            .isEqualTo(XrFlags.isLegacyOpenXrEnabled)
        assertThat(XrFlagsInterface.instance.isSpatialEntitiesEnabled)
            .isEqualTo(XrFlags.isSpatialEntitiesEnabled)
        assertThat(XrFlagsInterface.instance.isForceOpenXrEnabled)
            .isEqualTo(XrFlags.isForceOpenXrEnabled)
        assertThat(XrFlagsInterface.instance.isActivityBindingEnabled)
            .isEqualTo(XrFlags.isActivityBindingEnabled)
    }

    @Test
    fun freezeAndPublish_copiesUpdatedFlagValues() {
        XrFlags.isLegacyOpenXrEnabled = false
        XrFlags.isSpatialEntitiesEnabled = true
        XrFlags.isForceOpenXrEnabled = true
        XrFlags.isActivityBindingEnabled = true

        XrFlags.freezeAndPublish()

        assertThat(XrFlagsInterface.instance.isLegacyOpenXrEnabled)
            .isEqualTo(XrFlags.isLegacyOpenXrEnabled)
        assertThat(XrFlagsInterface.instance.isSpatialEntitiesEnabled)
            .isEqualTo(XrFlags.isSpatialEntitiesEnabled)
        assertThat(XrFlagsInterface.instance.isForceOpenXrEnabled)
            .isEqualTo(XrFlags.isForceOpenXrEnabled)
        assertThat(XrFlagsInterface.instance.isActivityBindingEnabled)
            .isEqualTo(XrFlags.isActivityBindingEnabled)
    }

    @Test
    fun freezeAndPublish_calledTwice_keepsFirstSnapshot() {
        XrFlags.isSpatialEntitiesEnabled = true
        XrFlags.freezeAndPublish()
        val firstInstance = XrFlagsInterface.instance

        XrFlags.freezeAndPublish()

        assertThat(XrFlagsInterface.instance).isSameInstanceAs(firstInstance)
    }

    @Test
    fun setFlag_afterFreezeAndPublish_throwsIllegalStateException() {
        XrFlags.freezeAndPublish()

        assertFailsWith<IllegalStateException> { XrFlags.isSpatialEntitiesEnabled = true }
    }

    @Test
    fun isLegacyOpenXrEnabled_byDefault_isTrue() {
        assertThat(XrFlags.isLegacyOpenXrEnabled).isTrue()
    }

    @Test
    fun isLegacyOpenXrEnabled_whenSetToFalse_returnsFalse() {
        XrFlags.isLegacyOpenXrEnabled = false

        assertThat(XrFlags.isLegacyOpenXrEnabled).isFalse()
    }

    @Test
    fun isSpatialEntitiesEnabled_byDefault_isFalse() {
        assertThat(XrFlags.isSpatialEntitiesEnabled).isFalse()
    }

    @Test
    fun isSpatialEntitiesEnabled_whenSetToTrue_returnsTrue() {
        XrFlags.isSpatialEntitiesEnabled = true

        assertThat(XrFlags.isSpatialEntitiesEnabled).isTrue()
    }

    @Test
    fun isForceOpenXrEnabled_whenSetToTrue_returnsTrue() {
        XrFlags.isForceOpenXrEnabled = true

        assertThat(XrFlags.isForceOpenXrEnabled).isTrue()
    }

    @Test
    fun isActivityBindingEnabled_whenSetToTrue_returnsTrue() {
        XrFlags.isActivityBindingEnabled = true

        assertThat(XrFlags.isActivityBindingEnabled).isTrue()
    }

    @Test
    fun isActivityBindingEnabled_systemPropertyOverride_overridesAppWrite() {
        XrFlags.resetForTesting { key ->
            if (key == "debug.androidx.xr.openxr.activity_binding") "true" else null
        }

        XrFlags.isActivityBindingEnabled = false

        assertThat(XrFlags.isActivityBindingEnabled).isTrue()
    }
}
