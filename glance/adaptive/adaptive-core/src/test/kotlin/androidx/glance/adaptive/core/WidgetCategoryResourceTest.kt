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

package androidx.glance.adaptive.core

import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@Config(sdk = [Config.TARGET_SDK])
@RunWith(RobolectricTestRunner::class)
class WidgetCategoryResourceTest {

    @Test
    @Config(sdk = [35])
    fun categoryAllKnownResource_sdk35_includesHomeScreenAndKeyguard() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val allKnown =
            context.resources.getInteger(R.integer.glance_adaptive_widget_category_all_known)

        val expectedBitmask =
            AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN or
                AppWidgetProviderInfo.WIDGET_CATEGORY_KEYGUARD

        assertThat(allKnown).isEqualTo(expectedBitmask)
        assertThat(allKnown).isEqualTo(0x03)
    }

    @Test
    @Config(sdk = [37])
    fun categoryAllKnownResource_sdk37_includesHomeScreenAndKeyguard() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val allKnown =
            context.resources.getInteger(R.integer.glance_adaptive_widget_category_all_known)

        val expectedBitmask =
            AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN or
                AppWidgetProviderInfo.WIDGET_CATEGORY_KEYGUARD

        assertThat(allKnown).isEqualTo(expectedBitmask)
        assertThat(allKnown).isEqualTo(0x03)
    }

    // TODO(b/596931242): Add a @Config(sdk = [38]) test verifying that values-v38 resolves to
    //  0x13 (HOME_SCREEN | KEYGUARD | WIDGET_CATEGORY_XR) once Robolectric supports SDK 38.
}
