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

import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.IBinder
import androidx.glance.adaptive.core.GlanceAdaptiveUpdateException
import androidx.glance.adaptive.core.GlanceAdaptiveWidgetManager
import androidx.glance.adaptive.core.templates.AdaptiveText
import androidx.glance.adaptive.core.templates.GlanceAdaptiveTemplate
import androidx.glance.adaptive.core.templates.ProgressRing
import androidx.glance.adaptive.core.templates.track.TrackTemplate
import androidx.glance.adaptive.core.templates.track.trackTemplate
import androidx.glance.adaptive.wear.selection.WearWidgetSurface
import androidx.glance.wear.AssociateWithGlanceWearWidget
import androidx.glance.wear.GlanceWearWidget
import androidx.glance.wear.GlanceWearWidgetService
import androidx.glance.wear.WearWidgetData
import androidx.glance.wear.WearWidgetDocument
import androidx.glance.wear.core.ActiveWearWidgetHandle
import androidx.glance.wear.core.ContainerInfo
import androidx.glance.wear.core.WearWidgetParams
import androidx.glance.wear.core.WidgetInstanceId
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import kotlin.coroutines.CoroutineContext
import kotlin.reflect.KClass
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@Config(sdk = [Config.TARGET_SDK])
@RunWith(RobolectricTestRunner::class)
@Suppress("RestrictedApi")
class WearWidgetDelegateTest {

    private lateinit var context: Context
    private val activeWidgetsByClass =
        mutableMapOf<KClass<out GlanceWearWidget>, List<ActiveWearWidgetHandle>>()
    private val triggeredUpdates = mutableListOf<Pair<GlanceAdaptiveWearWidget, WidgetInstanceId>>()
    private val triggeredUpdateAlls = mutableListOf<GlanceAdaptiveWearWidget>()
    private var triggerUpdateFailureForInstance: Map<WidgetInstanceId, Exception> = emptyMap()
    private var triggerUpdateAllFailure: Exception? = null
    private lateinit var delegate: WearWidgetDelegate

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        WearAdaptiveStore.clearForTesting()
        WearWidgetDelegate.resetForTesting()
        activeWidgetsByClass.clear()
        triggeredUpdates.clear()
        triggeredUpdateAlls.clear()
        triggerUpdateFailureForInstance = emptyMap()
        triggerUpdateAllFailure = null

        registerProviderService(AnnotatedAdaptiveService::class.java)
        registerProviderService(LateInitNoArgAdaptiveService::class.java)
        registerProviderService(FallbackPropertyAdaptiveService::class.java)
        registerProviderService(UninitializedPropertyService::class.java)
        registerProviderService(NonAdaptiveWearService::class.java)
        registerProviderService(NonAdaptiveLateInitWearService::class.java)

        delegate =
            WearWidgetDelegate(
                context = context,
                fetchActiveWidgetsImpl = { widgetClass ->
                    activeWidgetsByClass[widgetClass] ?: emptyList()
                },
                triggerUpdateImpl = { widget, instanceId ->
                    triggerUpdateFailureForInstance[instanceId]?.let { throw it }
                    triggeredUpdates.add(widget to instanceId)
                },
                triggerUpdateAllImpl = { widget ->
                    triggerUpdateAllFailure?.let { throw it }
                    triggeredUpdateAlls.add(widget)
                },
            )
    }

    @After
    fun tearDown() {
        WearWidgetDelegate.resetForTesting()
    }

    @Test
    fun factoryFunction_createsManagerBackedByWearWidgetDelegate() {
        val manager = GlanceAdaptiveWidgetManager(context)
        assertThat(manager.delegate).isInstanceOf(WearWidgetDelegate::class.java)
    }

    @Test
    fun resolveAdaptiveWidget_discoversAnnotatedLateInitAndFallbackServices() {
        assertThat(delegate.resolveAdaptiveWidget("annotated_workout"))
            .isInstanceOf(AnnotatedAdaptiveWidget::class.java)
        assertThat(delegate.resolveAdaptiveWidget("lateinit_noarg_workout"))
            .isInstanceOf(LateInitNoArgAdaptiveWidget::class.java)
        assertThat(delegate.resolveAdaptiveWidget("fallback_workout"))
            .isInstanceOf(FallbackAdaptiveWidget::class.java)
    }

    @Test
    fun resolveAdaptiveWidget_annotatedService_doesNotInstantiateService() {
        registerProviderService(ThrowingCtorServiceWithAnnotatedWidget::class.java)
        WearWidgetDelegate.resetForTesting()

        assertThat(delegate.resolveAdaptiveWidget("direct_noarg_workout"))
            .isInstanceOf(DirectNoArgAdaptiveWidget::class.java)
    }

    @Test
    fun resolveAdaptiveWidget_serviceEnabledAfterInitialLookup_rediscoversOnCacheMiss() {
        // Populate the cache before LateEnabledAdaptiveService is registered/enabled
        assertThat(delegate.resolveAdaptiveWidget("annotated_workout"))
            .isInstanceOf(AnnotatedAdaptiveWidget::class.java)

        registerProviderService(LateEnabledAdaptiveService::class.java)

        assertThat(delegate.resolveAdaptiveWidget("late_enabled_workout"))
            .isInstanceOf(LateEnabledAdaptiveWidget::class.java)
    }

    @Test
    fun resolveAdaptiveWidget_lateInitServiceWithCtorArgWidget_throwsIllegalStateException() {
        registerProviderService(CtorArgAdaptiveService::class.java)
        WearWidgetDelegate.resetForTesting()

        val thrown =
            assertThrows(IllegalStateException::class.java) {
                delegate.resolveAdaptiveWidget("annotated_workout")
            }

        assertThat(thrown.message).contains("no-argument constructor")
    }

    @Test
    fun resolveAdaptiveWidget_widgetWithThrowingNoArgCtor_throwsIllegalStateExceptionWithCause() {
        registerProviderService(ThrowingCtorAdaptiveService::class.java)
        WearWidgetDelegate.resetForTesting()

        val thrown =
            assertThrows(IllegalStateException::class.java) {
                delegate.resolveAdaptiveWidget("annotated_workout")
            }

        assertThat(thrown).hasCauseThat().isInstanceOf(IllegalArgumentException::class.java)
    }

    @Test
    fun resolveAdaptiveWidget_blankWidgetName_throwsIllegalStateException() {
        registerProviderService(BlankWidgetNameAdaptiveService::class.java)
        WearWidgetDelegate.resetForTesting()

        assertThrows(IllegalStateException::class.java) {
            delegate.resolveAdaptiveWidget("annotated_workout")
        }
    }

    @Test
    fun resolveAdaptiveWidget_unknownWidgetName_throwsIllegalArgumentException() {
        assertThrows(IllegalArgumentException::class.java) {
            delegate.resolveAdaptiveWidget("non_existent")
        }
    }

    @Test
    fun resolveAdaptiveWidget_duplicateWidgetName_throwsIllegalArgumentException() {
        registerProviderService(DuplicateAnnotatedAdaptiveService::class.java)
        WearWidgetDelegate.resetForTesting()

        assertThrows(IllegalArgumentException::class.java) {
            delegate.resolveAdaptiveWidget("annotated_workout")
        }
    }

    @Test
    fun resolveAdaptiveWidget_swappingServiceForSameWidgetName_returnsNewWidgetWithoutDuplicate() {
        val initial = delegate.resolveAdaptiveWidget("annotated_workout")
        assertThat(initial).isInstanceOf(AnnotatedAdaptiveWidget::class.java)
        assertThat(delegate.resolveAdaptiveWidget("annotated_workout")).isSameInstanceAs(initial)

        context.packageManager.setComponentEnabledSetting(
            ComponentName(context.packageName, AnnotatedAdaptiveService::class.java.name),
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            PackageManager.DONT_KILL_APP,
        )
        registerProviderService(DuplicateAnnotatedAdaptiveService::class.java)

        assertThat(delegate.resolveAdaptiveWidget("annotated_workout"))
            .isInstanceOf(DuplicateAnnotatedAdaptiveWidget::class.java)

        registerProviderService(LateEnabledAdaptiveService::class.java)
        assertThat(delegate.resolveAdaptiveWidget("late_enabled_workout"))
            .isInstanceOf(LateEnabledAdaptiveWidget::class.java)
        assertThat(delegate.resolveAdaptiveWidget("annotated_workout"))
            .isInstanceOf(DuplicateAnnotatedAdaptiveWidget::class.java)
    }

    @Test
    fun resolveAdaptiveWidget_unannotatedNonAdaptiveService_cachesNegativeResult() {
        CountingUnannotatedNonAdaptiveService.instantiationCount = 0
        registerProviderService(CountingUnannotatedNonAdaptiveService::class.java)
        WearWidgetDelegate.resetForTesting()

        assertThat(delegate.resolveAdaptiveWidget("annotated_workout"))
            .isInstanceOf(AnnotatedAdaptiveWidget::class.java)
        assertThat(delegate.resolveAdaptiveWidget("annotated_workout"))
            .isInstanceOf(AnnotatedAdaptiveWidget::class.java)

        assertThat(CountingUnannotatedNonAdaptiveService.instantiationCount).isEqualTo(1)
    }

    @Test
    fun resolveAdaptiveWidget_unrelatedNonWearWidgetService_doesNotInstantiateService() {
        registerProviderService(UnrelatedThrowingCtorService::class.java)
        WearWidgetDelegate.resetForTesting()

        assertThat(delegate.resolveAdaptiveWidget("annotated_workout"))
            .isInstanceOf(AnnotatedAdaptiveWidget::class.java)
    }

    @Test
    fun resolveAdaptiveWidget_unannotatedServiceThrowingErrorInCtor_propagatesError() {
        registerProviderService(ErrorThrowingCtorWearService::class.java)
        WearWidgetDelegate.resetForTesting()

        assertThrows(AssertionError::class.java) {
            delegate.resolveAdaptiveWidget("annotated_workout")
        }
    }

    @Test
    fun pushUpdate_allInstances_storesTemplateClearsInstanceOverridesAndCallsTriggerUpdateAll() =
        runTest {
            val instance1 = WidgetInstanceId("carousel", 10)
            WearAdaptiveStore.putInstanceTemplate(
                "annotated_workout",
                instance1,
                testTrackTemplate("Stale Targeted"),
            )
            val template = testTrackTemplate("Running")

            delegate.pushUpdate(
                widgetName = "annotated_workout",
                currentData = template,
                widgetIds = null,
            )

            assertThat(WearAdaptiveStore.getWidgetNameTemplate("annotated_workout"))
                .isSameInstanceAs(template)
            assertThat(WearAdaptiveStore.getInstanceTemplate("annotated_workout", instance1))
                .isNull()
            assertThat(triggeredUpdateAlls.map { it::class })
                .containsExactly(AnnotatedAdaptiveWidget::class)
            assertThat(triggeredUpdates).isEmpty()
        }

    @Test
    fun pushUpdate_lateInitServiceWithNoArgWidget_instantiatesWidgetAndTriggersUpdateAll() =
        runTest {
            val template = testTrackTemplate("HIIT")

            delegate.pushUpdate(
                widgetName = "lateinit_noarg_workout",
                currentData = template,
                widgetIds = null,
            )

            assertThat(WearAdaptiveStore.getWidgetNameTemplate("lateinit_noarg_workout"))
                .isSameInstanceAs(template)
            assertThat(triggeredUpdateAlls.map { it::class })
                .containsExactly(LateInitNoArgAdaptiveWidget::class)
        }

    @Test
    fun pushUpdate_targeted_storesInstanceTemplateAndUpdatesOnlyMatchingActiveInstances() =
        runTest {
            val instance1 = WidgetInstanceId("carousel", 10)
            val instance2 = WidgetInstanceId("carousel", 20)
            val instance3 = WidgetInstanceId("carousel", 30)

            // Only instance1 and instance3 are currently active on the host surface
            val provider = ComponentName(context, AnnotatedAdaptiveService::class.java)
            activeWidgetsByClass[AnnotatedAdaptiveWidget::class] =
                listOf(
                    ActiveWearWidgetHandle(provider, instance1, ContainerInfo.CONTAINER_TYPE_SMALL),
                    ActiveWearWidgetHandle(provider, instance3, ContainerInfo.CONTAINER_TYPE_LARGE),
                )

            val template = testTrackTemplate("Cycling")
            delegate.pushUpdate(
                widgetName = "annotated_workout",
                currentData = template,
                widgetIds = setOf(instance1.flattenToString(), instance2.flattenToString()),
            )

            assertThat(WearAdaptiveStore.getInstanceTemplate("annotated_workout", instance1))
                .isSameInstanceAs(template)
            assertThat(WearAdaptiveStore.getInstanceTemplate("annotated_workout", instance2))
                .isNull()
            assertThat(WearAdaptiveStore.getInstanceTemplate("annotated_workout", instance3))
                .isNull()
            assertThat(triggeredUpdates.map { (widget, id) -> widget::class to id })
                .containsExactly(AnnotatedAdaptiveWidget::class to instance1)
            assertThat(triggeredUpdateAlls).isEmpty()
        }

    @Test
    fun pushUpdate_allInstancesFailure_throwsGlanceAdaptiveUpdateException() = runTest {
        val rootCause = RuntimeException("IPC failure")
        triggerUpdateAllFailure = rootCause

        val thrown =
            assertThrows(GlanceAdaptiveUpdateException::class.java) {
                runBlocking {
                    delegate.pushUpdate(
                        widgetName = "annotated_workout",
                        currentData = testTrackTemplate("Failed Broadcast"),
                        widgetIds = null,
                    )
                }
            }

        assertThat(thrown.failedWidgetIds).isEmpty()
        assertThat(thrown.allFailedWidgetIdsKnown).isFalse()
        assertThat(thrown).hasCauseThat().isSameInstanceAs(rootCause)
        assertThat(WearAdaptiveStore.getWidgetNameTemplate("annotated_workout")).isNull()
    }

    @Test
    fun pushUpdate_allInstancesFailure_restoresPreviousTemplates() = runTest {
        val instance1 = WidgetInstanceId("carousel", 10)
        val previousBroadcast = testTrackTemplate("Previous Broadcast")
        val previousInstance = testTrackTemplate("Previous Instance")
        WearAdaptiveStore.putWidgetNameTemplate("annotated_workout", previousBroadcast)
        WearAdaptiveStore.putInstanceTemplate("annotated_workout", instance1, previousInstance)
        triggerUpdateAllFailure = RuntimeException("IPC failure")

        assertThrows(GlanceAdaptiveUpdateException::class.java) {
            runBlocking {
                delegate.pushUpdate(
                    widgetName = "annotated_workout",
                    currentData = testTrackTemplate("Failed Broadcast"),
                    widgetIds = null,
                )
            }
        }

        assertThat(WearAdaptiveStore.getWidgetNameTemplate("annotated_workout"))
            .isSameInstanceAs(previousBroadcast)
        assertThat(WearAdaptiveStore.getInstanceTemplate("annotated_workout", instance1))
            .isSameInstanceAs(previousInstance)
    }

    @Test
    fun pushUpdate_allInstancesTimeout_throwsGlanceAdaptiveUpdateExceptionAndRestoresStore() =
        runTest {
            val previous = testTrackTemplate("Previous")
            WearAdaptiveStore.putWidgetNameTemplate("annotated_workout", previous)
            val timeoutDelegate =
                WearWidgetDelegate(
                    context = context,
                    fetchActiveWidgetsImpl = { emptyList() },
                    triggerUpdateImpl = { _, _ -> },
                    triggerUpdateAllImpl = { withTimeout(0.milliseconds) {} },
                )

            val thrown =
                assertThrows(GlanceAdaptiveUpdateException::class.java) {
                    runBlocking {
                        timeoutDelegate.pushUpdate(
                            widgetName = "annotated_workout",
                            currentData = testTrackTemplate("Timed Out"),
                            widgetIds = null,
                        )
                    }
                }

            assertThat(thrown).hasCauseThat().isInstanceOf(TimeoutCancellationException::class.java)
            assertThat(WearAdaptiveStore.getWidgetNameTemplate("annotated_workout"))
                .isSameInstanceAs(previous)
        }

    @Test
    fun pushUpdate_targetedPartialFailure_updatesOthersAndThrowsGlanceAdaptiveUpdateException() =
        runTest {
            val instance1 = WidgetInstanceId("carousel", 10)
            val instance2 = WidgetInstanceId("carousel", 20)
            val provider = ComponentName(context, AnnotatedAdaptiveService::class.java)
            activeWidgetsByClass[AnnotatedAdaptiveWidget::class] =
                listOf(
                    ActiveWearWidgetHandle(provider, instance1, ContainerInfo.CONTAINER_TYPE_SMALL),
                    ActiveWearWidgetHandle(provider, instance2, ContainerInfo.CONTAINER_TYPE_LARGE),
                )
            val rootCause = RuntimeException("Push failed for instance 1")
            triggerUpdateFailureForInstance = mapOf(instance1 to rootCause)

            val thrown =
                assertThrows(GlanceAdaptiveUpdateException::class.java) {
                    runBlocking {
                        delegate.pushUpdate(
                            widgetName = "annotated_workout",
                            currentData = testTrackTemplate("Partial Failure"),
                            widgetIds =
                                setOf(instance1.flattenToString(), instance2.flattenToString()),
                        )
                    }
                }

            assertThat(thrown.failedWidgetIds).containsExactly(instance1.flattenToString())
            assertThat(thrown.allFailedWidgetIdsKnown).isTrue()
            assertThat(thrown).hasCauseThat().isSameInstanceAs(rootCause)
            assertThat(triggeredUpdates.map { (widget, id) -> widget::class to id })
                .containsExactly(AnnotatedAdaptiveWidget::class to instance2)
        }

    @Test
    fun pushUpdate_targetedMultipleFailures_attachesRemainingCausesAsSuppressedOnUpdateException() =
        runTest {
            val instance1 = WidgetInstanceId("carousel", 10)
            val instance2 = WidgetInstanceId("carousel", 20)
            val provider = ComponentName(context, AnnotatedAdaptiveService::class.java)
            activeWidgetsByClass[AnnotatedAdaptiveWidget::class] =
                listOf(
                    ActiveWearWidgetHandle(provider, instance1, ContainerInfo.CONTAINER_TYPE_SMALL),
                    ActiveWearWidgetHandle(provider, instance2, ContainerInfo.CONTAINER_TYPE_LARGE),
                )
            val firstCause = RuntimeException("Push failed for instance 1")
            val secondCause = RuntimeException("Push failed for instance 2")
            triggerUpdateFailureForInstance =
                mapOf(instance1 to firstCause, instance2 to secondCause)

            val thrown =
                assertThrows(GlanceAdaptiveUpdateException::class.java) {
                    runBlocking {
                        delegate.pushUpdate(
                            widgetName = "annotated_workout",
                            currentData = testTrackTemplate("Multiple Failures"),
                            widgetIds =
                                setOf(instance1.flattenToString(), instance2.flattenToString()),
                        )
                    }
                }

            assertThat(thrown.failedWidgetIds)
                .containsExactly(instance1.flattenToString(), instance2.flattenToString())
            assertThat(thrown.allFailedWidgetIdsKnown).isTrue()
            assertThat(thrown).hasCauseThat().isSameInstanceAs(firstCause)
            assertThat(thrown.suppressed.asList()).containsExactly(secondCause)
            assertThat(firstCause.suppressed).isEmpty()
        }

    @Test
    fun pushUpdate_targetedConcurrentlyUnpinnedInstance_removesCachedTemplateAndIgnoresError() =
        runTest {
            val instance1 = WidgetInstanceId("carousel", 10)
            val provider = ComponentName(context, AnnotatedAdaptiveService::class.java)
            activeWidgetsByClass[AnnotatedAdaptiveWidget::class] =
                listOf(
                    ActiveWearWidgetHandle(provider, instance1, ContainerInfo.CONTAINER_TYPE_SMALL)
                )
            val raceDelegate =
                WearWidgetDelegate(
                    context = context,
                    fetchActiveWidgetsImpl = { widgetClass ->
                        activeWidgetsByClass[widgetClass] ?: emptyList()
                    },
                    triggerUpdateImpl = { _, id ->
                        activeWidgetsByClass[AnnotatedAdaptiveWidget::class] = emptyList()
                        throw IllegalArgumentException("Invalid WidgetInstanceId=$id")
                    },
                    triggerUpdateAllImpl = {},
                )

            raceDelegate.pushUpdate(
                widgetName = "annotated_workout",
                currentData = testTrackTemplate("Unpinned Race"),
                widgetIds = setOf(instance1.flattenToString()),
            )

            assertThat(WearAdaptiveStore.getInstanceTemplate("annotated_workout", instance1))
                .isNull()
        }

    @Test
    fun pushUpdate_targetedIllegalArgumentExceptionWhileStillActive_restoresTemplateAndThrows() =
        runTest {
            val instance1 = WidgetInstanceId("carousel", 10)
            val previous = testTrackTemplate("Previous")
            WearAdaptiveStore.putInstanceTemplate("annotated_workout", instance1, previous)
            val provider = ComponentName(context, AnnotatedAdaptiveService::class.java)
            activeWidgetsByClass[AnnotatedAdaptiveWidget::class] =
                listOf(
                    ActiveWearWidgetHandle(provider, instance1, ContainerInfo.CONTAINER_TYPE_SMALL)
                )
            val rendererError = IllegalArgumentException("Bad template argument")
            triggerUpdateFailureForInstance = mapOf(instance1 to rendererError)

            val thrown =
                assertThrows(GlanceAdaptiveUpdateException::class.java) {
                    runBlocking {
                        delegate.pushUpdate(
                            widgetName = "annotated_workout",
                            currentData = testTrackTemplate("Bad"),
                            widgetIds = setOf(instance1.flattenToString()),
                        )
                    }
                }

            assertThat(thrown.failedWidgetIds).containsExactly(instance1.flattenToString())
            assertThat(thrown).hasCauseThat().isSameInstanceAs(rendererError)
            assertThat(WearAdaptiveStore.getInstanceTemplate("annotated_workout", instance1))
                .isSameInstanceAs(previous)
        }

    @Test
    fun pushUpdate_targetedIllegalArgumentExceptionWhenRecheckFails_restoresTemplateAndThrows() =
        runTest {
            val instance1 = WidgetInstanceId("carousel", 10)
            val previous = testTrackTemplate("Previous")
            WearAdaptiveStore.putInstanceTemplate("annotated_workout", instance1, previous)
            val provider = ComponentName(context, AnnotatedAdaptiveService::class.java)
            val rendererError = IllegalArgumentException("Bad template argument")
            val fetchError = RuntimeException("IPC down")
            var fetchCount = 0
            val failingRecheckDelegate =
                WearWidgetDelegate(
                    context = context,
                    fetchActiveWidgetsImpl = {
                        fetchCount++
                        if (fetchCount == 1) {
                            listOf(
                                ActiveWearWidgetHandle(
                                    provider,
                                    instance1,
                                    ContainerInfo.CONTAINER_TYPE_SMALL,
                                )
                            )
                        } else {
                            throw fetchError
                        }
                    },
                    triggerUpdateImpl = { _, _ -> throw rendererError },
                    triggerUpdateAllImpl = {},
                )

            val thrown =
                assertThrows(GlanceAdaptiveUpdateException::class.java) {
                    runBlocking {
                        failingRecheckDelegate.pushUpdate(
                            widgetName = "annotated_workout",
                            currentData = testTrackTemplate("Bad"),
                            widgetIds = setOf(instance1.flattenToString()),
                        )
                    }
                }

            assertThat(thrown.failedWidgetIds).containsExactly(instance1.flattenToString())
            assertThat(thrown).hasCauseThat().isSameInstanceAs(rendererError)
            assertThat(rendererError.suppressed.asList()).containsExactly(fetchError)
            assertThat(WearAdaptiveStore.getInstanceTemplate("annotated_workout", instance1))
                .isSameInstanceAs(previous)
        }

    @Test
    fun pushUpdate_targetedTimeout_continuesRemainingInstancesAndRestoresFailedStore() = runTest {
        val instance1 = WidgetInstanceId("carousel", 10)
        val instance2 = WidgetInstanceId("carousel", 20)
        val previous1 = testTrackTemplate("Previous 1")
        val next = testTrackTemplate("Next")
        WearAdaptiveStore.putInstanceTemplate("annotated_workout", instance1, previous1)
        val provider = ComponentName(context, AnnotatedAdaptiveService::class.java)
        val timeoutDelegate =
            WearWidgetDelegate(
                context = context,
                fetchActiveWidgetsImpl = {
                    listOf(
                        ActiveWearWidgetHandle(
                            provider,
                            instance1,
                            ContainerInfo.CONTAINER_TYPE_SMALL,
                        ),
                        ActiveWearWidgetHandle(
                            provider,
                            instance2,
                            ContainerInfo.CONTAINER_TYPE_LARGE,
                        ),
                    )
                },
                triggerUpdateImpl = { widget, id ->
                    if (id == instance1) {
                        withTimeout(0.milliseconds) {}
                    }
                    triggeredUpdates.add(widget to id)
                },
                triggerUpdateAllImpl = {},
            )

        val thrown =
            assertThrows(GlanceAdaptiveUpdateException::class.java) {
                runBlocking {
                    timeoutDelegate.pushUpdate(
                        widgetName = "annotated_workout",
                        currentData = next,
                        widgetIds = setOf(instance1.flattenToString(), instance2.flattenToString()),
                    )
                }
            }

        assertThat(thrown.failedWidgetIds).containsExactly(instance1.flattenToString())
        assertThat(thrown).hasCauseThat().isInstanceOf(TimeoutCancellationException::class.java)
        assertThat(triggeredUpdates.map { (_, id) -> id }).containsExactly(instance2)
        assertThat(WearAdaptiveStore.getInstanceTemplate("annotated_workout", instance1))
            .isSameInstanceAs(previous1)
        assertThat(WearAdaptiveStore.getInstanceTemplate("annotated_workout", instance2))
            .isSameInstanceAs(next)
    }

    @Test
    fun pushUpdate_targetedCallerTimeout_propagatesCancellation() {
        val instance1 = WidgetInstanceId("carousel", 10)
        val instance2 = WidgetInstanceId("carousel", 20)
        val provider = ComponentName(context, AnnotatedAdaptiveService::class.java)
        val hangingDelegate =
            WearWidgetDelegate(
                context = context,
                fetchActiveWidgetsImpl = {
                    listOf(
                        ActiveWearWidgetHandle(
                            provider,
                            instance1,
                            ContainerInfo.CONTAINER_TYPE_SMALL,
                        ),
                        ActiveWearWidgetHandle(
                            provider,
                            instance2,
                            ContainerInfo.CONTAINER_TYPE_LARGE,
                        ),
                    )
                },
                triggerUpdateImpl = { widget, id ->
                    if (id == instance1) awaitCancellation()
                    triggeredUpdates.add(widget to id)
                },
                triggerUpdateAllImpl = {},
            )

        // Warm up widget cache before starting the short timeout.
        hangingDelegate.resolveAdaptiveWidget("annotated_workout")
        assertThrows(TimeoutCancellationException::class.java) {
            runBlocking {
                withTimeout(200.milliseconds) {
                    hangingDelegate.pushUpdate(
                        widgetName = "annotated_workout",
                        currentData = testTrackTemplate("Cancelled"),
                        widgetIds = setOf(instance1.flattenToString(), instance2.flattenToString()),
                    )
                }
            }
        }
        assertThat(triggeredUpdates).isEmpty()
    }

    @Test
    fun pushUpdate_emptyWidgetIds_isNoOp() = runTest {
        delegate.pushUpdate(
            widgetName = "annotated_workout",
            currentData = testTrackTemplate("Ignored"),
            widgetIds = emptySet(),
        )

        assertThat(WearAdaptiveStore.getWidgetNameTemplate("annotated_workout")).isNull()
        assertThat(triggeredUpdateAlls).isEmpty()
        assertThat(triggeredUpdates).isEmpty()
    }

    @Test(expected = IllegalArgumentException::class)
    fun pushUpdate_blankWidgetId_throwsIllegalArgumentException() = runTest {
        delegate.pushUpdate(
            widgetName = "annotated_workout",
            currentData = testTrackTemplate("Invalid"),
            widgetIds = setOf(" "),
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun pushUpdate_unknownWidgetNameEvenWithEmptyWidgetIds_throwsIllegalArgumentException() =
        runTest {
            delegate.pushUpdate(
                widgetName = "unknown_widget",
                currentData = testTrackTemplate("Invalid"),
                widgetIds = emptySet(),
            )
        }

    @Test
    fun getActiveInstances_returnsActiveGlanceAdaptiveInstancesKeyedByFlattenedInstanceId() =
        runTest {
            val instance1 = WidgetInstanceId("carousel", 1)
            val instance2 = WidgetInstanceId("carousel", 2)
            val otherWearWidgetInstance = WidgetInstanceId("carousel", 4)

            val adaptiveProvider = ComponentName(context, AnnotatedAdaptiveService::class.java)
            val plainProvider = ComponentName(context, NonAdaptiveWearService::class.java)
            activeWidgetsByClass[AnnotatedAdaptiveWidget::class] =
                listOf(
                    ActiveWearWidgetHandle(
                        adaptiveProvider,
                        instance2,
                        ContainerInfo.CONTAINER_TYPE_LARGE,
                    ),
                    ActiveWearWidgetHandle(
                        adaptiveProvider,
                        instance1,
                        ContainerInfo.CONTAINER_TYPE_SMALL,
                    ),
                )
            activeWidgetsByClass[PlainWearWidget::class] =
                listOf(
                    ActiveWearWidgetHandle(
                        plainProvider,
                        otherWearWidgetInstance,
                        ContainerInfo.CONTAINER_TYPE_SMALL,
                    )
                )

            val activeInstances = delegate.getActiveInstances("annotated_workout")

            assertThat(activeInstances).hasSize(2)
            assertThat(activeInstances[0].widgetName).isEqualTo("annotated_workout")
            assertThat(activeInstances[0].widgetId).isEqualTo("carousel:1")
            assertThat(activeInstances[0].placementsPerSurface[WearWidgetSurface.SMALL])
                .isEqualTo(1)
            assertThat(activeInstances[1].widgetName).isEqualTo("annotated_workout")
            assertThat(activeInstances[1].widgetId).isEqualTo("carousel:2")
            assertThat(activeInstances[1].placementsPerSurface[WearWidgetSurface.LARGE])
                .isEqualTo(1)
        }

    @Test
    fun getActiveInstances_aggregatesDistinctHandlesSharingInstanceIdAndDeduplicatesExactMatches() =
        runTest {
            val instance1 = WidgetInstanceId("carousel", 1)
            val provider = ComponentName(context, AnnotatedAdaptiveService::class.java)
            activeWidgetsByClass[AnnotatedAdaptiveWidget::class] =
                listOf(
                    ActiveWearWidgetHandle(provider, instance1, ContainerInfo.CONTAINER_TYPE_SMALL),
                    ActiveWearWidgetHandle(provider, instance1, ContainerInfo.CONTAINER_TYPE_SMALL),
                    ActiveWearWidgetHandle(provider, instance1, ContainerInfo.CONTAINER_TYPE_LARGE),
                )

            val activeInstances = delegate.getActiveInstances("annotated_workout")

            assertThat(activeInstances).hasSize(1)
            assertThat(activeInstances[0].widgetId).isEqualTo("carousel:1")
            assertThat(activeInstances[0].placementsPerSurface[WearWidgetSurface.SMALL])
                .isEqualTo(1)
            assertThat(activeInstances[0].placementsPerSurface[WearWidgetSurface.LARGE])
                .isEqualTo(1)
        }

    @Test
    fun pushUpdateAndGetActiveInstances_useInjectedBackgroundContextAndIgnoreJob() = runTest {
        val expectedName = CoroutineName("wear-bg-test")
        val cancelledJob = Job().apply { cancel() }
        val customContext: CoroutineContext =
            cancelledJob + StandardTestDispatcher(testScheduler) + expectedName
        var pushContextName: CoroutineName? = null
        var fetchContextName: CoroutineName? = null
        val customDelegate =
            WearWidgetDelegate(
                context = context,
                fetchActiveWidgetsImpl = {
                    fetchContextName = currentCoroutineContext()[CoroutineName]
                    emptyList()
                },
                triggerUpdateImpl = { _, _ -> },
                triggerUpdateAllImpl = {
                    pushContextName = currentCoroutineContext()[CoroutineName]
                },
                backgroundCoroutineContext = customContext,
            )

        customDelegate.pushUpdate(
            widgetName = "annotated_workout",
            currentData = testTrackTemplate("Custom Context"),
            widgetIds = null,
        )
        customDelegate.getActiveInstances("annotated_workout")

        assertThat(pushContextName).isEqualTo(expectedName)
        assertThat(fetchContextName).isEqualTo(expectedName)
    }

    private fun registerProviderService(serviceClass: Class<*>) {
        val shadowPm = shadowOf(context.packageManager)
        val component = ComponentName(context.packageName, serviceClass.name)
        shadowPm.addServiceIfNotPresent(component)
        shadowPm.addIntentFilterForService(
            component,
            IntentFilter(GlanceWearWidgetService.ACTION_BIND_WIDGET_PROVIDER),
        )
    }

    class AnnotatedAdaptiveWidget : GlanceAdaptiveWearWidget() {
        override val widgetName: String = "annotated_workout"

        override suspend fun provideTemplate(
            context: Context,
            params: WearWidgetParams,
        ): GlanceAdaptiveTemplate = testTrackTemplate("Default")
    }

    @AssociateWithGlanceWearWidget(AnnotatedAdaptiveWidget::class)
    class AnnotatedAdaptiveService : GlanceWearWidgetService() {
        override val widget: GlanceWearWidget = AnnotatedAdaptiveWidget()
    }

    class LateInitNoArgAdaptiveWidget : GlanceAdaptiveWearWidget() {
        override val widgetName: String = "lateinit_noarg_workout"

        override suspend fun provideTemplate(
            context: Context,
            params: WearWidgetParams,
        ): GlanceAdaptiveTemplate = testTrackTemplate("Injected")
    }

    @AssociateWithGlanceWearWidget(LateInitNoArgAdaptiveWidget::class)
    class LateInitNoArgAdaptiveService : GlanceWearWidgetService() {
        override lateinit var widget: GlanceWearWidget
    }

    class DirectNoArgAdaptiveWidget : GlanceAdaptiveWearWidget() {
        override val widgetName: String = "direct_noarg_workout"

        override suspend fun provideTemplate(
            context: Context,
            params: WearWidgetParams,
        ): GlanceAdaptiveTemplate = testTrackTemplate("Direct")
    }

    @AssociateWithGlanceWearWidget(DirectNoArgAdaptiveWidget::class)
    class ThrowingCtorServiceWithAnnotatedWidget : GlanceWearWidgetService() {
        init {
            throw AssertionError("Annotated service should not be instantiated")
        }

        override val widget: GlanceWearWidget
            get() = error("unreachable")
    }

    class LateEnabledAdaptiveWidget : GlanceAdaptiveWearWidget() {
        override val widgetName: String = "late_enabled_workout"

        override suspend fun provideTemplate(
            context: Context,
            params: WearWidgetParams,
        ): GlanceAdaptiveTemplate = testTrackTemplate("Late")
    }

    @AssociateWithGlanceWearWidget(LateEnabledAdaptiveWidget::class)
    class LateEnabledAdaptiveService : GlanceWearWidgetService() {
        override val widget: GlanceWearWidget = LateEnabledAdaptiveWidget()
    }

    class CtorArgAdaptiveWidget(private val repositoryName: String) : GlanceAdaptiveWearWidget() {
        override val widgetName: String = "ctor_arg_workout"

        override suspend fun provideTemplate(
            context: Context,
            params: WearWidgetParams,
        ): GlanceAdaptiveTemplate = testTrackTemplate(repositoryName)
    }

    @AssociateWithGlanceWearWidget(CtorArgAdaptiveWidget::class)
    class CtorArgAdaptiveService : GlanceWearWidgetService() {
        override lateinit var widget: GlanceWearWidget
    }

    class ThrowingCtorAdaptiveWidget : GlanceAdaptiveWearWidget() {
        override val widgetName: String = "throwing_ctor_workout"

        init {
            throw IllegalArgumentException("Broken constructor")
        }

        override suspend fun provideTemplate(
            context: Context,
            params: WearWidgetParams,
        ): GlanceAdaptiveTemplate = testTrackTemplate("Unreachable")
    }

    @AssociateWithGlanceWearWidget(ThrowingCtorAdaptiveWidget::class)
    class ThrowingCtorAdaptiveService : GlanceWearWidgetService() {
        override lateinit var widget: GlanceWearWidget
    }

    class BlankWidgetNameAdaptiveWidget : GlanceAdaptiveWearWidget() {
        override val widgetName: String = "   "

        override suspend fun provideTemplate(
            context: Context,
            params: WearWidgetParams,
        ): GlanceAdaptiveTemplate = testTrackTemplate("Blank")
    }

    @AssociateWithGlanceWearWidget(BlankWidgetNameAdaptiveWidget::class)
    class BlankWidgetNameAdaptiveService : GlanceWearWidgetService() {
        override lateinit var widget: GlanceWearWidget
    }

    class DuplicateAnnotatedAdaptiveWidget : GlanceAdaptiveWearWidget() {
        override val widgetName: String = "annotated_workout"

        override suspend fun provideTemplate(
            context: Context,
            params: WearWidgetParams,
        ): GlanceAdaptiveTemplate = testTrackTemplate("Duplicate")
    }

    @AssociateWithGlanceWearWidget(DuplicateAnnotatedAdaptiveWidget::class)
    class DuplicateAnnotatedAdaptiveService : GlanceWearWidgetService() {
        override val widget: GlanceWearWidget = DuplicateAnnotatedAdaptiveWidget()
    }

    class FallbackAdaptiveWidget(private val label: String) : GlanceAdaptiveWearWidget() {
        override val widgetName: String = "fallback_workout"

        override suspend fun provideTemplate(
            context: Context,
            params: WearWidgetParams,
        ): GlanceAdaptiveTemplate = testTrackTemplate(label)
    }

    class FallbackPropertyAdaptiveService : GlanceWearWidgetService() {
        override val widget: GlanceWearWidget = FallbackAdaptiveWidget("Fallback")
    }

    class UninitializedPropertyService : GlanceWearWidgetService() {
        override lateinit var widget: GlanceWearWidget
    }

    class PlainWearWidget : GlanceWearWidget() {
        override suspend fun provideWidgetData(
            context: Context,
            params: WearWidgetParams,
        ): WearWidgetData = WearWidgetDocument {}
    }

    @AssociateWithGlanceWearWidget(PlainWearWidget::class)
    class NonAdaptiveWearService : GlanceWearWidgetService() {
        override val widget: GlanceWearWidget = PlainWearWidget()
    }

    @AssociateWithGlanceWearWidget(PlainWearWidget::class)
    class NonAdaptiveLateInitWearService : GlanceWearWidgetService() {
        override lateinit var widget: GlanceWearWidget
    }

    class CountingUnannotatedNonAdaptiveService : GlanceWearWidgetService() {
        init {
            instantiationCount++
        }

        override val widget: GlanceWearWidget = PlainWearWidget()

        companion object {
            var instantiationCount = 0
        }
    }

    class UnrelatedThrowingCtorService : Service() {
        init {
            throw AssertionError("Unrelated non-GlanceWearWidgetService should not be instantiated")
        }

        override fun onBind(intent: Intent?): IBinder? = null
    }

    class ErrorThrowingCtorWearService : GlanceWearWidgetService() {
        init {
            throw AssertionError("Fatal constructor error")
        }

        override val widget: GlanceWearWidget
            get() = error("unreachable")
    }
}

@Suppress("RestrictedApi")
private fun testTrackTemplate(title: String): TrackTemplate = trackTemplate {
    smallVisual(ProgressRing(progress = 0.5f))
    primary(AdaptiveText(title))
}
