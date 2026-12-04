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

import androidx.collection.MutableObjectIntMap
import androidx.collection.objectIntMapOf
import androidx.glance.adaptive.core.selection.GlanceSurface
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@Config(sdk = [Config.TARGET_SDK])
@RunWith(RobolectricTestRunner::class)
class WidgetInstanceInfoTest {

    private val surfaceHome = GlanceSurface.fromTag("home_screen")
    private val surfaceLock = GlanceSurface.fromTag("lock_screen")

    @Test
    fun defaultValues_areExpected() {
        val info = WidgetInstanceInfo(widgetName = "test_widget", widgetId = "instance_123")

        assertThat(info.widgetName).isEqualTo("test_widget")
        assertThat(info.widgetId).isEqualTo("instance_123")
        assertThat(info.placementsPerSurface.isEmpty()).isTrue()
        assertThat(info.placementsPerSurface.size).isEqualTo(0)
    }

    @Test
    fun customValues_areRetained() {
        val placements = objectIntMapOf(surfaceHome, 2, surfaceLock, 1)
        val info =
            WidgetInstanceInfo(
                widgetName = "weather_widget",
                widgetId = "weather_bucharest",
                placementsPerSurface = placements,
            )

        assertThat(info.widgetName).isEqualTo("weather_widget")
        assertThat(info.widgetId).isEqualTo("weather_bucharest")
        assertThat(info.placementsPerSurface).isEqualTo(placements)
    }

    @Test
    fun equalsAndHashCode_behaveCorrectly() {
        val placements1 = objectIntMapOf(surfaceHome, 1)
        val placements2 = objectIntMapOf(surfaceHome, 1)

        val info1 = WidgetInstanceInfo("name", "id", placements1)
        val info2 = WidgetInstanceInfo("name", "id", placements2)

        assertThat(info1).isEqualTo(info2)
        assertThat(info1.hashCode()).isEqualTo(info2.hashCode())

        // Different widgetName
        val diffName = WidgetInstanceInfo("other_name", "id", placements1)
        assertThat(info1).isNotEqualTo(diffName)

        // Different widgetId
        val diffId = WidgetInstanceInfo("name", "other_id", placements1)
        assertThat(info1).isNotEqualTo(diffId)

        // Different placementsPerSurface
        val diffPlacements = WidgetInstanceInfo("name", "id", objectIntMapOf(surfaceLock, 1))
        assertThat(info1).isNotEqualTo(diffPlacements)
    }

    @Test
    fun defensiveCopy_mutablePlacementsMapIsNotAffectedByExternalMutation() {
        val mutablePlacements = MutableObjectIntMap<GlanceSurface>().apply { put(surfaceHome, 1) }
        val info =
            WidgetInstanceInfo(
                widgetName = "widget",
                widgetId = "id",
                placementsPerSurface = mutablePlacements,
            )

        mutablePlacements.put(surfaceHome, 99)
        assertThat(info.placementsPerSurface.getOrDefault(surfaceHome, 0)).isEqualTo(1)
    }

    @Test
    fun equalsAndHashCode_withDistinctPlacementsInstancesAndInsertionOrder_haveEqualHashCode() {
        val map1 =
            MutableObjectIntMap<GlanceSurface>().apply {
                put(surfaceHome, 2)
                put(surfaceLock, 1)
            }
        val map2 =
            MutableObjectIntMap<GlanceSurface>().apply {
                put(surfaceLock, 1)
                put(surfaceHome, 2)
            }

        val info1 = WidgetInstanceInfo("name", "id", placementsPerSurface = map1)
        val info2 = WidgetInstanceInfo("name", "id", placementsPerSurface = map2)

        assertThat(info1).isEqualTo(info2)
        assertThat(info1.hashCode()).isEqualTo(info2.hashCode())
    }

    @Test
    fun toString_containsClassAndFieldData() {
        val info =
            WidgetInstanceInfo(
                widgetName = "sample_widget",
                widgetId = "sample_id",
                placementsPerSurface = objectIntMapOf(surfaceHome, 3),
            )
        val str = info.toString()
        assertThat(str).contains("WidgetInstanceInfo")
        assertThat(str).contains("widgetName='sample_widget'")
        assertThat(str).contains("widgetId='sample_id'")
        assertThat(str).contains("home_screen")
    }
}
