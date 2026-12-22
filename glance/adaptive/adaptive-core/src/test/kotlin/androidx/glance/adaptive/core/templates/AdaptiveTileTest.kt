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
class AdaptiveTileTest {

    @Test
    fun actionTile_defaultsToInactiveWithoutCaptionOrAction() {
        val tile = ActionTile(GARAGE_ICON, AdaptiveText("Garage Door"))

        assertThat(tile).isInstanceOf(AdaptiveTile::class.java)
        assertThat(tile.icon).isEqualTo(GARAGE_ICON)
        assertThat(tile.label).isEqualTo(AdaptiveText("Garage Door"))
        assertThat(tile.caption).isNull()
        assertThat(tile.isActive).isFalse()
        assertThat(tile.action).isNull()
        assertThat(tile.toString())
            .isEqualTo(
                "ActionTile(icon=AdaptiveIcon(resId=1), " +
                    "label=AdaptiveText(text=Garage Door, redactedText=null), caption=null, " +
                    "isActive=false, action=null)"
            )
    }

    @Test
    fun actionTile_equalsAndHashCode_compareAllProperties() {
        val tile =
            ActionTile(GARAGE_ICON, AdaptiveText("Garage Door"), OPEN, isActive = true, TOGGLE)

        assertThat(tile)
            .isEqualTo(ActionTile(GARAGE_ICON, AdaptiveText("Garage Door"), OPEN, true, TOGGLE))
        assertThat(tile.hashCode())
            .isEqualTo(
                ActionTile(GARAGE_ICON, AdaptiveText("Garage Door"), OPEN, true, TOGGLE).hashCode()
            )
        assertThat(tile)
            .isNotEqualTo(
                ActionTile(
                    AdaptiveIcon.fromResource(2),
                    AdaptiveText("Garage Door"),
                    OPEN,
                    true,
                    TOGGLE,
                )
            )
        assertThat(tile)
            .isNotEqualTo(ActionTile(GARAGE_ICON, AdaptiveText("Gate"), OPEN, true, TOGGLE))
        assertThat(tile)
            .isNotEqualTo(
                ActionTile(
                    GARAGE_ICON,
                    AdaptiveText("Garage Door"),
                    AdaptiveText("Closed"),
                    true,
                    TOGGLE,
                )
            )
        assertThat(tile)
            .isNotEqualTo(ActionTile(GARAGE_ICON, AdaptiveText("Garage Door"), OPEN, false, TOGGLE))
        assertThat(tile)
            .isNotEqualTo(ActionTile(GARAGE_ICON, AdaptiveText("Garage Door"), OPEN, true))
    }

    private companion object {
        val GARAGE_ICON = AdaptiveIcon.fromResource(1)
        val OPEN = AdaptiveText("Open")
        val TOGGLE = GlanceAdaptiveAction.LaunchAction<Activity>()
    }
}
