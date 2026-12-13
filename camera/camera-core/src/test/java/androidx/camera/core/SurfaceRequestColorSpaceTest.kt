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

package androidx.camera.core

import android.os.Looper
import android.util.Size
import androidx.arch.core.util.Function
import androidx.camera.core.impl.StreamSpec
import androidx.camera.core.impl.utils.executor.CameraXExecutors.mainThreadExecutor
import androidx.camera.core.processing.DefaultSurfaceProcessor
import androidx.camera.core.processing.SurfaceProcessorInternal
import androidx.camera.core.streamsharing.StreamSharing
import androidx.camera.testing.fakes.FakeCamera
import androidx.camera.testing.impl.fakes.FakeSurfaceProcessorInternal
import androidx.camera.testing.impl.fakes.FakeUseCaseConfigFactory
import com.google.common.truth.Truth.assertThat
import java.util.concurrent.atomic.AtomicReference
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.internal.DoNotInstrument
import org.robolectric.util.ReflectionHelpers

@RunWith(RobolectricTestRunner::class)
@DoNotInstrument
@Config(sdk = [Config.TARGET_SDK])
class SurfaceRequestColorSpaceTest {

    private lateinit var fakeCamera: FakeCamera
    private lateinit var fakeSurfaceProcessor: FakeSurfaceProcessorInternal
    private var previousSurfaceProcessorSupplier:
        Function<DynamicRange, SurfaceProcessorInternal>? =
        null
    private val boundUseCases = mutableListOf<UseCase>()
    private val activeSurfaceRequests = mutableListOf<SurfaceRequest>()

    @Before
    fun setUp() {
        fakeCamera = FakeCamera()
        fakeSurfaceProcessor = FakeSurfaceProcessorInternal(mainThreadExecutor())
        previousSurfaceProcessorSupplier =
            ReflectionHelpers.getStaticField(
                DefaultSurfaceProcessor.Factory::class.java,
                "sSupplier",
            )
        DefaultSurfaceProcessor.Factory.setSupplier { fakeSurfaceProcessor }
    }

    @After
    fun tearDown() {
        for (useCase in boundUseCases) {
            useCase.unbindFromCamera(fakeCamera)
        }
        boundUseCases.clear()
        for (request in activeSurfaceRequests) {
            request.willNotProvideSurface()
            request.deferrableSurface.close()
        }
        activeSurfaceRequests.clear()
        fakeSurfaceProcessor.release()
        fakeSurfaceProcessor.cleanUp()
        previousSurfaceProcessorSupplier?.let { DefaultSurfaceProcessor.Factory.setSupplier(it) }
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun surfaceRequest_defaultConstructors_defaultColorSpaceToUnspecified() {
        val request3Arg = SurfaceRequest(Size(640, 480), fakeCamera) {}
        activeSurfaceRequests.add(request3Arg)
        assertThat(request3Arg.colorSpace).isEqualTo(ColorSpace.UNSPECIFIED)

        val request5Arg =
            SurfaceRequest(
                Size(640, 480),
                fakeCamera,
                DynamicRange.SDR,
                StreamSpec.FRAME_RATE_RANGE_UNSPECIFIED,
            ) {}
        activeSurfaceRequests.add(request5Arg)
        assertThat(request5Arg.colorSpace).isEqualTo(ColorSpace.UNSPECIFIED)
    }

    @Test
    fun preview_propagatesStreamSpecColorSpaceToSurfaceRequestAndSessionConfig() {
        val receivedRequest = AtomicReference<SurfaceRequest>()
        val preview = Preview.Builder().build()
        preview.setSurfaceProvider(mainThreadExecutor()) { request ->
            activeSurfaceRequests.add(request)
            receivedRequest.set(request)
            request.willNotProvideSurface()
        }

        preview.bindToCamera(
            fakeCamera,
            null,
            null,
            preview.getDefaultConfig(true, FakeUseCaseConfigFactory()),
        )
        boundUseCases.add(preview)
        preview.updateSuggestedStreamSpec(
            StreamSpec.builder(Size(640, 480)).setColorSpace(ColorSpace.DISPLAY_P3).build(),
            null,
        )
        shadowOf(Looper.getMainLooper()).idle()

        assertThat(requireNotNull(receivedRequest.get()).colorSpace)
            .isEqualTo(ColorSpace.DISPLAY_P3)
        assertThat(preview.sessionConfig.colorSpace).isEqualTo(ColorSpace.DISPLAY_P3)
    }

    @Test
    fun streamSharing_propagatesColorSpaceToSessionConfigAndChildSurfaceRequest() {
        val receivedChildRequest = AtomicReference<SurfaceRequest>()
        val preview = Preview.Builder().build()
        preview.setSurfaceProvider(mainThreadExecutor()) { request ->
            activeSurfaceRequests.add(request)
            receivedChildRequest.set(request)
            request.willNotProvideSurface()
        }
        val imageCapture = ImageCapture.Builder().build()
        val configFactory = FakeUseCaseConfigFactory()
        val streamSharing =
            StreamSharing(
                fakeCamera,
                null,
                CompositionSettings.DEFAULT,
                CompositionSettings.DEFAULT,
                setOf(preview, imageCapture),
                emptyList(),
                configFactory,
            )

        streamSharing.bindToCamera(
            fakeCamera,
            null,
            null,
            streamSharing.getDefaultConfig(true, configFactory),
        )
        boundUseCases.add(streamSharing)
        streamSharing.updateSuggestedStreamSpec(
            StreamSpec.builder(Size(640, 480)).setColorSpace(ColorSpace.DISPLAY_P3).build(),
            null,
        )
        shadowOf(Looper.getMainLooper()).idle()

        assertThat(streamSharing.sessionConfig.colorSpace).isEqualTo(ColorSpace.DISPLAY_P3)
        assertThat(requireNotNull(receivedChildRequest.get()).colorSpace)
            .isEqualTo(ColorSpace.DISPLAY_P3)
    }
}
