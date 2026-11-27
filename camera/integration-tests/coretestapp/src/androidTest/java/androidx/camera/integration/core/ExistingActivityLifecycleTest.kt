/*
 * Copyright 2019 The Android Open Source Project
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
package androidx.camera.integration.core

import android.Manifest
import android.app.Instrumentation
import android.content.Context
import android.content.Intent
import android.os.Build
import android.view.Display
import android.view.Surface
import android.view.View
import androidx.camera.camera2.Camera2Config
import androidx.camera.core.CameraSelector
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.testing.impl.CameraUtil
import androidx.camera.testing.impl.CameraUtil.PreTestCameraIdList
import androidx.camera.testing.impl.CoreAppTestUtil
import androidx.camera.testing.impl.RequireForegroundRule
import androidx.lifecycle.Lifecycle.State.CREATED
import androidx.lifecycle.Lifecycle.State.RESUMED
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.filters.LargeTest
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import androidx.test.uiautomator.UiDevice
import androidx.testutils.RepeatRule
import androidx.testutils.withActivity
import com.google.common.truth.Truth.assertWithMessage
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assume
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

private const val HOME_TIMEOUT_MS = 3000L
private const val ROTATE_TIMEOUT_MS = 10000L

// Test application lifecycle when using CameraX.
@RunWith(Parameterized::class)
@LargeTest
class ExistingActivityLifecycleTest(private val implName: String) {
    private val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())

    @get:Rule(order = 0) val repeatRule = RepeatRule()

    @get:Rule(order = 1)
    val postTestCameraAvailability =
        CameraUtil.PostTestCameraAvailability(
            listOf(CameraSelector.LENS_FACING_BACK, CameraSelector.LENS_FACING_FRONT)
        )

    @get:Rule(order = 2)
    val requireForegroundRule = RequireForegroundRule {
        Assume.assumeFalse("Ignore Cuttlefish", Build.MODEL.contains("Cuttlefish"))
        Assume.assumeTrue(CameraUtil.deviceHasCamera())
        CoreAppTestUtil.assumeCompatibleDevice()
    }

    @get:Rule(order = 3)
    val useCamera =
        CameraUtil.grantCameraPermissionAndPreTestAndPostTest(
            CameraUtil.PreTestCamera(),
            PreTestCameraIdList(Camera2Config.defaultConfig()),
            /* postTestCameraAvailability= */ null,
        )

    @get:Rule(order = 4)
    val permissionRule: GrantPermissionRule =
        GrantPermissionRule.grant(
            Manifest.permission.WRITE_EXTERNAL_STORAGE,
            Manifest.permission.RECORD_AUDIO,
        )

    private val launchIntent =
        Intent(ApplicationProvider.getApplicationContext(), CameraXActivity::class.java)

    @Before
    fun setUp() {
        setOrientationNatural()
        requireForegroundRule.deferCleanup {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val cameraProvider = ProcessCameraProvider.getInstance(context)[10, TimeUnit.SECONDS]
            cameraProvider.shutdownAsync()[10, TimeUnit.SECONDS]
        }
    }

    @After
    fun tearDown() {
        // Restore natural orientation between test repetitions without unfreezing rotation
        // (RequireForegroundRule will unfreeze rotation when the test completes).
        setOrientationNatural()
    }

    // Check if Preview screen is updated or not, after Destroy-Create lifecycle.
    @Test
    @RepeatRule.Repeat(times = 5)
    fun checkPreviewUpdatedAfterDestroyRecreate() {
        with(ActivityScenario.launch<CameraXActivity>(launchIntent)) { // Launch activity.
            use { // Ensure ActivityScenario is cleaned up properly
                // Wait for viewfinder to receive enough frames for its IdlingResource to idle.
                waitForViewfinderIdleDirect()
                // Destroy previous activity, launch new activity and check for view idle.
                recreate()
                waitForViewfinderIdleDirect()
            }
        }
    }

    // Check ImageCapture to take pictures successfully, after the Destroy-Create lifecycle.
    @Test
    @RepeatRule.Repeat(times = 5)
    fun checkImageCaptureAfterDestroyRecreate() {
        with(ActivityScenario.launch<CameraXActivity>(launchIntent)) { // Launch activity.
            use {
                // Arrange.
                // Ensure ActivityScenario is cleaned up properly
                // Wait for viewfinder to receive enough frames for its IdlingResource to idle.
                waitForViewfinderIdleDirect()

                // Act. Destroy previous activity, launch new activity and check for view idle.
                recreate()
                waitForViewfinderIdleDirect()

                // Assert.
                takePictureAndWaitForImageSavedIdleDirect()
            }
        }
    }

    // Check if Preview screen is updated or not, after Stop-Resume lifecycle.
    @Test
    @RepeatRule.Repeat(times = 5)
    fun checkPreviewUpdatedAfterStopResume() {
        with(ActivityScenario.launch<CameraXActivity>(launchIntent)) { // Launch activity.
            use { // Ensure ActivityScenario is cleaned up properly
                // Wait for viewfinder to receive enough frames for its IdlingResource to idle.
                waitForViewfinderIdleDirect()
                // Go through pause/resume then check again for view to get frames then idle.
                moveToState(CREATED)

                withActivity { resetViewIdlingLatch() }

                moveToState(RESUMED)

                waitForViewfinderIdleDirect()
                // Go through pause/resume then check again for view to get frames then idle,
                // the second pass is used to protect against previous observed issues.
                moveToState(CREATED)

                withActivity { resetViewIdlingLatch() }

                moveToState(RESUMED)

                waitForViewfinderIdleDirect()
            }
        }
    }

    // Check ImageCapture to take pictures successfully, after Stop-Resume lifecycle.
    @Test
    @RepeatRule.Repeat(times = 5)
    fun checkImageCaptureAfterStopResume() {
        with(ActivityScenario.launch<CameraXActivity>(launchIntent)) { // Launch activity.
            use {
                // Arrange.
                // Ensure ActivityScenario is cleaned up properly
                // Wait for viewfinder to receive enough frames for its IdlingResource to idle.
                waitForViewfinderIdleDirect()

                for (i in 0..1) {
                    // Act. Go through pause/resume then check.
                    moveToState(CREATED)
                    moveToState(RESUMED)

                    // Assert.
                    takePictureAndWaitForImageSavedIdleDirect()
                }
            }
        }
    }

    // Check if Preview screen is updated or not, after toggling camera,
    // then a Destroy-Create lifecycle.
    @Test
    @RepeatRule.Repeat(times = 5)
    fun checkPreviewUpdatedAfterToggleCameraAndStopResume() = runBlocking {
        // check have front camera
        Assume.assumeTrue(CameraUtil.hasCameraWithLensFacing(CameraSelector.LENS_FACING_FRONT))

        with(ActivityScenario.launch<CameraXActivity>(launchIntent)) { // Launch activity.
            use { // Ensure ActivityScenario is cleaned up properly
                // Wait for viewfinder to receive enough frames for its IdlingResource to idle.
                waitForViewfinderIdleDirect()

                // Switch camera.
                switchCameraAndWaitForViewfinderIdleDirect()

                // Go through pause/resume then check again for view to get frames then idle.
                moveToState(CREATED)
                withActivity { resetViewIdlingLatch() }
                moveToState(RESUMED)
                waitForViewfinderIdleDirect()
            }
        }
    }

    // Check ImageCapture to take pictures successfully, after toggling camera,
    // then a Destroy-Create lifecycle.
    @Test
    @RepeatRule.Repeat(times = 5)
    fun checkImageCaptureAfterToggleCameraAndStopResume() = runBlocking {
        // check have front camera
        Assume.assumeTrue(CameraUtil.hasCameraWithLensFacing(CameraSelector.LENS_FACING_FRONT))

        with(ActivityScenario.launch<CameraXActivity>(launchIntent)) { // Launch activity.
            use {
                // Arrange.
                // Ensure ActivityScenario is cleaned up properly
                // Wait for viewfinder to receive enough frames for its IdlingResource to idle.
                waitForViewfinderIdleDirect()

                // Act. Switch camera.
                switchCameraAndWaitForViewfinderIdleDirect()

                // Assert.
                takePictureAndWaitForImageSavedIdleDirect()

                // Act. Go through pause/resume then check again.
                moveToState(CREATED)
                moveToState(RESUMED)

                // Assert.
                takePictureAndWaitForImageSavedIdleDirect()
            }
        }
    }

    // Check if Preview screen is updated or not, after rotate device, and Stop-Resume lifecycle.
    @Test
    @RepeatRule.Repeat(times = 5)
    fun checkPreviewUpdatedAfterRotateDeviceAndStopResume() {
        with(ActivityScenario.launch<CameraXActivity>(launchIntent)) { // Launch activity.
            use { // Ensure ActivityScenario is cleaned up properly
                // Wait for viewfinder to receive enough frames for its IdlingResource to idle.
                waitForViewfinderIdleDirect()

                // Rotate to the orientation left of natural and wait for the activity to be
                // recreated.
                rotateDeviceLeftAndWait()

                waitForViewfinderIdleDirect()

                moveToState(CREATED)
                withActivity { resetViewIdlingLatch() }
                moveToState(RESUMED)
                waitForViewfinderIdleDirect()
            }
        }
    }

    // Check ImageCapture to take pictures successfully, after rotate device, and Stop-Resume
    // lifecycle.
    @Test
    @RepeatRule.Repeat(times = 5)
    fun checkImageCaptureAfterRotateDeviceAndStopResume() {
        with(ActivityScenario.launch<CameraXActivity>(launchIntent)) { // Launch activity.
            use {
                // Arrange.
                // Ensure ActivityScenario is cleaned up properly
                // Wait for viewfinder to receive enough frames for its IdlingResource to idle.
                waitForViewfinderIdleDirect()

                // Act.
                // Rotate to the orientation left of natural and wait for the activity to be
                // recreated.
                rotateDeviceLeftAndWait()

                waitForViewfinderIdleDirect()
                // Go through pause/resume then check again.
                moveToState(CREATED)
                moveToState(RESUMED)

                // Assert.
                takePictureAndWaitForImageSavedIdleDirect()
            }
        }
    }

    private fun rotateDeviceLeftAndWait() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        // Ensure the device starts from natural orientation before attempting rotation left.
        if (device.displayRotation != Surface.ROTATION_0) {
            setOrientationNatural()
            instrumentation.waitForIdleSync()
        }
        // Create an ActivityMonitor to explicitly wait for the activity to be recreated after
        // rotating the device.
        val monitor = Instrumentation.ActivityMonitor(CameraXActivity::class.java.name, null, false)
        instrumentation.addMonitor(monitor)
        try {
            setOrientationLeft()
            // Wait for the rotation to complete and activity to be recreated
            val recreatedActivity =
                instrumentation.waitForMonitorWithTimeout(monitor, ROTATE_TIMEOUT_MS)
            val timeoutMsg =
                "Activity was not recreated within $ROTATE_TIMEOUT_MS ms after rotating device left"
            assertWithMessage(timeoutMsg).that(recreatedActivity).isNotNull()
            instrumentation.waitForIdleSync()
        } finally {
            instrumentation.removeMonitor(monitor)
        }
    }

    private fun setOrientationNatural() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            device.setOrientationNatural(Display.DEFAULT_DISPLAY)
        } else {
            device.setOrientationNatural()
        }
    }

    private fun setOrientationLeft() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            device.setOrientationLeft(Display.DEFAULT_DISPLAY)
        } else {
            device.setOrientationLeft()
        }
    }

    @Test
    fun checkPreviewUpdatedWithNewInstance() {
        ActivityScenario.launchActivityForResult<CameraXActivity>(launchIntent).use { firstActivity
            ->
            // Arrange. Check the 1st activity Preview.
            firstActivity.waitForViewfinderIdleDirect()

            // Act. Make the 1st Activity stopped and create new Activity.
            device.pressHome()
            device.waitForIdle(HOME_TIMEOUT_MS)
            val secondActivity =
                CoreAppTestUtil.launchActivity(
                    InstrumentationRegistry.getInstrumentation(),
                    CameraXActivity::class.java,
                    Intent(ApplicationProvider.getApplicationContext(), CameraXActivity::class.java)
                        .apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) },
                )!!

            // Assert. Verify the preview of the New activity start successfully.
            try {
                secondActivity.resetViewIdlingLatch().await(60, TimeUnit.SECONDS)
                // Check the activity launched and Preview displays frames.
                val viewFinder = secondActivity.findViewById<View>(R.id.viewFinder)
                assertWithMessage("Viewfinder is not displayed")
                    .that(viewFinder != null && viewFinder.visibility == View.VISIBLE)
                    .isTrue()
            } finally {
                secondActivity.finish()
            }
        }
    }

    companion object {

        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun data() = listOf(arrayOf(Camera2Config::class.simpleName))
    }
}
