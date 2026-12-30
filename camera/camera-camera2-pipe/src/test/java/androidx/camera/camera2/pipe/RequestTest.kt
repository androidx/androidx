/*
 * Copyright 2020 The Android Open Source Project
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

package androidx.camera.camera2.pipe

import android.hardware.camera2.CaptureRequest
import android.view.Surface
import androidx.camera.camera2.pipe.testing.FakeFrameInfo
import androidx.camera.camera2.pipe.testing.FakeImage
import androidx.camera.camera2.pipe.testing.FakeMetadata
import androidx.camera.camera2.pipe.testing.RobolectricCameraPipeTestRunner
import androidx.camera.common.CameraId
import androidx.camera.common.Metadata
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(RobolectricCameraPipeTestRunner::class)
@Config(sdk = [Config.NEWEST_SDK])
internal class RequestTest {
    private val request =
        Request(
            listOf(StreamId(1)),
            parameters = mapOf(CaptureRequest.EDGE_MODE to CaptureRequest.EDGE_MODE_HIGH_QUALITY),
            extras = mapOf(FakeMetadata.TEST_KEY to 42),
        )

    @Test
    fun requestHasDefaults() {
        val request = Request(listOf(StreamId(1)))

        assertThat(request.parameters).isEmpty()
        assertThat(request.extras).isEmpty()
        assertThat(request.physicalParameters).isEmpty()
        assertThat(request.template).isNull()
        assertThat(request.listeners).isEmpty()

        assertThat(request.streams).contains(StreamId(1))
    }

    @Test
    fun requestsWithIdenticalParametersAreNotEqual() {
        val request1 = Request(listOf(StreamId(1)))
        val request2 = Request(listOf(StreamId(1)))

        assertThat(request1).isNotSameInstanceAs(request2)
        assertThat(request1).isNotEqualTo(request2)
    }

    @Test
    fun requestHasNiceLoggingString() {
        val request1 = Request(listOf(StreamId(1)))

        assertThat("$request1").contains("1")
        assertThat("$request1").contains("Request")

        val requestString = request.toStringVerbose()
        assertThat(requestString).contains("42")
        assertThat(requestString).contains("parameters")
        assertThat(requestString).contains("extras")
    }

    @Test
    fun requestHasNiceLoggingString_notEqual() {
        val request1 = Request(listOf(StreamId(1)))
        val request2 = Request(listOf(StreamId(1)))

        assertThat(request1).isNotEqualTo(request2)

        // The Request string should be different if the Requests themselves are different.
        assertThat("$request1").isNotEqualTo("$request2")
    }

    @Test
    fun canReadCaptureParameters() {
        // Check with a valid test key
        assertThat(request[FakeMetadata.TEST_KEY]).isEqualTo(42)
        assertThat(request.getOrDefault(FakeMetadata.TEST_KEY, default = 24)).isEqualTo(42)

        // Check with an invalid test key
        assertThat(request[FakeMetadata.TEST_KEY_ABSENT]).isNull()
        assertThat(request.getOrDefault(FakeMetadata.TEST_KEY_ABSENT, default = 24)).isEqualTo(24)

        // Check with a valid test key
        assertThat(request.get(CaptureRequest.EDGE_MODE))
            .isEqualTo(CaptureRequest.EDGE_MODE_HIGH_QUALITY)
        assertThat(request.getOrDefault(CaptureRequest.EDGE_MODE, default = 24))
            .isEqualTo(CaptureRequest.EDGE_MODE_HIGH_QUALITY)

        // Check with an invalid test key
        assertThat(request.get(CaptureRequest.CONTROL_AE_MODE)).isNull()
        assertThat(
                request.getOrDefault(
                    CaptureRequest.CONTROL_AE_MODE,
                    default = CaptureRequest.CONTROL_AE_MODE_ON,
                )
            )
            .isEqualTo(CaptureRequest.CONTROL_AE_MODE_ON)
    }

    @Test
    fun inputRequest_removeImage_returnsImageOnlyOnce() {
        val fakeImage = FakeImage(640, 480, StreamFormat.YUV_420_888.value, 1234L)
        val inputRequest = InputRequest(fakeImage, FakeFrameInfo())

        val removedImage = inputRequest.removeImage()
        assertThat(removedImage).isSameInstanceAs(fakeImage)
        assertThat(fakeImage.isClosed).isFalse()
        assertThat(inputRequest.removeImage()).isNull()

        removedImage?.close()
        inputRequest.close()
        assertThat(fakeImage.numberOfTimesClosed).isEqualTo(1)
    }

    @Test
    fun inputRequest_close_closesImageOnce() {
        val fakeImage = FakeImage(640, 480, StreamFormat.YUV_420_888.value, 1234L)
        val inputRequest = InputRequest(fakeImage, FakeFrameInfo())

        inputRequest.close()
        inputRequest.close()

        assertThat(fakeImage.isClosed).isTrue()
        assertThat(fakeImage.numberOfTimesClosed).isEqualTo(1)
        assertThat(inputRequest.removeImage()).isNull()
    }

    @Test
    fun request_close_closesInputRequestImageOnce() {
        val fakeImage = FakeImage(640, 480, StreamFormat.YUV_420_888.value, 1234L)
        val request =
            Request(
                streams = listOf(StreamId(1)),
                inputRequest = InputRequest(fakeImage, FakeFrameInfo()),
            )

        request.close()
        request.close()

        assertThat(fakeImage.isClosed).isTrue()
        assertThat(fakeImage.numberOfTimesClosed).isEqualTo(1)
    }

    @Test
    fun canReadPhysicalParameters() {
        val cam2 = CameraId("2")
        val cam5 = CameraId("5")
        val nullMetadataKey = Metadata.Key<Int>("test.null.physical.key")
        val requestWithPhysical =
            Request(
                streams = listOf(StreamId(1)),
                physicalParameters =
                    mapOf(
                        cam2 to
                            mapOf(
                                CaptureRequest.EDGE_MODE to CaptureRequest.EDGE_MODE_HIGH_QUALITY,
                                CaptureRequest.NOISE_REDUCTION_MODE to null,
                                FakeMetadata.TEST_KEY to 99,
                                nullMetadataKey to null,
                            )
                    ),
            )

        assertThat(requestWithPhysical[cam2, CaptureRequest.EDGE_MODE])
            .isEqualTo(CaptureRequest.EDGE_MODE_HIGH_QUALITY)
        assertThat(
                requestWithPhysical.getOrDefault(
                    cam2,
                    CaptureRequest.EDGE_MODE,
                    default = CaptureRequest.EDGE_MODE_OFF,
                )
            )
            .isEqualTo(CaptureRequest.EDGE_MODE_HIGH_QUALITY)
        assertThat(requestWithPhysical[cam2, FakeMetadata.TEST_KEY]).isEqualTo(99)
        assertThat(requestWithPhysical.getOrDefault(cam2, FakeMetadata.TEST_KEY, default = 10))
            .isEqualTo(99)

        // Explicitly null-valued keys return null from get and default from getOrDefault
        assertThat(requestWithPhysical[cam2, CaptureRequest.NOISE_REDUCTION_MODE]).isNull()
        assertThat(
                requestWithPhysical.getOrDefault(
                    cam2,
                    CaptureRequest.NOISE_REDUCTION_MODE,
                    default = CaptureRequest.NOISE_REDUCTION_MODE_FAST,
                )
            )
            .isEqualTo(CaptureRequest.NOISE_REDUCTION_MODE_FAST)
        assertThat(requestWithPhysical[cam2, nullMetadataKey]).isNull()
        assertThat(requestWithPhysical.getOrDefault(cam2, nullMetadataKey, default = 55))
            .isEqualTo(55)

        // Absent key on configured physical camera
        assertThat(requestWithPhysical[cam2, CaptureRequest.CONTROL_AE_MODE]).isNull()
        assertThat(
                requestWithPhysical.getOrDefault(
                    cam2,
                    CaptureRequest.CONTROL_AE_MODE,
                    default = CaptureRequest.CONTROL_AE_MODE_ON,
                )
            )
            .isEqualTo(CaptureRequest.CONTROL_AE_MODE_ON)
        assertThat(requestWithPhysical[cam2, FakeMetadata.TEST_KEY_ABSENT]).isNull()
        assertThat(
                requestWithPhysical.getOrDefault(cam2, FakeMetadata.TEST_KEY_ABSENT, default = 10)
            )
            .isEqualTo(10)

        // Absent physical camera
        assertThat(requestWithPhysical[cam5, CaptureRequest.EDGE_MODE]).isNull()
        assertThat(
                requestWithPhysical.getOrDefault(
                    cam5,
                    CaptureRequest.EDGE_MODE,
                    default = CaptureRequest.EDGE_MODE_OFF,
                )
            )
            .isEqualTo(CaptureRequest.EDGE_MODE_OFF)
        assertThat(requestWithPhysical[cam5, FakeMetadata.TEST_KEY]).isNull()
        assertThat(requestWithPhysical.getOrDefault(cam5, FakeMetadata.TEST_KEY, default = 10))
            .isEqualTo(10)
    }

    @Test
    fun toStringVerbose_includesPhysicalParametersOnlyWhenNonEmpty() {
        assertThat(request.toStringVerbose()).doesNotContain("physicalParameters")

        val cam5 = CameraId("5")
        val requestWithPhysical =
            Request(
                streams = listOf(StreamId(1)),
                physicalParameters =
                    mapOf(
                        cam5 to
                            mapOf(CaptureRequest.EDGE_MODE to CaptureRequest.EDGE_MODE_HIGH_QUALITY)
                    ),
            )

        assertThat(requestWithPhysical.toString()).doesNotContain("physicalParameters")
        val verboseString = requestWithPhysical.toStringVerbose()
        assertThat(verboseString).contains("physicalParameters={CameraId-5={android.edge.mode=2}}")
    }

    @Test
    fun requestMetadata_defaultPhysicalImplementations() {
        val cam2 = CameraId("2")
        val cam5 = CameraId("5")

        assertThat(EmptyRequestMetadata.physicalParameters).isEmpty()
        assertThat(EmptyRequestMetadata[cam2, CaptureRequest.EDGE_MODE]).isNull()
        assertThat(
                EmptyRequestMetadata.getOrDefault(
                    cam2,
                    CaptureRequest.EDGE_MODE,
                    CaptureRequest.EDGE_MODE_OFF,
                )
            )
            .isEqualTo(CaptureRequest.EDGE_MODE_OFF)
        assertThat(EmptyRequestMetadata[cam2, FakeMetadata.TEST_KEY]).isNull()
        assertThat(EmptyRequestMetadata.getOrDefault(cam2, FakeMetadata.TEST_KEY, 12)).isEqualTo(12)

        val minimalMetadata =
            object : RequestMetadata {
                override val keys: List<CaptureRequest.Key<*>> = emptyList()

                override fun <T : Any> get(key: CaptureRequest.Key<T>): T? = null

                override fun <T : Any> get(key: Metadata.Key<T>): T? = null

                override val metadataKeys: Set<Metadata.Key<*>> = emptySet()

                override fun <T : Any> unwrapAs(type: Class<T>): T? = null

                override val template: RequestTemplate = RequestTemplate(1)
                override val streams: Map<StreamId, Surface> = emptyMap()
                override val repeating: Boolean = false
                override val request: Request = Request(emptyList())
                override val requestNumber: RequestNumber = RequestNumber(1)
            }

        assertThat(minimalMetadata.physicalParameters).isEmpty()
        assertThat(minimalMetadata[cam2, CaptureRequest.EDGE_MODE]).isNull()
        assertThat(
                minimalMetadata.getOrDefault(
                    cam2,
                    CaptureRequest.EDGE_MODE,
                    CaptureRequest.EDGE_MODE_OFF,
                )
            )
            .isEqualTo(CaptureRequest.EDGE_MODE_OFF)
        assertThat(minimalMetadata[cam2, FakeMetadata.TEST_KEY]).isNull()
        assertThat(minimalMetadata.getOrDefault(cam2, FakeMetadata.TEST_KEY, 12)).isEqualTo(12)

        val metadataWithPhysical =
            object : RequestMetadata {
                override val keys: List<CaptureRequest.Key<*>> = emptyList()

                override fun <T : Any> get(key: CaptureRequest.Key<T>): T? = null

                override fun <T : Any> get(key: Metadata.Key<T>): T? = null

                override val metadataKeys: Set<Metadata.Key<*>> = emptySet()

                override fun <T : Any> unwrapAs(type: Class<T>): T? = null

                override val template: RequestTemplate = RequestTemplate(1)
                override val streams: Map<StreamId, Surface> = emptyMap()
                override val repeating: Boolean = false
                override val request: Request = Request(emptyList())
                override val requestNumber: RequestNumber = RequestNumber(2)
                override val physicalParameters: Map<CameraId, Map<Any, Any?>> =
                    mapOf(
                        cam2 to
                            mapOf(
                                CaptureRequest.EDGE_MODE to CaptureRequest.EDGE_MODE_HIGH_QUALITY,
                                CaptureRequest.NOISE_REDUCTION_MODE to null,
                                FakeMetadata.TEST_KEY to 99,
                            )
                    )
            }

        assertThat(metadataWithPhysical[cam2, CaptureRequest.EDGE_MODE])
            .isEqualTo(CaptureRequest.EDGE_MODE_HIGH_QUALITY)
        assertThat(
                metadataWithPhysical.getOrDefault(
                    cam2,
                    CaptureRequest.EDGE_MODE,
                    CaptureRequest.EDGE_MODE_OFF,
                )
            )
            .isEqualTo(CaptureRequest.EDGE_MODE_HIGH_QUALITY)
        assertThat(metadataWithPhysical[cam2, CaptureRequest.NOISE_REDUCTION_MODE]).isNull()
        assertThat(
                metadataWithPhysical.getOrDefault(
                    cam2,
                    CaptureRequest.NOISE_REDUCTION_MODE,
                    CaptureRequest.NOISE_REDUCTION_MODE_FAST,
                )
            )
            .isEqualTo(CaptureRequest.NOISE_REDUCTION_MODE_FAST)
        assertThat(metadataWithPhysical[cam2, FakeMetadata.TEST_KEY]).isEqualTo(99)
        assertThat(metadataWithPhysical.getOrDefault(cam2, FakeMetadata.TEST_KEY, 10)).isEqualTo(99)
        assertThat(metadataWithPhysical[cam2, FakeMetadata.TEST_KEY_ABSENT]).isNull()
        assertThat(metadataWithPhysical.getOrDefault(cam2, FakeMetadata.TEST_KEY_ABSENT, 10))
            .isEqualTo(10)
        assertThat(metadataWithPhysical[cam5, CaptureRequest.EDGE_MODE]).isNull()
        assertThat(
                metadataWithPhysical.getOrDefault(
                    cam5,
                    CaptureRequest.EDGE_MODE,
                    CaptureRequest.EDGE_MODE_OFF,
                )
            )
            .isEqualTo(CaptureRequest.EDGE_MODE_OFF)
    }
}
