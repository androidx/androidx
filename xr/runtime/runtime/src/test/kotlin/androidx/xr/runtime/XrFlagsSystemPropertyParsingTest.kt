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

import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

@OptIn(ExperimentalXrFlagsApi::class)
@RunWith(Parameterized::class)
class XrFlagsSystemPropertyParsingTest(private val testCase: TestCase) {

    data class TestCase(
        val rawPropertyValue: String,
        val appWriteValue: Boolean,
        val expectedEffectiveValue: Boolean,
    ) {
        override fun toString(): String =
            "prop=\"$rawPropertyValue\", app=$appWriteValue -> $expectedEffectiveValue"
    }

    @After
    fun tearDown() {
        XrFlags.resetForTesting()
    }

    @Test
    fun systemPropertyOverride_parsesAndAppliesPrecedence() {
        XrFlags.resetForTesting { key ->
            if (key == USE_SPATIAL_ENTITIES_KEY) testCase.rawPropertyValue else null
        }

        XrFlags.isSpatialEntitiesEnabled = testCase.appWriteValue

        assertThat(XrFlags.isSpatialEntitiesEnabled).isEqualTo(testCase.expectedEffectiveValue)
    }

    companion object {
        private const val USE_SPATIAL_ENTITIES_KEY = "debug.jetpack_xr_natives.use_spatial_entities"

        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun data(): List<TestCase> =
            listOf(
                TestCase(
                    rawPropertyValue = "true",
                    appWriteValue = false,
                    expectedEffectiveValue = true,
                ),
                TestCase(
                    rawPropertyValue = " true ",
                    appWriteValue = false,
                    expectedEffectiveValue = true,
                ),
                TestCase(
                    rawPropertyValue = "1",
                    appWriteValue = false,
                    expectedEffectiveValue = true,
                ),
                TestCase(
                    rawPropertyValue = "TRUE",
                    appWriteValue = false,
                    expectedEffectiveValue = true,
                ),
                TestCase(
                    rawPropertyValue = "y",
                    appWriteValue = false,
                    expectedEffectiveValue = true,
                ),
                TestCase(
                    rawPropertyValue = "yes",
                    appWriteValue = false,
                    expectedEffectiveValue = true,
                ),
                TestCase(
                    rawPropertyValue = "on",
                    appWriteValue = false,
                    expectedEffectiveValue = true,
                ),
                TestCase(
                    rawPropertyValue = "false",
                    appWriteValue = true,
                    expectedEffectiveValue = false,
                ),
                TestCase(
                    rawPropertyValue = "0",
                    appWriteValue = true,
                    expectedEffectiveValue = false,
                ),
                TestCase(
                    rawPropertyValue = "n",
                    appWriteValue = true,
                    expectedEffectiveValue = false,
                ),
                TestCase(
                    rawPropertyValue = "no",
                    appWriteValue = true,
                    expectedEffectiveValue = false,
                ),
                TestCase(
                    rawPropertyValue = "off",
                    appWriteValue = true,
                    expectedEffectiveValue = false,
                ),
                TestCase(
                    rawPropertyValue = "",
                    appWriteValue = true,
                    expectedEffectiveValue = true,
                ),
                TestCase(
                    rawPropertyValue = "invalid",
                    appWriteValue = true,
                    expectedEffectiveValue = true,
                ),
            )
    }
}
