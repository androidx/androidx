/*
 * Copyright 2022 The Android Open Source Project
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
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.os.Build
import android.view.SurfaceView
import android.view.TextureView
import androidx.camera.camera2.Camera2Config
import androidx.camera.core.CameraSelector
import androidx.camera.integration.core.CameraXActivity.BIND_PREVIEW
import androidx.camera.integration.core.CameraXActivity.BIND_VIDEO_CAPTURE
import androidx.camera.integration.core.CameraXActivity.INTENT_EXTRA_AUDIO_CHANNEL_COUNT
import androidx.camera.integration.core.CameraXActivity.INTENT_EXTRA_AUDIO_SOURCE
import androidx.camera.integration.core.CameraXActivity.INTENT_EXTRA_USE_CASE_COMBINATION
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.testing.impl.CameraUtil
import androidx.camera.testing.impl.CoreAppTestUtil
import androidx.camera.testing.impl.InternalTestConvenience.useInCameraTest
import androidx.camera.testing.impl.RequireForegroundRule
import androidx.camera.video.AudioSpec
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.filters.LargeTest
import androidx.test.rule.GrantPermissionRule
import androidx.testutils.withActivity
import com.google.common.truth.Truth.assertThat
import java.util.concurrent.TimeUnit
import leakcanary.DetectLeaksAfterTestSuccess
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/** Tests basic UI operation when using CoreTest app. */
@LargeTest
@RunWith(Parameterized::class)
class BasicUITest(private val implName: String) {

    @get:Rule(order = 0)
    val postTestCameraAvailability =
        CameraUtil.PostTestCameraAvailability(
            listOf(CameraSelector.LENS_FACING_BACK, CameraSelector.LENS_FACING_FRONT)
        )

    // Skip DetectLeaksAfterTestSuccess on API 27 and 29 devices. Some objects (analyzer or taking
    // picture related) might not be released immediately after the activity is destroyed. The same
    // code won't cause the leak issue on other API level devices. Keep DetectLeaksAfterTestSuccess
    // to run on non-API-27/29 devices to have a chance to catch the possible memory leak issues.
    @get:Rule(order = 1)
    val detectLeaks =
        if (Build.VERSION.SDK_INT == 27 || Build.VERSION.SDK_INT == 29) {
            // no-op TestRule
            TestRule { base, _ -> base }
        } else {
            DetectLeaksAfterTestSuccess(TAG)
        }

    @get:Rule(order = 2)
    val requireForegroundRule = RequireForegroundRule {
        assumeTrue(CameraUtil.deviceHasCamera())
        CoreAppTestUtil.assumeCompatibleDevice()
    }

    @get:Rule(order = 3)
    val useCamera =
        CameraUtil.grantCameraPermissionAndPreTestAndPostTest(
            CameraUtil.PreTestCamera(),
            CameraUtil.PreTestCameraIdList(Camera2Config.defaultConfig()),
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
        requireForegroundRule.deferCleanup {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val cameraProvider = ProcessCameraProvider.getInstance(context)[10, TimeUnit.SECONDS]
            cameraProvider.shutdownAsync()[10, TimeUnit.SECONDS]
        }
    }

    @Test
    fun testAnalysisButton() {
        ActivityScenario.launch<CameraXActivity>(launchIntent).useInCameraTest { scenario ->
            // Arrange.
            // Wait for the Activity to be created and Preview appears before starting the test.
            scenario.waitForViewfinderIdleDirect()

            // Skips the test if ImageAnalysis can't be enabled when launching the activity. Some
            // devices use YUV stream to take image and Preview + ImageCapture + ImageAnalysis
            // might not be able to bind together.
            assumeTrue(scenario.withActivity { imageAnalysis != null })

            // Click to disable the imageAnalysis use case.
            if (scenario.withActivity { imageAnalysis != null }) {
                scenario.clickView(R.id.AnalysisToggle)

                // Wait for Preview start to ensure the UseCase is bound to the camera.
                scenario.waitForViewfinderIdleDirect()
            }

            if (scenario.withActivity { imageAnalysis == null }) {
                // Act. ImageAnalysis is null(disable), do click to enable use imageAnalysis case.
                scenario.clickView(R.id.AnalysisToggle)

                // Assert. Verify the ImageAnalysis is processing output.
                scenario.waitForImageAnalysisIdleDirect()
            }
        }
    }

    @Test
    fun testPreviewButton() {
        ActivityScenario.launch<CameraXActivity>(launchIntent).useInCameraTest { scenario ->
            // Arrange.
            // Wait for the Activity to be created and Preview appears before starting the test.
            scenario.waitForViewfinderIdleDirect()
            // Click to disable the preview use case.
            if (scenario.withActivity { preview != null }) {
                scenario.clickView(R.id.PreviewToggle)

                // Try to take a Picture to ensure the UseCase is bound to the camera.
                scenario.takePictureAndWaitForImageSavedIdleDirect()
            }

            if (scenario.withActivity { preview == null }) {
                // Act. Preview is null(disable), do click to enable preview use case.
                scenario.clickView(R.id.PreviewToggle)

                // Assert. Verify the Preview is processing output.
                scenario.waitForViewfinderIdleDirect()
            }
        }
    }

    @Test
    fun testDefaultViewFinderImplementation() {
        ActivityScenario.launch<CameraXActivity>(launchIntent).useInCameraTest { scenario ->
            // Arrange.
            // Wait for the Activity to be created and Preview appears before starting the test.
            scenario.waitForViewfinderIdleDirect()

            scenario.withActivity {
                if (Build.VERSION.SDK_INT >= 33) {
                    assertThat(viewFinder).isInstanceOf(SurfaceView::class.java)
                } else {
                    assertThat(viewFinder).isInstanceOf(TextureView::class.java)
                }
            }
        }
    }

    @SuppressLint("RestrictedApiAndroidX")
    @Test
    fun testVideoCaptureDefaultAudioConfig() {
        val intent =
            Intent(launchIntent).apply {
                putExtra(INTENT_EXTRA_USE_CASE_COMBINATION, BIND_PREVIEW or BIND_VIDEO_CAPTURE)
            }
        ActivityScenario.launch<CameraXActivity>(intent).useInCameraTest { scenario ->
            scenario.waitForViewfinderIdleDirect()
            assumeTrue(scenario.withActivity { videoCapture != null })

            scenario.withActivity {
                val recorder = requireNotNull(videoCapture).output
                assertThat(recorder.audioSource).isEqualTo(AudioSpec.SOURCE_UNSPECIFIED)
                assertThat(recorder.targetAudioChannelCount).isEqualTo(0)
            }
        }
    }

    @SuppressLint("RestrictedApiAndroidX")
    @Test
    fun testVideoCaptureAudioIntentExtras() {
        val intent =
            Intent(launchIntent).apply {
                putExtra(INTENT_EXTRA_USE_CASE_COMBINATION, BIND_PREVIEW or BIND_VIDEO_CAPTURE)
                putExtra(INTENT_EXTRA_AUDIO_SOURCE, AudioSpec.SOURCE_MIC)
                putExtra(INTENT_EXTRA_AUDIO_CHANNEL_COUNT, AudioSpec.CHANNEL_COUNT_STEREO)
            }
        ActivityScenario.launch<CameraXActivity>(intent).useInCameraTest { scenario ->
            scenario.waitForViewfinderIdleDirect()
            assumeTrue(scenario.withActivity { videoCapture != null })

            scenario.withActivity {
                val recorder = requireNotNull(videoCapture).output
                assertThat(recorder.audioSource).isEqualTo(AudioSpec.SOURCE_MIC)
                assertThat(recorder.targetAudioChannelCount)
                    .isEqualTo(AudioSpec.CHANNEL_COUNT_STEREO)
            }
        }
    }

    @SuppressLint("RestrictedApiAndroidX")
    @Test
    fun testVideoCaptureInvalidAudioIntentExtras() {
        val intent =
            Intent(launchIntent).apply {
                putExtra(INTENT_EXTRA_USE_CASE_COMBINATION, BIND_PREVIEW or BIND_VIDEO_CAPTURE)
                putExtra(INTENT_EXTRA_AUDIO_SOURCE, 999)
                putExtra(INTENT_EXTRA_AUDIO_CHANNEL_COUNT, 0)
            }
        ActivityScenario.launch<CameraXActivity>(intent).useInCameraTest { scenario ->
            scenario.waitForViewfinderIdleDirect()
            assumeTrue(scenario.withActivity { videoCapture != null })

            scenario.withActivity {
                val recorder = requireNotNull(videoCapture).output
                assertThat(recorder.audioSource).isEqualTo(AudioSpec.SOURCE_UNSPECIFIED)
                assertThat(recorder.targetAudioChannelCount).isEqualTo(0)
            }
        }
    }

    companion object {
        private const val IDLE_TIMEOUT_MS = 3_000L
        private const val TAG = "BasicUITest"

        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun data() = listOf(arrayOf(Camera2Config::class.simpleName))
    }
}
