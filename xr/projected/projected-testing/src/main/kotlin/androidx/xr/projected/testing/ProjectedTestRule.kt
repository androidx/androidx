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

package androidx.xr.projected.testing

import android.app.Activity
import android.app.Application
import android.app.PendingIntent
import android.companion.virtual.VirtualDeviceManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.ServiceInfo
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.hardware.display.VirtualDisplayConfig
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.util.SparseIntArray
import androidx.annotation.GuardedBy
import androidx.annotation.RequiresApi
import androidx.annotation.RestrictTo
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.xr.projected.BatteryState
import androidx.xr.projected.ProjectedDeviceController.Capability
import androidx.xr.projected.ProjectedDisplayController
import androidx.xr.projected.ProjectedDisplayController.ProjectedLayoutParamsFlags
import androidx.xr.projected.ProjectedInputEvent.ProjectedInputAction
import androidx.xr.projected.experimental.ExperimentalProjectedApi
import androidx.xr.projected.platform.BatteryState as PlatformBatteryState
import androidx.xr.projected.platform.IEngagementModeService
import androidx.xr.projected.platform.ProjectedDeviceState
import androidx.xr.projected.platform.ProjectedInputEvent
import androidx.xr.projected.platform.ProjectedPermissionRequestState
import org.junit.rules.TestRule
import org.junit.runner.Description
import org.junit.runners.model.MultipleFailureException
import org.junit.runners.model.Statement
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowVirtualDeviceManager
import org.robolectric.shadows.VirtualDeviceParamsBuilder
import org.robolectric.util.ReflectionHelpers

/**
 * Test rule for Projected clients in Robolectric unit tests.
 *
 * This rule only supports Robolectric tests (not on-device instrumentation tests). It uses
 * Robolectric shadows to set up a virtual device and a virtual display via `VirtualDeviceManager`
 * before each test method and ensures they are properly torn down afterward. This allows testing of
 * components that interact with Projected devices.
 *
 * Usage:
 * ```kotlin
 * @RunWith(AndroidJUnit4::class)
 * class MyProjectedFeatureTest {
 *
 *     @get:Rule val projectedTestRule = ProjectedTestRule()
 *
 *     private val context: ContextWrapper = ApplicationProvider.getApplicationContext()
 *
 *     @Test
 *     fun testFeatureWithProjectedDevice() {
 *         // A Projected device is automatically created before this test.
 *         assertThat(ProjectedContext.createProjectedDeviceContext(context)).isNotNull()
 *     }
 *
 *     @Test
 *     fun testFeatureWithoutProjectedDevice() {
 *         // Manually disconnect the device for this specific test.
 *         projectedTestRule.isDeviceConnected = false
 *         // Test behavior when no projected device is connected.
 *         assertThrows(IllegalStateException::class.java) {
 *             assertThat(ProjectedContext.createProjectedDeviceContext(context)).isNull()
 *         }
 *     }
 * }
 * ```
 *
 * The Projected device is connected by default at the start of each test. The connection state can
 * be controlled via the [isDeviceConnected] property.
 *
 * Because this rule connects the virtual device before each test and disconnects it during teardown
 * (notifying any registered listeners), order it relative to other JUnit [TestRule]s as follows:
 * - Place `ProjectedTestRule` **before** (lower `@Rule(order = ...)`) rules that require the
 *   Projected device to be connected during their own setup or teardown.
 * - Place `ProjectedTestRule` **after** (higher `@Rule(order = ...)`) rules that manage test
 *   resources needed for disconnect listeners to run (such as executors), so the device disconnects
 *   before those resources are shut down.
 */
@RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
@ExperimentalProjectedApi
public class ProjectedTestRule : TestRule {

    /**
     * Controls whether the Projected device is connected. By default, the device is connected at
     * the start of each test and disconnected when the test finishes.
     *
     * Setting this property to its current value is a no-op; to simulate connecting a new virtual
     * device, set it to `false` and then `true`.
     */
    public var isDeviceConnected: Boolean
        get() = virtualDeviceController.isCreated()
        set(value) {
            if (value) {
                virtualDeviceController.create()
            } else {
                virtualDeviceController.close()
            }
        }

    /**
     * Controls whether [androidx.xr.projected.ProjectedActivityCompat.create] or
     * [androidx.xr.projected.ProjectedDeviceController.create] throw an [IllegalStateException]
     * when called. By default, the exception is not being thrown.
     */
    @get:JvmName("shouldThrowIllegalStateExceptionWhenCreatingControllers")
    public var shouldThrowIllegalStateExceptionWhenCreatingControllers: Boolean = false
        set(value) {
            if (value) {
                disableProjectedService()
                disableEngagementModeService()
            } else {
                enableProjectedService()
                enableEngagementModeService()
            }
            field = value
        }

    /**
     * This property can be used to control the Projected device capabilities. By default, the set
     * of capabilities includes the [Capability.CAPABILITY_VISUAL_UI].
     */
    public var capabilities: Set<Capability> = setOf(Capability.CAPABILITY_VISUAL_UI)
        set(value) {
            fakeProjectedService.isDisplayCapableValue =
                value.contains(Capability.CAPABILITY_VISUAL_UI)
            field = value
        }

    /**
     * This property can be used to control the Projected audio devices, as returned by
     * [androidx.xr.projected.ProjectedDeviceController.audioDevices]. By default, the list of audio
     * devices includes a single input and a single output audio device.
     */
    public var audioDevices: List<AudioDeviceInfo> =
        listOf(INPUT_PROJECTED_AUDIO_DEVICE_INFO, OUTPUT_PROJECTED_AUDIO_DEVICE_INFO)
        set(value) {
            fakeProjectedService.audioDeviceIdsValue = value.map { it.id }.toIntArray()
            field = value
        }

    /**
     * Returns the currently set Projected layout param flags, reflecting the state after calls to
     * [androidx.xr.projected.ProjectedDisplayController.addLayoutParamsFlags] and
     * [androidx.xr.projected.ProjectedDisplayController.removeLayoutParamsFlags].
     */
    @ProjectedLayoutParamsFlags
    public val projectedLayoutParamFlags: Int
        get() = fakeProjectedService.projectedLayoutParamFlags

    private var presentationModeFlagsValue: Set<ProjectedDisplayController.PresentationMode> =
        setOf(
            ProjectedDisplayController.PresentationMode.AUDIO_ON,
            ProjectedDisplayController.PresentationMode.VISUALS_ON,
        )

    /**
     * This property can be used to control the
     * [androidx.xr.projected.ProjectedDisplayController.PresentationMode] flags. By default, all
     * the presentation mode flags are set.
     *
     * Can be set either before or after a listener is registered with
     * [androidx.xr.projected.ProjectedDisplayController.addPresentationModeChangedListener]; if set
     * beforehand, the configured flags are delivered when the client registers its callback.
     */
    public var presentationModeFlags: Set<ProjectedDisplayController.PresentationMode>
        get() = presentationModeFlagsValue
        set(value) {
            var engagementModeFlags = 0
            if (value.contains(ProjectedDisplayController.PresentationMode.AUDIO_ON)) {
                engagementModeFlags =
                    engagementModeFlags or IEngagementModeService.ENGAGEMENT_STATE_FLAG_AUDIO_ON
            }
            if (value.contains(ProjectedDisplayController.PresentationMode.VISUALS_ON)) {
                engagementModeFlags =
                    engagementModeFlags or IEngagementModeService.ENGAGEMENT_STATE_FLAG_VISUALS_ON
            }

            fakeEngagementModeService.notifyEngagementModeChanged(engagementModeFlags)
            presentationModeFlagsValue = value
        }

    private var lifecycleStateValue: Lifecycle.State = Lifecycle.State.INITIALIZED

    /**
     * This property can be used to control the lifecycle state of the Projected device. By default,
     * the Projected device is in the [Lifecycle.State.INITIALIZED] state.
     *
     * Can be set either before or after a [androidx.lifecycle.LifecycleObserver] is added to the
     * Projected device lifecycle; if set to [Lifecycle.State.STARTED] or [Lifecycle.State.RESUMED]
     * beforehand, the active state is delivered when the client registers its device state
     * listener. Setting [Lifecycle.State.INITIALIZED], [Lifecycle.State.CREATED], or
     * [Lifecycle.State.DESTROYED] beforehand is not replayed on registration, matching the platform
     * service behavior.
     */
    public var lifecycleState: Lifecycle.State
        get() = lifecycleStateValue
        set(value) {
            val projectedDeviceState =
                when (value) {
                    Lifecycle.State.INITIALIZED,
                    Lifecycle.State.CREATED -> ProjectedDeviceState.INACTIVE
                    Lifecycle.State.STARTED,
                    Lifecycle.State.RESUMED -> ProjectedDeviceState.ACTIVE
                    Lifecycle.State.DESTROYED -> ProjectedDeviceState.DESTROYED
                }
            fakeProjectedService.notifyProjectedDeviceStateChanged(projectedDeviceState)
            lifecycleStateValue = value
        }

    /**
     * Retrieves the [PendingIntent] most recently registered by the application as the input
     * receiver, or null if none is registered.
     *
     * Reflects the current state resulting from calls to
     * [androidx.xr.projected.ProjectedActivityCompat.setActivityAsInputReceiver] and
     * [androidx.xr.projected.ProjectedActivityCompat.clearActivityAsInputReceiver].
     */
    public val registeredInputReceiver: PendingIntent?
        get() = fakeProjectedService.registeredInputReceiver

    @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    @set:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public var isPermissionRequestAllowed: Boolean
        get() =
            fakeProjectedService.permissionRequestState == ProjectedPermissionRequestState.ALLOWED
        set(value) {
            fakeProjectedService.permissionRequestState =
                if (value) {
                    ProjectedPermissionRequestState.ALLOWED
                } else {
                    ProjectedPermissionRequestState.DENIED
                }
        }

    @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public val launchPermissionRequestCount: Int
        get() = fakeProjectedService.launchProjectedPermissionRequestCount

    @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public val registeredInputEventListenerCount: Int
        get() = fakeProjectedService.registeredInputEventListenerCount

    @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public val registeredBatteryStateListenerCount: Int
        get() = fakeProjectedService.registeredBatteryStateListenerCount

    private val context: Application = ApplicationProvider.getApplicationContext()
    private val virtualDeviceController = VirtualDeviceController(context)
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var fakeProjectedService = FakeProjectedService(context)
    private var fakeEngagementModeService = FakeEngagementModeService()

    override fun apply(base: Statement?, description: Description?): Statement =
        object : Statement() {
            override fun evaluate() {
                runWithCleanup(
                    block = {
                        fakeProjectedService = FakeProjectedService(context)
                        fakeEngagementModeService = FakeEngagementModeService()
                        presentationModeFlagsValue =
                            setOf(
                                ProjectedDisplayController.PresentationMode.AUDIO_ON,
                                ProjectedDisplayController.PresentationMode.VISUALS_ON,
                            )
                        lifecycleStateValue = Lifecycle.State.INITIALIZED
                        shouldThrowIllegalStateExceptionWhenCreatingControllers = false
                        isDeviceConnected = true
                        capabilities = setOf(Capability.CAPABILITY_VISUAL_UI)
                        audioDevices =
                            listOf(
                                INPUT_PROJECTED_AUDIO_DEVICE_INFO,
                                OUTPUT_PROJECTED_AUDIO_DEVICE_INFO,
                            )
                        shadowOf(audioManager).apply {
                            setInputDevices(listOf(INPUT_PROJECTED_AUDIO_DEVICE_INFO))
                            setOutputDevices(listOf(OUTPUT_PROJECTED_AUDIO_DEVICE_INFO))
                        }
                        base?.evaluate()
                    },
                    cleanup = { isDeviceConnected = false },
                )
            }
        }

    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public fun throwOnNextInputEventListenerRegistration(exception: Throwable) {
        fakeProjectedService.throwOnNextInputEventListenerRegistration(exception)
    }

    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public fun sendProjectedInputEventOnNextRegistration(
        projectedInputAction: ProjectedInputAction
    ) {
        fakeProjectedService.sendProjectedInputEventOnNextRegistration(
            ProjectedInputEvent().apply { action = projectedInputAction.code }
        )
    }

    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public fun throwOnNextBatteryStateListenerRegistration(exception: Throwable) {
        fakeProjectedService.throwOnNextBatteryStateListenerRegistration(exception)
    }

    /**
     * Sends a [androidx.xr.projected.ProjectedInputEvent] with the given [ProjectedInputAction] to
     * all listeners added using
     * [androidx.xr.projected.ProjectedActivityCompat.addProjectedInputEventListener].
     */
    public fun sendProjectedInputEvent(projectedInputAction: ProjectedInputAction) {
        fakeProjectedService.notifyProjectedInputEvent(
            ProjectedInputEvent().apply { action = projectedInputAction.code }
        )
    }

    /**
     * Updates battery state to the one provided. Calling this function notifies listeners
     * registered using
     * [androidx.xr.projected.ProjectedDeviceController.addBatteryStateChangedListener].
     *
     * Can be called either before or after a listener is registered with
     * [androidx.xr.projected.ProjectedDeviceController.addBatteryStateChangedListener]; if called
     * beforehand, the configured battery state is delivered when the client registers its listener.
     */
    public fun setBatteryState(batteryState: BatteryState) {
        setRawBatteryState(batteryState.isCharging, batteryState.batteryLevel)
    }

    /**
     * Like [setBatteryState], but sends [batteryLevel] as is, without [BatteryState]'s 0 to 100
     * validation, the way the service reports it (e.g. -1 while the level is unknown).
     */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public fun setRawBatteryState(isCharging: Boolean, batteryLevel: Int) {
        val aidlState =
            PlatformBatteryState().apply {
                this.isCharging = isCharging
                this.batteryLevel = batteryLevel
            }
        fakeProjectedService.notifyBatteryStateChanged(aidlState)
    }

    /**
     * Launches a test [Activity] on the Projected device.
     *
     * @param block The block to execute on the test activity.
     */
    public fun launchTestProjectedDeviceActivity(block: (Activity) -> Unit) {
        isDeviceConnected = true
        shadowOf(context.packageManager)
            .addOrUpdateActivity(
                ActivityInfo().apply {
                    name = TestProjectedDeviceActivity::class.java.name
                    packageName = context.packageName
                }
            )
        ActivityScenario.launch<TestProjectedDeviceActivity>(
                Intent(context, TestProjectedDeviceActivity::class.java)
            )
            .use { activityScenario ->
                activityScenario.onActivity { activity -> block(activity) }
            }
    }

    private fun enableProjectedService() {
        shadowOf(context.packageManager).apply {
            addServiceIfNotPresent(PROJECTED_SERVICE_COMPONENT_NAME)
            addIntentFilterForService(
                PROJECTED_SERVICE_COMPONENT_NAME,
                IntentFilter(PROJECTED_ACTION_BIND),
            )
            installPackage(PROJECTED_PACKAGE_INFO)
        }

        shadowOf(context).apply {
            setComponentNameAndServiceForBindServiceForIntent(
                Intent().apply {
                    action = PROJECTED_ACTION_BIND
                    component = PROJECTED_SERVICE_COMPONENT_NAME
                },
                PROJECTED_SERVICE_COMPONENT_NAME,
                fakeProjectedService,
            )
            setBindServiceCallsOnServiceConnectedDirectly(true)
        }
    }

    private fun disableProjectedService() {
        shadowOf(context.packageManager).apply {
            clearIntentFilterForService(PROJECTED_SERVICE_COMPONENT_NAME)
        }
    }

    private fun enableEngagementModeService() {
        shadowOf(context.packageManager).apply {
            addServiceIfNotPresent(ENGAGEMENT_MODE_SERVICE_COMPONENT_NAME)
            addIntentFilterForService(
                ENGAGEMENT_MODE_SERVICE_COMPONENT_NAME,
                IntentFilter(ENGAGEMENT_MODE_ACTION_BIND),
            )
            installPackage(ENGAGEMENT_MODE_PACKAGE_INFO)
        }
        shadowOf(context).apply {
            setComponentNameAndServiceForBindServiceForIntent(
                Intent().apply {
                    action = ENGAGEMENT_MODE_ACTION_BIND
                    `package` = ENGAGEMENT_MODE_SYSTEM_PACKAGE_NAME
                },
                ENGAGEMENT_MODE_SERVICE_COMPONENT_NAME,
                fakeEngagementModeService,
            )
            setBindServiceCallsOnServiceConnectedDirectly(true)
        }
    }

    private fun disableEngagementModeService() {
        shadowOf(context.packageManager).apply {
            clearIntentFilterForService(ENGAGEMENT_MODE_SERVICE_COMPONENT_NAME)
        }
    }

    private class VirtualDeviceController(private val context: Context) {
        private val lock = Any()
        private val virtualDeviceManager =
            context.getSystemService(Context.VIRTUAL_DEVICE_SERVICE) as VirtualDeviceManager
        private val displayManager =
            context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager

        @GuardedBy("lock") private var createdDevice: CreatedDevice? = null

        fun isCreated(): Boolean = synchronized(lock) { createdDevice != null }

        fun create() {
            synchronized(lock) {
                if (createdDevice != null) {
                    return
                }
                val virtualDeviceParams =
                    VirtualDeviceParamsBuilder.newBuilder().setName(PROJECTED_DEVICE_NAME).build()
                val device =
                    Shadow.extract<ShadowVirtualDeviceManager>(virtualDeviceManager)
                        .createVirtualDevice(ASSOCIATION_ID, virtualDeviceParams)
                val display =
                    Shadow.extract<ShadowVirtualDeviceManager.ShadowVirtualDevice>(device)
                        .createVirtualDisplay(
                            VirtualDisplayConfig.Builder(
                                    PROJECTED_DISPLAY_NAME,
                                    DISPLAY_WIDTH,
                                    DISPLAY_HEIGHT,
                                    DISPLAY_DENSITY,
                                )
                                .build(),
                            /* executor= */ null,
                            /* callback= */ null,
                        )
                createdDevice = CreatedDevice(device, display)
            }
        }

        fun close() {
            synchronized(lock) {
                val currentDevice = createdDevice ?: return
                createdDevice = null
                runWithCleanup(
                    block = { releaseDisplay(currentDevice.display) },
                    cleanup = { closeVirtualDevice(currentDevice.device) },
                )
            }
        }

        private fun releaseDisplay(display: VirtualDisplay) {
            // ShadowDisplayManager.removeDisplay() removes the display from DisplayManager
            // without updating VirtualDisplay, which would cause release() to throw.
            if (displayManager.getDisplay(display.display.displayId) != null) {
                display.release()
            }
        }

        private fun closeVirtualDevice(device: Any) {
            Shadow.extract<ShadowVirtualDeviceManager.ShadowVirtualDevice>(device).close()
        }

        private class CreatedDevice(val device: Any, val display: VirtualDisplay)
    }

    private class TestProjectedDeviceActivity : Activity() {

        private lateinit var virtualDeviceManager: VirtualDeviceManager

        override fun onCreate(savedInstanceState: Bundle?) {
            super.onCreate(savedInstanceState)
            virtualDeviceManager = getSystemService(VIRTUAL_DEVICE_SERVICE) as VirtualDeviceManager
        }

        override fun getDeviceId(): Int {
            return virtualDeviceManager.virtualDevices.first().deviceId
        }
    }

    internal companion object {
        /**
         * Runs [block] and guarantees [cleanup] runs afterward, even if [block] throws.
         *
         * If only one throws (or both throw the same instance), that throwable is rethrown
         * directly. If both throw distinct throwables, both failures are reported together via
         * [MultipleFailureException] so neither masks the other.
         */
        private fun runWithCleanup(block: () -> Unit, cleanup: () -> Unit) {
            val errors =
                listOfNotNull(
                        runCatching(block).exceptionOrNull(),
                        runCatching(cleanup).exceptionOrNull(),
                    )
                    .distinct()
            MultipleFailureException.assertEmpty(errors)
        }

        internal val INPUT_PROJECTED_AUDIO_DEVICE_INFO: AudioDeviceInfo =
            AudioDeviceInfoBuilder().setId(17).build()
        internal val OUTPUT_PROJECTED_AUDIO_DEVICE_INFO: AudioDeviceInfo =
            AudioDeviceInfoBuilder().setId(18).build()
        private const val PROJECTED_DEVICE_NAME = "ProjectionDevice"
        private const val PROJECTED_DISPLAY_NAME = "ProjectionDisplay"
        private const val ASSOCIATION_ID = 1
        private const val DISPLAY_WIDTH = 10
        private const val DISPLAY_HEIGHT = 10
        private const val DISPLAY_DENSITY = 10

        private const val PROJECTED_ACTION_BIND = "androidx.xr.projected.ACTION_BIND"
        private const val ENGAGEMENT_MODE_ACTION_BIND: String =
            "androidx.xr.projected.ACTION_ENGAGEMENT_BIND"
        private const val PROJECTED_SERVICE_PACKAGE_NAME = "com.system.service"
        private const val ENGAGEMENT_MODE_SYSTEM_PACKAGE_NAME = "com.system.service1"
        private const val PROJECTED_SERVICE_CLASS_NAME = "com.system.service.ProjectedService"
        private const val ENGAGEMENT_MODE_SYSTEM_CLASS_NAME =
            "com.system.service.EngagementModeService"
        private val PROJECTED_SERVICE_COMPONENT_NAME: ComponentName =
            ComponentName(PROJECTED_SERVICE_PACKAGE_NAME, PROJECTED_SERVICE_CLASS_NAME)
        private val ENGAGEMENT_MODE_SERVICE_COMPONENT_NAME =
            ComponentName(ENGAGEMENT_MODE_SYSTEM_PACKAGE_NAME, ENGAGEMENT_MODE_SYSTEM_CLASS_NAME)
        private val PROJECTED_SERVICE_INFO =
            ServiceInfo().apply {
                packageName = PROJECTED_SERVICE_PACKAGE_NAME
                name = PROJECTED_SERVICE_CLASS_NAME
            }
        private val ENGAGEMENT_MODE_SERVICE_INFO =
            ServiceInfo().apply {
                packageName = ENGAGEMENT_MODE_SYSTEM_PACKAGE_NAME
                name = ENGAGEMENT_MODE_SYSTEM_CLASS_NAME
            }
        private val PROJECTED_PACKAGE_INFO =
            PackageInfo().apply {
                packageName = PROJECTED_SERVICE_PACKAGE_NAME
                services = arrayOf(PROJECTED_SERVICE_INFO)
                applicationInfo = ApplicationInfo().apply { flags = ApplicationInfo.FLAG_SYSTEM }
            }

        private val ENGAGEMENT_MODE_PACKAGE_INFO =
            PackageInfo().apply {
                packageName = ENGAGEMENT_MODE_SYSTEM_PACKAGE_NAME
                services = arrayOf(ENGAGEMENT_MODE_SERVICE_INFO)
                applicationInfo = ApplicationInfo().apply { flags = ApplicationInfo.FLAG_SYSTEM }
            }
    }

    private class AudioDeviceInfoBuilder {

        private var id = 0

        fun setId(id: Int): AudioDeviceInfoBuilder {
            this.id = id
            return this
        }

        fun build(): AudioDeviceInfo {
            val port: Any = Shadow.newInstanceOf("android.media.AudioDevicePort")
            ReflectionHelpers.setField(
                port,
                "mType",
                externalToInternalType(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP),
            ) // Assuming type and externalToInternalType are accessible
            ReflectionHelpers.setField(port, "mAddress", "")

            val handle: Any = Shadow.newInstanceOf("android.media.AudioHandle")
            ReflectionHelpers.setField(handle, "mId", id)
            ReflectionHelpers.setField(port, "mHandle", handle)

            return ReflectionHelpers.callConstructor(
                AudioDeviceInfo::class.java,
                ReflectionHelpers.ClassParameter.from(port::class.java, port),
            )
        }

        private fun externalToInternalType(externalType: Int): Int {
            val mapping =
                ReflectionHelpers.getStaticField<SparseIntArray>(
                    AudioDeviceInfo::class.java,
                    "EXT_TO_INT_DEVICE_MAPPING",
                )
            return mapping.get(externalType)
        }
    }
}
