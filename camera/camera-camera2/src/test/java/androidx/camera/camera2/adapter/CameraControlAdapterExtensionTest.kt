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

@file:Suppress("DEPRECATION")

package androidx.camera.camera2.adapter

import android.util.Pair
import androidx.camera.camera2.impl.CameraProperties
import androidx.camera.camera2.impl.EvCompControl
import androidx.camera.camera2.impl.FlashControl
import androidx.camera.camera2.impl.FocusMeteringControl
import androidx.camera.camera2.impl.LowLightBoostControl
import androidx.camera.camera2.impl.StillCaptureRequestControl
import androidx.camera.camera2.impl.TorchControl
import androidx.camera.camera2.impl.UseCaseCamera
import androidx.camera.camera2.impl.UseCaseManager
import androidx.camera.camera2.impl.UseCaseThreads
import androidx.camera.camera2.impl.VideoUsageControl
import androidx.camera.camera2.impl.ZoomControl
import androidx.camera.camera2.interop.Camera2CameraControl
import androidx.camera.camera2.testing.FakeUseCaseCameraRequestControl
import androidx.camera.core.UseCase
import androidx.camera.core.imagecapture.CameraCapturePipeline
import androidx.camera.core.impl.CameraExtensionMode
import androidx.camera.testing.impl.FakeCameraCapturePipeline
import com.google.common.truth.Truth.assertThat
import com.google.common.util.concurrent.MoreExecutors
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.asCoroutineDispatcher
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.robolectric.annotation.Config
import org.robolectric.annotation.internal.DoNotInstrument

@RunWith(RobolectricCameraPipeTestRunner::class)
@DoNotInstrument
@Config(sdk = [Config.ALL_SDKS])
class CameraControlAdapterExtensionTest {

    private fun createControlAdapter(useCaseManager: UseCaseManager): CameraControlAdapter {
        val executor = MoreExecutors.directExecutor()
        val dispatcher = executor.asCoroutineDispatcher()
        val threads = UseCaseThreads(CoroutineScope(Job() + dispatcher), executor, dispatcher)
        return CameraControlAdapter(
            cameraProperties = mock(CameraProperties::class.java),
            evCompControl = mock(EvCompControl::class.java),
            flashControl = mock(FlashControl::class.java),
            focusMeteringControl = mock(FocusMeteringControl::class.java),
            stillCaptureRequestControl = mock(StillCaptureRequestControl::class.java),
            torchControl = mock(TorchControl::class.java),
            lowLightBoostControl = mock(LowLightBoostControl::class.java),
            zoomControl = mock(ZoomControl::class.java),
            zslControl = ZslControlNoOpImpl(),
            camera2cameraControl = mock(Camera2CameraControl::class.java),
            useCaseManager = useCaseManager,
            threads = threads,
            videoUsageControl = VideoUsageControl(),
        )
    }

    @Test
    fun extensionControlMethods_delegateToUseCaseManagerAndActiveUseCaseCamera() {
        val useCaseManager = mock(UseCaseManager::class.java)
        val expectedLatency = Pair.create(120L, 350L)
        val fakeCamera =
            object : UseCaseCamera {
                override val requestControl = FakeUseCaseCameraRequestControl()

                override fun start() {}

                override suspend fun getCameraCapturePipeline(
                    captureMode: Int,
                    flashMode: Int,
                    flashType: Int,
                ): CameraCapturePipeline = FakeCameraCapturePipeline()

                override fun updateRepeatingRequestAsync(
                    isPrimary: Boolean,
                    runningUseCases: Collection<UseCase>,
                ): Job = CompletableDeferred(Unit)

                override fun getRealtimeStillCaptureLatency(): Pair<Long, Long>? = expectedLatency

                override fun close(disconnectCameraDevice: Boolean): Job = CompletableDeferred(Unit)
            }
        `when`(useCaseManager.camera).thenReturn(fakeCamera)

        val controlAdapter = createControlAdapter(useCaseManager)
        controlAdapter.setExtensionStrength(CameraExtensionMode.BOKEH, 65)
        controlAdapter.setExtensionStrength(CameraExtensionMode.BOKEH, -5)
        controlAdapter.setExtensionStrength(CameraExtensionMode.BOKEH, 150)
        controlAdapter.setExtensionStrength(CameraExtensionMode.NONE, 65)

        org.mockito.Mockito.verify(useCaseManager)
            .setExtensionStrength(CameraExtensionMode.BOKEH, 65)
        org.mockito.Mockito.verify(useCaseManager)
            .setExtensionStrength(CameraExtensionMode.BOKEH, -5)
        org.mockito.Mockito.verify(useCaseManager)
            .setExtensionStrength(CameraExtensionMode.BOKEH, 150)
        org.mockito.Mockito.verify(useCaseManager)
            .setExtensionStrength(CameraExtensionMode.NONE, 65)
        assertThat(controlAdapter.getRealtimeCaptureLatency()).isEqualTo(expectedLatency)
    }

    @Test
    fun extensionControlMethods_whenUseCaseCameraNull_delegatesAndReturnsNull() {
        val useCaseManager = mock(UseCaseManager::class.java)
        `when`(useCaseManager.camera).thenReturn(null)

        val controlAdapter = createControlAdapter(useCaseManager)
        controlAdapter.setExtensionStrength(CameraExtensionMode.BOKEH, 50)

        org.mockito.Mockito.verify(useCaseManager)
            .setExtensionStrength(CameraExtensionMode.BOKEH, 50)
        assertThat(controlAdapter.getRealtimeCaptureLatency()).isNull()
    }
}
