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

import androidx.glance.adaptive.core.templates.AdaptiveText
import androidx.glance.adaptive.core.templates.ProgressRing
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
        smallVisual(ProgressRing(progress = 0.5f))
        primary(AdaptiveText(title))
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

    @Test
    fun restoreWidgetNameTemplateIfMatches_restoresPreviousAndPreservesConcurrentWrites() =
        runTest {
            val instance1 = WidgetInstanceId("carousel", 1)
            val instance2 = WidgetInstanceId("carousel", 2)
            val oldBroadcast = testTrackTemplate("Old Broadcast")
            val oldInstance1 = testTrackTemplate("Old 1")
            val oldInstance2 = testTrackTemplate("Old 2")
            val failedBroadcast = testTrackTemplate("Failed")
            val concurrentInstance1 = testTrackTemplate("Concurrent 1")

            WearAdaptiveStore.putWidgetNameTemplate("workout", oldBroadcast)
            WearAdaptiveStore.putInstanceTemplate("workout", instance1, oldInstance1)
            WearAdaptiveStore.putInstanceTemplate("workout", instance2, oldInstance2)

            val snapshot = WearAdaptiveStore.putWidgetNameTemplate("workout", failedBroadcast)
            WearAdaptiveStore.putInstanceTemplate("workout", instance1, concurrentInstance1)

            WearAdaptiveStore.restoreWidgetNameTemplateIfMatches("workout", snapshot)

            assertThat(WearAdaptiveStore.getWidgetNameTemplate("workout"))
                .isSameInstanceAs(oldBroadcast)
            assertThat(WearAdaptiveStore.getInstanceTemplate("workout", instance1))
                .isSameInstanceAs(concurrentInstance1)
            assertThat(WearAdaptiveStore.getInstanceTemplate("workout", instance2))
                .isSameInstanceAs(oldInstance2)

            val secondFailed = testTrackTemplate("Failed 2")
            val newerBroadcast = testTrackTemplate("Newer")
            val secondSnapshot = WearAdaptiveStore.putWidgetNameTemplate("workout", secondFailed)
            val newerSnapshot = WearAdaptiveStore.putWidgetNameTemplate("workout", newerBroadcast)
            WearAdaptiveStore.completeWidgetNameBroadcast("workout", newerSnapshot)

            WearAdaptiveStore.restoreWidgetNameTemplateIfMatches("workout", secondSnapshot)

            assertThat(WearAdaptiveStore.getWidgetNameTemplate("workout"))
                .isSameInstanceAs(newerBroadcast)
        }

    @Test
    fun restoreWidgetNameTemplateIfMatches_sameInstanceOverlappingWrite_keepsNewerWrite() =
        runTest {
            val previous = testTrackTemplate("Previous")
            val shared = testTrackTemplate("Shared")
            val prevSnapshot = WearAdaptiveStore.putWidgetNameTemplate("workout", previous)
            WearAdaptiveStore.completeWidgetNameBroadcast("workout", prevSnapshot)

            val olderSnapshot = WearAdaptiveStore.putWidgetNameTemplate("workout", shared)
            val newerSnapshot = WearAdaptiveStore.putWidgetNameTemplate("workout", shared)
            WearAdaptiveStore.completeWidgetNameBroadcast("workout", newerSnapshot)

            // Older push fails after newer push with the same instance succeeded.
            WearAdaptiveStore.restoreWidgetNameTemplateIfMatches("workout", olderSnapshot)

            assertThat(WearAdaptiveStore.getWidgetNameTemplate("workout")).isSameInstanceAs(shared)
        }

    @Test
    fun restoreWidgetNameTemplateIfMatches_instanceRemovedDuringBroadcast_skipsRemovedInstance() =
        runTest {
            val instance1 = WidgetInstanceId("carousel", 1)
            val instance2 = WidgetInstanceId("carousel", 2)
            val oldInstance1 = testTrackTemplate("Old 1")
            val oldInstance2 = testTrackTemplate("Old 2")

            WearAdaptiveStore.putInstanceTemplate("workout", instance1, oldInstance1)
            WearAdaptiveStore.putInstanceTemplate("workout", instance2, oldInstance2)

            val snapshot =
                WearAdaptiveStore.putWidgetNameTemplate("workout", testTrackTemplate("Failed"))
            WearAdaptiveStore.removeInstance("workout", instance1)

            WearAdaptiveStore.restoreWidgetNameTemplateIfMatches("workout", snapshot)

            assertThat(WearAdaptiveStore.getInstanceTemplate("workout", instance1)).isNull()
            assertThat(WearAdaptiveStore.getInstanceTemplate("workout", instance2))
                .isSameInstanceAs(oldInstance2)
        }

    @Test
    fun restoreInstanceTemplateIfMatches_restoresOnlyWhenMatchingGeneration() = runTest {
        val instance1 = WidgetInstanceId("carousel", 1)
        val first = testTrackTemplate("First")
        val failed = testTrackTemplate("Failed")
        val newer = testTrackTemplate("Newer")

        val initialSnapshot = WearAdaptiveStore.putInstanceTemplate("workout", instance1, first)
        assertThat(initialSnapshot.previousTemplate).isNull()
        WearAdaptiveStore.restoreInstanceTemplateIfMatches("workout", instance1, initialSnapshot)
        assertThat(WearAdaptiveStore.getInstanceTemplate("workout", instance1)).isNull()

        WearAdaptiveStore.putInstanceTemplate("workout", instance1, first)
        val failedSnapshot = WearAdaptiveStore.putInstanceTemplate("workout", instance1, failed)
        WearAdaptiveStore.restoreInstanceTemplateIfMatches("workout", instance1, failedSnapshot)
        assertThat(WearAdaptiveStore.getInstanceTemplate("workout", instance1))
            .isSameInstanceAs(first)

        val olderSnapshot = WearAdaptiveStore.putInstanceTemplate("workout", instance1, failed)
        WearAdaptiveStore.putInstanceTemplate("workout", instance1, newer)
        WearAdaptiveStore.restoreInstanceTemplateIfMatches("workout", instance1, olderSnapshot)
        assertThat(WearAdaptiveStore.getInstanceTemplate("workout", instance1))
            .isSameInstanceAs(newer)

        // Same-instance ABA / overlapping retry does not roll back over the newer succeeded push.
        val overlappingOlder = WearAdaptiveStore.putInstanceTemplate("workout", instance1, newer)
        WearAdaptiveStore.putInstanceTemplate("workout", instance1, newer)
        WearAdaptiveStore.restoreInstanceTemplateIfMatches("workout", instance1, overlappingOlder)
        assertThat(WearAdaptiveStore.getInstanceTemplate("workout", instance1))
            .isSameInstanceAs(newer)
    }
}
