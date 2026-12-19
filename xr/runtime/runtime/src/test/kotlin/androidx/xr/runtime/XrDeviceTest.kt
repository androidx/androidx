/*
 * Copyright 2025 The Android Open Source Project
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

import android.app.Application
import android.content.ComponentName
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.ServiceInfo
import android.os.Build
import android.view.Display
import androidx.activity.ComponentActivity
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.xr.runtime.PackageManagerUtils.XR_PROJECTED_SYSTEM_FEATURE
import androidx.xr.runtime.interfaces.Feature
import androidx.xr.runtime.interfaces.XrFlags as XrFlagsInterface
import androidx.xr.runtime.manifest.FEATURE_XR_API_SPATIAL
import androidx.xr.runtime.testing.XrDeviceTestRule
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowBuild

@RunWith(AndroidJUnit4::class)
@Suppress("deprecation")
class XrDeviceTest {
    @Rule @JvmField val xrDeviceTestRule = XrDeviceTestRule()

    private lateinit var activityController: ActivityController<ComponentActivity>
    private lateinit var activity: ComponentActivity
    private lateinit var context: Application
    private lateinit var testDispatcher: TestDispatcher

    @Before
    fun setUp() {
        testDispatcher = StandardTestDispatcher()
        activityController = Robolectric.buildActivity(ComponentActivity::class.java)
        activity = activityController.get()
        context = ApplicationProvider.getApplicationContext()

        val shadowApplication = shadowOf(activity.application)

        StubPerceptionRuntime.TestPermissions.forEach { permission ->
            shadowApplication.grantPermissions(permission)
        }
    }

    @OptIn(ExperimentalXrFlagsApi::class)
    @After
    fun tearDown() {
        XrFlags.resetForTesting()
    }

    @OptIn(ExperimentalXrFlagsApi::class)
    @Test
    fun getCurrentDevice_syncsAndFreezesXrFlags() {
        XrFlags.isLegacyOpenXrEnabled = false
        XrFlags.isSpatialEntitiesEnabled = true

        XrDevice.getCurrentDevice(activity)

        assertThat(XrFlagsInterface.instance.isLegacyOpenXrEnabled)
            .isEqualTo(XrFlags.isLegacyOpenXrEnabled)
        assertThat(XrFlagsInterface.instance.isSpatialEntitiesEnabled)
            .isEqualTo(XrFlags.isSpatialEntitiesEnabled)
    }

    @Test
    fun getCurrentDevice_returnsCachedDevice() {
        val device1 = XrDevice.getCurrentDevice(activity)
        val device2 = XrDevice.getCurrentDevice(activity)

        assertThat(device1).isSameInstanceAs(device2)
    }

    @Test
    fun getCurrentDevice_returnsDifferentDeviceForDifferentContext() {
        val device1 = XrDevice.getCurrentDevice(activity)
        val activityController2 = Robolectric.buildActivity(ComponentActivity::class.java)
        val activity2 = activityController2.get()
        val device2 = XrDevice.getCurrentDevice(activity2)

        assertThat(device1).isNotSameInstanceAs(device2)
    }

    @Test
    fun getCurrentDevice_whenActivityRecreated_returnsNewDevice() {
        activityController.create()
        val device1 = XrDevice.getCurrentDevice(activity)
        activityController.recreate()
        val activity2 = activityController.get()

        val device2 = XrDevice.getCurrentDevice(activity2)

        assertThat(device1).isNotSameInstanceAs(device2)
    }

    @Test
    fun getCurrentDevice_whenContextDestroyed_throwsException() {
        activityController.create()
        XrDevice.getCurrentDevice(activity)

        activityController.destroy()

        assertThrows(IllegalStateException::class.java) { XrDevice.getCurrentDevice(activity) }
    }

    @Test
    fun getCurrentDevice_whenActivityDestroyed_closesCapabilityProvider() {
        activityController.create()
        val device = XrDevice.getCurrentDevice(activity)

        activityController.destroy()

        assertThat(device.getLifecycle().currentState).isEqualTo(Lifecycle.State.DESTROYED)
    }

    @Test
    fun getCurrentDevice_withExtensions_addsExtensionsAndReturnsDevice() {
        androidx.xr.runtime.internal.XrInstanceManager.resetInitForTesting()

        val device = XrDevice.getCurrentDevice(activity, listOf("XR_ANDROID_trackables_marker"))
        val extraExtensions =
            androidx.xr.runtime.internal.XrInstanceManager.getExtraExtensionsForTesting()

        assertThat(device).isNotNull()
        assertThat(extraExtensions).containsExactly("XR_ANDROID_trackables_marker")
    }

    @Test
    @Config(sdk = [Build.VERSION_CODES.BAKLAVA])
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.BAKLAVA)
    fun getCurrentDevice_projectedDevice_usesDeprecatedProjectedProvider() {
        // Robolectric devices report no features unless their fingerprint looks real.
        ShadowBuild.setFingerprint("a_real_device")
        val virtualDevice = TestVirtualDevice(context, PROJECTED_DEVICE_NAME)

        val device = XrDevice.getCurrentDevice(context.createDeviceContext(virtualDevice.deviceId))

        // The lifecycle of an XrDevice comes from its capability provider.
        assertThat(device.getLifecycle().javaClass.name)
            .isEqualTo("androidx.xr.projected.ProjectedDeviceLifecycle")
    }

    @Test
    fun context_returnsContextPassedToGetCurrentDevice() {
        val device = XrDevice.getCurrentDevice(activity)

        assertThat(device.context).isSameInstanceAs(activity)
    }

    @Test
    fun primaryDisplayId_hostDevice_returnsDefaultDisplay() {
        val device = XrDevice.getCurrentDevice(activity)

        assertThat(device.primaryDisplayId).isEqualTo(Display.DEFAULT_DISPLAY)
    }

    @Test
    @Config(sdk = [Build.VERSION_CODES.BAKLAVA])
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.BAKLAVA)
    fun primaryDisplayId_projectedDevice_returnsProjectedDisplay() {
        val virtualDevice = TestVirtualDevice(context, PROJECTED_DEVICE_NAME)
        virtualDevice.addDisplay("OtherDisplay")
        val projectedDisplayId = virtualDevice.addDisplay(XrDevice.PROJECTED_DISPLAY_NAME)

        val device = XrDevice.getCurrentDevice(context.createDeviceContext(virtualDevice.deviceId))

        assertThat(device.primaryDisplayId).isEqualTo(projectedDisplayId)
    }

    @Test
    @Config(sdk = [Build.VERSION_CODES.BAKLAVA])
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.BAKLAVA)
    fun primaryDisplayId_projectedDeviceWithoutProjectedDisplay_returnsInvalidDisplay() {
        val virtualDevice = TestVirtualDevice(context, PROJECTED_DEVICE_NAME)
        virtualDevice.addDisplay("ProjectionDisplaySysui")
        virtualDevice.addDisplay("ProjectionDisplayLockscreen")

        val device = XrDevice.getCurrentDevice(context.createDeviceContext(virtualDevice.deviceId))

        assertThat(device.primaryDisplayId).isEqualTo(Display.INVALID_DISPLAY)
    }

    @Test
    @Config(sdk = [Build.VERSION_CODES.BAKLAVA])
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.BAKLAVA)
    fun primaryDisplayId_afterProjectedDeviceDisconnects_returnsInvalidDisplay() {
        val virtualDevice = TestVirtualDevice(context, PROJECTED_DEVICE_NAME)
        val projectedDisplayId = virtualDevice.addDisplay(XrDevice.PROJECTED_DISPLAY_NAME)
        val device = XrDevice.getCurrentDevice(context.createDeviceContext(virtualDevice.deviceId))
        check(device.primaryDisplayId == projectedDisplayId)

        virtualDevice.close()

        assertThat(device.primaryDisplayId).isEqualTo(Display.INVALID_DISPLAY)
    }

    @Test
    @Config(sdk = [Build.VERSION_CODES.UPSIDE_DOWN_CAKE, Build.VERSION_CODES.VANILLA_ICE_CREAM])
    @SdkSuppress(
        minSdkVersion = Build.VERSION_CODES.UPSIDE_DOWN_CAKE,
        maxSdkVersion = Build.VERSION_CODES.VANILLA_ICE_CREAM,
    )
    fun primaryDisplayId_projectedDeviceBeforeSdk36_throws() {
        val virtualDevice = TestVirtualDevice(context, PROJECTED_DEVICE_NAME)
        virtualDevice.addDisplay(XrDevice.PROJECTED_DISPLAY_NAME)
        val device = XrDevice.getCurrentDevice(context.createDeviceContext(virtualDevice.deviceId))

        assertThrows(UnsupportedOperationException::class.java) { device.primaryDisplayId }
    }

    @Test
    @Config(sdk = [Build.VERSION_CODES.BAKLAVA])
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.BAKLAVA)
    fun primaryDisplayId_nonProjectedDeviceWithProjectedDisplay_returnsInvalidDisplay() {
        val virtualDevice = TestVirtualDevice(context, "OtherDevice")
        virtualDevice.addDisplay(XrDevice.PROJECTED_DISPLAY_NAME)

        val device = XrDevice.getCurrentDevice(context.createDeviceContext(virtualDevice.deviceId))

        assertThat(device.primaryDisplayId).isEqualTo(Display.INVALID_DISPLAY)
    }

    @Test
    @Config(sdk = [Build.VERSION_CODES.BAKLAVA])
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.BAKLAVA)
    fun primaryDisplayId_testXrDevice_returnsItsPrimaryDisplay() {
        val testDevice = xrDeviceTestRule.createTestXrDevice()

        val device = XrDevice.getCurrentDevice(testDevice.context)

        assertThat(device.primaryDisplayId).isEqualTo(testDevice.primaryDisplayId)
    }

    @Test
    fun formFactor_deviceWithoutXrFeatures_returnsHandheld() {
        // Robolectric devices report no features.
        val device = XrDevice.getCurrentDevice(activity)

        assertThat(device.formFactor).isEqualTo(FormFactor.HANDHELD)
    }

    @Test
    fun formFactor_spatialDevice_returnsHeadMounted() {
        ShadowBuild.setFingerprint("a_real_device")
        shadowOf(context.packageManager)
            .setSystemFeature(FEATURE_XR_API_SPATIAL, /* supported= */ true)

        val device = XrDevice.getCurrentDevice(activity)

        assertThat(device.formFactor).isEqualTo(FormFactor.HEAD_MOUNTED)
    }

    @Test
    fun toFormFactor_projectedOrSpatial_returnsHeadMounted() {
        assertThat(setOf(Feature.FULLSTACK, Feature.PROJECTED).toFormFactor())
            .isEqualTo(FormFactor.HEAD_MOUNTED)
        assertThat(setOf(Feature.FULLSTACK, Feature.SPATIAL).toFormFactor())
            .isEqualTo(FormFactor.HEAD_MOUNTED)
        assertThat(setOf(Feature.FULLSTACK, Feature.PROJECTED, Feature.OPEN_XR).toFormFactor())
            .isEqualTo(FormFactor.HEAD_MOUNTED)
        assertThat(setOf(Feature.FULLSTACK, Feature.SPATIAL, Feature.OPEN_XR).toFormFactor())
            .isEqualTo(FormFactor.HEAD_MOUNTED)
    }

    @Test
    fun toFormFactor_openXrWithoutProjectedOrSpatial_returnsHandheld() {
        assertThat(setOf(Feature.FULLSTACK, Feature.OPEN_XR).toFormFactor())
            .isEqualTo(FormFactor.HANDHELD)
    }

    @Test
    fun toFormFactor_withoutXrFeatures_returnsHandheld() {
        assertThat(setOf(Feature.FULLSTACK).toFormFactor()).isEqualTo(FormFactor.HANDHELD)
        assertThat(emptySet<Feature>().toFormFactor()).isEqualTo(FormFactor.HANDHELD)
    }

    @Test
    fun selectCapabilityProviderFactory_deprecatedProjectedExcluded_selectsRuntimeProjected() {
        // DeviceTracker excludes the deprecated androidx.xr.projected factory.
        val factory =
            XrDevice.selectCapabilityProviderFactory(
                setOf(Feature.FULLSTACK, Feature.PROJECTED),
                excludedFactory = LEGACY_PROJECTED_FACTORY,
            )

        assertThat(factory?.javaClass?.name).isEqualTo(RUNTIME_PROJECTED_FACTORY)
    }

    @Test
    fun selectCapabilityProviderFactory_runtimeProjectedExcluded_selectsDeprecatedProjected() {
        // getCurrentDevice excludes the runtime-projected factory, which comes first in the list,
        // to use the deprecated androidx.xr.projected factory.
        val factory =
            XrDevice.selectCapabilityProviderFactory(
                setOf(Feature.FULLSTACK, Feature.PROJECTED),
                excludedFactory = RUNTIME_PROJECTED_FACTORY,
            )

        assertThat(factory?.javaClass?.name).isEqualTo(LEGACY_PROJECTED_FACTORY)
    }

    @Test
    fun isHandTrackingModeSupported_returnsFalseWhenInternalModeNotSupported() {
        val device = XrDevice.getCurrentDevice(activity)
        xrDeviceTestRule.supportedHandTrackingModes = emptySet()

        assertThat(device.isHandTrackingModeSupported(HandTrackingMode.DISABLED)).isFalse()
        assertThat(device.isHandTrackingModeSupported(HandTrackingMode.BOTH)).isFalse()
    }

    @Test
    fun isHandTrackingModeSupported_returnsTrueWhenInternalModeSupported() {
        val device = XrDevice.getCurrentDevice(activity)
        xrDeviceTestRule.supportedHandTrackingModes =
            setOf(HandTrackingMode.DISABLED, HandTrackingMode.BOTH)

        assertThat(device.isHandTrackingModeSupported(HandTrackingMode.DISABLED)).isTrue()
        assertThat(device.isHandTrackingModeSupported(HandTrackingMode.BOTH)).isTrue()
    }

    @Test
    fun isEyeTrackingModeSupported_returnsFalseWhenInternalModeNotSupported() {
        val device = XrDevice.getCurrentDevice(activity)
        xrDeviceTestRule.supportedEyeTrackingModes = emptySet()

        assertThat(device.isEyeTrackingModeSupported(EyeTrackingMode.DISABLED)).isFalse()
        assertThat(device.isEyeTrackingModeSupported(EyeTrackingMode.FINE_TRACKING)).isFalse()
        assertThat(device.isEyeTrackingModeSupported(EyeTrackingMode.COARSE_TRACKING)).isFalse()
    }

    @Test
    fun isEyeTrackingModeSupported_returnsTrueWhenInternalModeSupported() {
        val device = XrDevice.getCurrentDevice(activity)
        xrDeviceTestRule.supportedEyeTrackingModes =
            setOf(
                EyeTrackingMode.DISABLED,
                EyeTrackingMode.FINE_TRACKING,
                EyeTrackingMode.COARSE_TRACKING,
            )

        assertThat(device.isEyeTrackingModeSupported(EyeTrackingMode.DISABLED)).isTrue()
        assertThat(device.isEyeTrackingModeSupported(EyeTrackingMode.FINE_TRACKING)).isTrue()
        assertThat(device.isEyeTrackingModeSupported(EyeTrackingMode.COARSE_TRACKING)).isTrue()
    }

    @Test
    fun isDepthEstimationModeSupported_returnsFalseWhenInternalModeNotSupported() {
        val device = XrDevice.getCurrentDevice(activity)
        xrDeviceTestRule.supportedDepthEstimationModes = emptySet()

        assertThat(device.isDepthEstimationModeSupported(DepthEstimationMode.DISABLED)).isFalse()
        assertThat(device.isDepthEstimationModeSupported(DepthEstimationMode.RAW_ONLY)).isFalse()
        assertThat(device.isDepthEstimationModeSupported(DepthEstimationMode.SMOOTH_ONLY)).isFalse()
        assertThat(device.isDepthEstimationModeSupported(DepthEstimationMode.SMOOTH_AND_RAW))
            .isFalse()
    }

    @Test
    fun isDepthEstimationModeSupported_returnsTrueWhenInternalModeSupported() {
        val device = XrDevice.getCurrentDevice(activity)
        xrDeviceTestRule.supportedDepthEstimationModes =
            setOf(
                DepthEstimationMode.DISABLED,
                DepthEstimationMode.RAW_ONLY,
                DepthEstimationMode.SMOOTH_ONLY,
                DepthEstimationMode.SMOOTH_AND_RAW,
            )

        assertThat(device.isDepthEstimationModeSupported(DepthEstimationMode.DISABLED)).isTrue()
        assertThat(device.isDepthEstimationModeSupported(DepthEstimationMode.RAW_ONLY)).isTrue()
        assertThat(device.isDepthEstimationModeSupported(DepthEstimationMode.SMOOTH_ONLY)).isTrue()
        assertThat(device.isDepthEstimationModeSupported(DepthEstimationMode.SMOOTH_AND_RAW))
            .isTrue()
    }

    @Test
    fun isGeospatialModeSupported_returnsFalseWhenInternalModeNotSupported() {
        val device = XrDevice.getCurrentDevice(activity)
        xrDeviceTestRule.supportedGeospatialModes = emptySet()

        assertThat(device.isGeospatialModeSupported(GeospatialMode.DISABLED)).isFalse()
        assertThat(device.isGeospatialModeSupported(GeospatialMode.SPATIAL)).isFalse()
    }

    @Test
    fun isGeospatialModeSupported_returnsTrueWhenInternalModeSupported() {
        val device = XrDevice.getCurrentDevice(activity)
        xrDeviceTestRule.supportedGeospatialModes =
            setOf(GeospatialMode.DISABLED, GeospatialMode.SPATIAL)

        assertThat(device.isGeospatialModeSupported(GeospatialMode.DISABLED)).isTrue()
        assertThat(device.isGeospatialModeSupported(GeospatialMode.SPATIAL)).isTrue()
    }

    @Test
    fun isRenderingModeSupported_returnsFalseWhenInternalModeNotSupported() {
        val device = XrDevice.getCurrentDevice(activity)
        xrDeviceTestRule.supportedRenderingModes = emptySet()

        assertThat(device.isRenderingModeSupported(RenderingMode.MONO)).isFalse()
        assertThat(device.isRenderingModeSupported(RenderingMode.STEREO)).isFalse()
    }

    @Test
    fun isRenderingModeSupported_returnsTrueWhenInternalModeSupported() {
        val device = XrDevice.getCurrentDevice(activity)
        xrDeviceTestRule.supportedRenderingModes = setOf(RenderingMode.MONO, RenderingMode.STEREO)

        assertThat(device.isRenderingModeSupported(RenderingMode.MONO)).isTrue()
        assertThat(device.isRenderingModeSupported(RenderingMode.STEREO)).isTrue()
    }

    @Test
    fun isProjectedServiceAvailable_serviceSupported_returnsTrue() {
        val shadowPackageManager = shadowOf(context.packageManager)
        shadowPackageManager.setSystemFeature(XR_PROJECTED_SYSTEM_FEATURE, true)

        shadowOf(context.packageManager).apply {
            addServiceIfNotPresent(PROJECTED_SERVICE_COMPONENT_NAME)
            addIntentFilterForService(
                PROJECTED_SERVICE_COMPONENT_NAME,
                IntentFilter(PackageManagerUtils.ACTION_BIND),
            )
            installPackage(PROJECTED_PACKAGE_INFO)
        }

        assertThat(XrDevice.isProjectedServiceAvailable(context)).isTrue()
    }

    @Test
    fun isProjectedServiceAvailable_systemFeatureMissing_returnsFalse() {
        val shadowPackageManager = shadowOf(context.packageManager)
        shadowPackageManager.setSystemFeature(XR_PROJECTED_SYSTEM_FEATURE, false)

        shadowOf(context.packageManager).apply {
            addServiceIfNotPresent(PROJECTED_SERVICE_COMPONENT_NAME)
            addIntentFilterForService(
                PROJECTED_SERVICE_COMPONENT_NAME,
                IntentFilter(PackageManagerUtils.ACTION_BIND),
            )
            installPackage(PROJECTED_PACKAGE_INFO)
        }

        assertThat(XrDevice.isProjectedServiceAvailable(context)).isFalse()
    }

    @Test
    fun isProjectedServiceAvailable_systemServiceMissing_returnsFalse() {
        val shadowPackageManager = shadowOf(context.packageManager)
        shadowPackageManager.setSystemFeature(XR_PROJECTED_SYSTEM_FEATURE, true)

        shadowOf(context.packageManager).apply {
            clearIntentFilterForService(PROJECTED_SERVICE_COMPONENT_NAME)
        }

        assertThat(XrDevice.isProjectedServiceAvailable(context)).isFalse()
    }

    companion object {
        private const val RUNTIME_PROJECTED_FACTORY =
            "androidx.xr.runtime.projected.ProjectedDeviceCapabilityProviderFactory"
        private const val LEGACY_PROJECTED_FACTORY =
            "androidx.xr.projected.ProjectedDeviceCapabilityProviderFactory"
        private const val PROJECTED_SERVICE_PACKAGE_NAME = "com.system.service"
        private const val PROJECTED_SERVICE_CLASS_NAME = "com.system.service.ProjectedService"

        private val PROJECTED_SERVICE_COMPONENT_NAME: ComponentName =
            ComponentName(PROJECTED_SERVICE_PACKAGE_NAME, PROJECTED_SERVICE_CLASS_NAME)
        private val PROJECTED_SERVICE_INFO =
            ServiceInfo().apply {
                packageName = PROJECTED_SERVICE_PACKAGE_NAME
                name = PROJECTED_SERVICE_CLASS_NAME
            }
        private val PROJECTED_PACKAGE_INFO =
            PackageInfo().apply {
                packageName = PROJECTED_SERVICE_PACKAGE_NAME
                services = arrayOf(PROJECTED_SERVICE_INFO)
                applicationInfo = ApplicationInfo().apply { flags = ApplicationInfo.FLAG_SYSTEM }
            }
    }
}
