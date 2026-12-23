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

package androidx.glance.adaptive.core.templates

import android.app.Activity
import androidx.glance.adaptive.core.action.GlanceAdaptiveAction
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

@RunWith(JUnit4::class)
class AppHeaderButtonTest {

    @Test
    fun adaptiveButton_storesFieldsAndDefaultsToNoAction() {
        val button = AppHeaderButton(REFRESH_ICON, AdaptiveText("Refresh"))

        assertThat(button.icon).isEqualTo(REFRESH_ICON)
        assertThat(button.label).isEqualTo(AdaptiveText("Refresh"))
        assertThat(button.action).isNull()
        assertThat(button.toString())
            .isEqualTo(
                "AppHeaderButton(icon=AdaptiveIcon(resId=1), " +
                    "label=AdaptiveText(text=Refresh, redactedText=null), action=null)"
            )
    }

    @Test
    fun adaptiveButton_equalsAndHashCode_compareAllProperties() {
        val button = AppHeaderButton(REFRESH_ICON, AdaptiveText("Refresh"), REFRESH)

        assertThat(button)
            .isEqualTo(AppHeaderButton(REFRESH_ICON, AdaptiveText("Refresh"), REFRESH))
        assertThat(button.hashCode())
            .isEqualTo(AppHeaderButton(REFRESH_ICON, AdaptiveText("Refresh"), REFRESH).hashCode())
        assertThat(button)
            .isNotEqualTo(
                AppHeaderButton(AdaptiveIcon.fromResource(2), AdaptiveText("Refresh"), REFRESH)
            )
        assertThat(button)
            .isNotEqualTo(AppHeaderButton(REFRESH_ICON, AdaptiveText("Sync"), REFRESH))
        assertThat(button)
            .isNotEqualTo(AppHeaderButton(REFRESH_ICON, AdaptiveText("Refresh", "Action"), REFRESH))
        assertThat(button).isNotEqualTo(AppHeaderButton(REFRESH_ICON, AdaptiveText("Refresh")))
    }

    private companion object {
        val REFRESH_ICON = AdaptiveIcon.fromResource(1)
        val REFRESH = GlanceAdaptiveAction.LaunchAction<Activity>()
    }
}
