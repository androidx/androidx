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

package androidx.glance.adaptive.wear

import androidx.glance.adaptive.core.templates.track.TrackTemplate
import androidx.glance.adaptive.core.templates.track.trackTemplate
import androidx.glance.wear.core.WidgetInstanceId
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@Suppress("RestrictedApi")
@Config(sdk = [Config.TARGET_SDK])
@RunWith(RobolectricTestRunner::class)
class WearAdaptiveStoreTest {

    private fun testTrackTemplate(title: String): TrackTemplate = trackTemplate {
        leading { progressRing(progress = 0.5f) }
        primary { text(title) }
    }

    @Before
    fun setUp() {
        WearAdaptiveStore.clearForTesting()
    }

    @Test
    fun widgetNameAndInstanceTemplates_storedAndRetrievedIndependently() = runTest {
        val widgetNameTemplate = testTrackTemplate("All Instances")
        val instanceTemplate = testTrackTemplate("Instance 1")
        val instance1 = WidgetInstanceId("carousel", 1)
        val instance2 = WidgetInstanceId("carousel", 2)

        WearAdaptiveStore.putWidgetNameTemplate("workout", widgetNameTemplate)
        WearAdaptiveStore.putInstanceTemplate("workout", instance1, instanceTemplate)

        assertThat(WearAdaptiveStore.getWidgetNameTemplate("workout"))
            .isSameInstanceAs(widgetNameTemplate)
        assertThat(WearAdaptiveStore.getWidgetNameTemplate("unknown")).isNull()
        assertThat(WearAdaptiveStore.getInstanceTemplate("workout", instance1))
            .isSameInstanceAs(instanceTemplate)
        assertThat(WearAdaptiveStore.getInstanceTemplate("workout", instance2)).isNull()
        assertThat(WearAdaptiveStore.getInstanceTemplate("other_widget", instance1)).isNull()
    }

    @Test
    fun putWidgetNameTemplate_clearsInstanceTemplatesForSameWidgetNameOnly() = runTest {
        val instance1 = WidgetInstanceId("carousel", 101)
        val workoutInstanceTemplate = testTrackTemplate("Workout Instance")
        val hydrationInstanceTemplate = testTrackTemplate("Hydration Instance")
        val workoutBroadcastTemplate = testTrackTemplate("Workout Broadcast")

        WearAdaptiveStore.putInstanceTemplate("workout", instance1, workoutInstanceTemplate)
        WearAdaptiveStore.putInstanceTemplate("hydration", instance1, hydrationInstanceTemplate)

        WearAdaptiveStore.putWidgetNameTemplate("workout", workoutBroadcastTemplate)

        assertThat(WearAdaptiveStore.getInstanceTemplate("workout", instance1)).isNull()
        assertThat(WearAdaptiveStore.getWidgetNameTemplate("workout"))
            .isSameInstanceAs(workoutBroadcastTemplate)
        assertThat(WearAdaptiveStore.getInstanceTemplate("hydration", instance1))
            .isSameInstanceAs(hydrationInstanceTemplate)
    }

    @Test
    fun removeInstance_cleansOnlyMatchingInstanceAndWidgetName() = runTest {
        val instance1 = WidgetInstanceId("carousel", 101)
        val instance2 = WidgetInstanceId("carousel", 102)
        val template1 = testTrackTemplate("One")
        val template2 = testTrackTemplate("Two")

        WearAdaptiveStore.putInstanceTemplate("workout", instance1, template1)
        WearAdaptiveStore.putInstanceTemplate("workout", instance2, template2)

        WearAdaptiveStore.removeInstance("workout", instance1)
        assertThat(WearAdaptiveStore.getInstanceTemplate("workout", instance1)).isNull()
        assertThat(WearAdaptiveStore.getInstanceTemplate("workout", instance2))
            .isSameInstanceAs(template2)

        WearAdaptiveStore.removeInstance("workout", instance2)
        assertThat(WearAdaptiveStore.getInstanceTemplate("workout", instance2)).isNull()
    }
}
