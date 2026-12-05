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

package androidx.camera.camera2.adapter

import android.graphics.ImageFormat
import android.graphics.Rect
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.os.Build
import android.util.Pair
import android.util.Range
import android.util.Size
import androidx.camera.camera2.pipe.CameraExtensionMetadata
import androidx.camera.camera2.pipe.testing.FakeCameraExtensionMetadata
import androidx.camera.common.CameraId
import androidx.camera.core.impl.AdapterCameraInfo
import com.google.common.truth.Truth.assertThat
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.internal.DoNotInstrument

@RunWith(RobolectricTestRunner::class)
@DoNotInstrument
@Config(minSdk = Build.VERSION_CODES.TIRAMISU)
class CameraExtensionCapabilitiesAdapterTest {
    private val characteristics: Map<CameraCharacteristics.Key<*>, Any?> =
        mapOf(CameraCharacteristics.LENS_FACING to CameraCharacteristics.LENS_FACING_BACK)
    private val smallJpegSize = Size(1280, 720)
    private val largeJpegSize = Size(1920, 1080)
    private val yuvSize = Size(1280, 720)
    private val jpegRSize = Size(3840, 2160)
    private val captureOutputSizes =
        mapOf(
            ImageFormat.JPEG to setOf(smallJpegSize, largeJpegSize),
            ImageFormat.YUV_420_888 to setOf(yuvSize),
            ImageFormat.JPEG_R to setOf(jpegRSize),
        )
    private val previewOutputSizes: Map<Class<*>, Set<Size>> =
        mapOf(SurfaceTexture::class.java to setOf(Size(1280, 720)))
    private val postviewCaptureSize = Size(4000, 3000)
    private val postviewSizes =
        mapOf(
            ImageFormat.JPEG to mapOf(postviewCaptureSize to setOf(largeJpegSize)),
            ImageFormat.YUV_420_888 to
                mapOf(
                    Size(1920, 1080) to setOf(Size(640, 480)),
                    postviewCaptureSize to setOf(yuvSize),
                ),
            ImageFormat.JPEG_R to mapOf(postviewCaptureSize to setOf(jpegRSize)),
        )
    private val smallLatencyRange = Range(50L, 200L)
    private val latencyRange =
        mapOf(
            ImageFormat.JPEG to
                mapOf(smallJpegSize to smallLatencyRange, largeJpegSize to Range(100L, 500L))
        )
    private val requestKeys =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            setOf(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.EXTENSION_STRENGTH)
        } else {
            setOf(CaptureRequest.CONTROL_AF_MODE)
        }
    private val resultKeys =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            setOf(CaptureResult.CONTROL_AF_STATE, CaptureResult.EXTENSION_CURRENT_TYPE)
        } else {
            setOf(CaptureResult.CONTROL_AF_STATE)
        }

    private val extensionMetadata =
        FakeCameraExtensionMetadata(
            camera = CameraId("0"),
            cameraExtension = 0,
            isPostviewSupported = true,
            isCaptureProgressSupported = true,
            characteristics = characteristics,
            captureOutputSizes = captureOutputSizes,
            previewOutputSizes = previewOutputSizes,
            postviewSizes = postviewSizes,
            estimatedCaptureLatencyRangeMillis = latencyRange,
            requestKeys = requestKeys,
            resultKeys = resultKeys,
        )
    private val adapter = CameraExtensionCapabilitiesAdapter(extensionMetadata)

    @Test
    fun get_returnsCorrectValue() {
        assertThat(adapter.get<Int>(CameraCharacteristics.LENS_FACING))
            .isEqualTo(CameraCharacteristics.LENS_FACING_BACK)
    }

    @Test
    @Config(minSdk = Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    fun isExtensionStrengthSupported_returnsCorrectValue() {
        assertThat(adapter.isExtensionStrengthSupported()).isTrue()
    }

    @Test
    @Config(minSdk = Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    fun isCurrentExtensionModeSupported_returnsCorrectValue() {
        assertThat(adapter.isCurrentExtensionModeSupported()).isTrue()
    }

    @Test
    fun isPostviewSupported_returnsCorrectValue() {
        assertThat(adapter.isPostviewSupported()).isTrue()
    }

    @Test
    fun isPostviewSupported_whenThrowsNoSuchMethodError_returnsFalse() {
        val throwingMetadata =
            object : CameraExtensionMetadata by extensionMetadata {
                override val isPostviewSupported: Boolean
                    get() = throw NoSuchMethodError("not implemented")
            }
        assertThat(CameraExtensionCapabilitiesAdapter(throwingMetadata).isPostviewSupported())
            .isFalse()
    }

    @Test
    fun isCaptureProcessProgressSupported_returnsCorrectValue() {
        assertThat(adapter.isCaptureProcessProgressSupported()).isTrue()
    }

    @Test
    fun isCaptureProcessProgressSupported_whenThrowsIllegalArgument_returnsFalse() {
        val throwingMetadata =
            object : CameraExtensionMetadata by extensionMetadata {
                override val isCaptureProgressSupported: Boolean
                    get() = throw IllegalArgumentException("unsupported")
            }
        assertThat(
                CameraExtensionCapabilitiesAdapter(throwingMetadata)
                    .isCaptureProcessProgressSupported()
            )
            .isFalse()
    }

    @Test
    fun getOutputSizes_byFormat_returnsCorrectValue() {
        assertThat(adapter.getOutputSizes(ImageFormat.JPEG))
            .isEqualTo(captureOutputSizes[ImageFormat.JPEG])
    }

    @Test
    fun getOutputSizes_byClass_returnsCorrectValue() {
        assertThat(adapter.getOutputSizes(SurfaceTexture::class.java))
            .isEqualTo(previewOutputSizes[SurfaceTexture::class.java])
    }

    @Test
    @Config(
        minSdk = Build.VERSION_CODES.UPSIDE_DOWN_CAKE,
        maxSdk = Build.VERSION_CODES.UPSIDE_DOWN_CAKE,
    )
    fun getSupportedPostviewResolutions_api34_doesNotQueryJpegR() {
        val formats = adapter.getSupportedPostviewResolutions(postviewCaptureSize).keys

        assertThat(formats).containsExactly(ImageFormat.JPEG, ImageFormat.YUV_420_888)
    }

    @Test
    @Config(minSdk = Build.VERSION_CODES.VANILLA_ICE_CREAM)
    fun getSupportedPostviewResolutions_api35_queriesJpegR() {
        val formats = adapter.getSupportedPostviewResolutions(postviewCaptureSize).keys

        assertThat(formats)
            .containsExactly(ImageFormat.JPEG, ImageFormat.YUV_420_888, ImageFormat.JPEG_R)
    }

    @Test
    fun getPostviewSizes_returnsCorrectValue() {
        assertThat(adapter.getPostviewSizes(Size(1920, 1080), ImageFormat.YUV_420_888))
            .isEqualTo(postviewSizes[ImageFormat.YUV_420_888]!![Size(1920, 1080)])
    }

    @Test
    fun getEstimatedCaptureLatencyRangeMillis_returnsCorrectValue() {
        assertThat(adapter.getEstimatedCaptureLatencyRangeMillis(smallJpegSize, ImageFormat.JPEG))
            .isEqualTo(smallLatencyRange)
        assertThat(adapter.getEstimatedCaptureLatencyRangeMillis(largeJpegSize, ImageFormat.JPEG))
            .isEqualTo(latencyRange[ImageFormat.JPEG]?.get(largeJpegSize))
    }

    @Test
    fun getEstimatedCaptureLatencyRangeMillis_catchesNoSuchMethodError() {
        val throwingMetadata =
            object : CameraExtensionMetadata by extensionMetadata {
                override fun getEstimatedCaptureLatencyRangeMillis(
                    captureSize: Size,
                    imageFormat: Int,
                ): Range<Long>? {
                    throw NoSuchMethodError("Missing OEM latency method")
                }
            }
        val throwingAdapter = CameraExtensionCapabilitiesAdapter(throwingMetadata)

        assertThat(
                throwingAdapter.getEstimatedCaptureLatencyRangeMillis(
                    largeJpegSize,
                    ImageFormat.JPEG,
                )
            )
            .isNull()
    }

    @Test
    fun getSupportedCameraOperations_returnsUnmodifiableSet() {
        val zoomMetadata =
            FakeCameraExtensionMetadata(
                camera = CameraId("0"),
                cameraExtension = 0,
                requestKeys = setOf(CaptureRequest.CONTROL_ZOOM_RATIO),
            )
        val operations =
            CameraExtensionCapabilitiesAdapter(zoomMetadata).getSupportedCameraOperations()

        assertThat(operations).containsExactly(AdapterCameraInfo.CAMERA_OPERATION_ZOOM)
        @Suppress("UNCHECKED_CAST") val mutableView = operations as MutableSet<Int>
        assertThrows(UnsupportedOperationException::class.java) { mutableView.add(-1) }
    }

    @Test
    fun get_cachesAndReturnsDefensiveCopyForArrayCharacteristics() {
        val focalLengths = floatArrayOf(4.2f, 8.4f)
        val thumbnailSizes = arrayOf(Size(160, 120), Size(320, 240))
        val countingMetadata =
            CountingCameraExtensionMetadata(
                delegate = extensionMetadata,
                characteristics =
                    mapOf(
                        CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS to focalLengths,
                        CameraCharacteristics.JPEG_AVAILABLE_THUMBNAIL_SIZES to thumbnailSizes,
                    ),
            )
        val countingAdapter = CameraExtensionCapabilitiesAdapter(countingMetadata)

        val firstFloats =
            requireNotNull(
                countingAdapter.get<FloatArray>(
                    CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS
                )
            )
        firstFloats[0] = -1f
        val secondFloats =
            requireNotNull(
                countingAdapter.get<FloatArray>(
                    CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS
                )
            )
        assertThat(secondFloats).usingTolerance(0.0).containsExactly(4.2f, 8.4f).inOrder()

        val firstSizes =
            requireNotNull(
                countingAdapter.get<Array<Size>>(
                    CameraCharacteristics.JPEG_AVAILABLE_THUMBNAIL_SIZES
                )
            )
        firstSizes[0] = Size(1, 1)
        val secondSizes =
            requireNotNull(
                countingAdapter.get<Array<Size>>(
                    CameraCharacteristics.JPEG_AVAILABLE_THUMBNAIL_SIZES
                )
            )
        assertThat(secondSizes.asList()).containsExactly(Size(160, 120), Size(320, 240)).inOrder()
        assertThat(countingMetadata.queriedKeys)
            .containsExactly(
                CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS,
                CameraCharacteristics.JPEG_AVAILABLE_THUMBNAIL_SIZES,
            )
    }

    @Test
    fun get_cachesAndReturnsDefensiveCopyForRectAndRectArray() {
        val activeArray = Rect(0, 0, 4000, 3000)
        val opticalBlackRegions = arrayOf(Rect(0, 0, 100, 100), Rect(100, 100, 200, 200))
        val countingMetadata =
            CountingCameraExtensionMetadata(
                delegate = extensionMetadata,
                characteristics =
                    mapOf(
                        CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE to activeArray,
                        CameraCharacteristics.SENSOR_OPTICAL_BLACK_REGIONS to opticalBlackRegions,
                    ),
            )
        val countingAdapter = CameraExtensionCapabilitiesAdapter(countingMetadata)

        val firstRect =
            requireNotNull(
                countingAdapter.get<Rect>(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE)
            )
        firstRect.set(1, 2, 3, 4)
        val secondRect =
            requireNotNull(
                countingAdapter.get<Rect>(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE)
            )
        assertThat(secondRect).isEqualTo(Rect(0, 0, 4000, 3000))

        val firstRegions =
            requireNotNull(
                countingAdapter.get<Array<Rect>>(CameraCharacteristics.SENSOR_OPTICAL_BLACK_REGIONS)
            )
        firstRegions[0].set(9, 9, 9, 9)
        firstRegions[1] = Rect(8, 8, 8, 8)
        val secondRegions =
            requireNotNull(
                countingAdapter.get<Array<Rect>>(CameraCharacteristics.SENSOR_OPTICAL_BLACK_REGIONS)
            )
        assertThat(secondRegions.asList())
            .containsExactly(Rect(0, 0, 100, 100), Rect(100, 100, 200, 200))
            .inOrder()
        assertThat(countingMetadata.queriedKeys)
            .containsExactly(
                CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE,
                CameraCharacteristics.SENSOR_OPTICAL_BLACK_REGIONS,
            )
    }

    @Test
    fun get_blockedIpcForOneKey_doesNotBlockConcurrentReadOfCachedKey() {
        val ipcStartedLatch = CountDownLatch(1)
        val releaseIpcLatch = CountDownLatch(1)
        val blockingMetadata =
            CountingCameraExtensionMetadata(
                delegate = extensionMetadata,
                characteristics =
                    mapOf(
                        CameraCharacteristics.SENSOR_ORIENTATION to 90,
                        CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE to Range(1.0f, 5.0f),
                    ),
                onGet = { key ->
                    if (key == CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE) {
                        ipcStartedLatch.countDown()
                        assertThat(releaseIpcLatch.await(5, TimeUnit.SECONDS)).isTrue()
                    }
                },
            )
        val blockingAdapter = CameraExtensionCapabilitiesAdapter(blockingMetadata)

        // Warm SENSOR_ORIENTATION so it is already cached before the blocking IPC begins.
        assertThat(blockingAdapter.get<Int>(CameraCharacteristics.SENSOR_ORIENTATION)).isEqualTo(90)

        var backgroundRange: Range<Float>? = null
        val backgroundThread = thread {
            backgroundRange =
                blockingAdapter.get<Range<Float>>(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)
        }
        try {
            assertThat(ipcStartedLatch.await(5, TimeUnit.SECONDS)).isTrue()
            // Reading the already-cached key must succeed immediately while the other key's IPC
            // is still blocked.
            assertThat(blockingAdapter.get<Int>(CameraCharacteristics.SENSOR_ORIENTATION))
                .isEqualTo(90)
        } finally {
            releaseIpcLatch.countDown()
            backgroundThread.join(5000)
        }

        assertThat(backgroundRange).isEqualTo(Range(1.0f, 5.0f))
    }

    @Test
    fun get_queriesSingleKeyOnceAndCachesResult() {
        val expectedRange = Range(1.0f, 5.0f)
        val countingMetadata =
            CountingCameraExtensionMetadata(
                delegate = extensionMetadata,
                characteristics =
                    mapOf(
                        CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE to expectedRange,
                        CameraCharacteristics.SENSOR_ORIENTATION to 90,
                    ),
            )
        val countingAdapter = CameraExtensionCapabilitiesAdapter(countingMetadata)

        assertThat(countingMetadata.queriedKeys).isEmpty()
        assertThat(countingAdapter.getExtensionZoomRange()).isEqualTo(expectedRange)
        assertThat(countingAdapter.getExtensionZoomRange()).isEqualTo(expectedRange)
        assertThat(
                countingAdapter.get<Range<Float>>(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)
            )
            .isEqualTo(expectedRange)

        assertThat(countingMetadata.queriedKeys)
            .containsExactly(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)
    }

    @Test
    fun get_keyNotInExtensionMetadataKeys_returnsNullWithoutQueryingMetadata() {
        val countingMetadata =
            CountingCameraExtensionMetadata(
                delegate = extensionMetadata,
                characteristics =
                    mapOf(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE to Range(1.0f, 5.0f)),
                keysOverride = emptySet(),
            )
        val countingAdapter = CameraExtensionCapabilitiesAdapter(countingMetadata)

        assertThat(countingAdapter.getExtensionZoomRange()).isNull()
        assertThat(countingAdapter.getExtensionAvailableStabilizationModes()).isNull()
        assertThat(countingMetadata.queriedKeys).isEmpty()
    }

    @Test
    fun get_whenKeyAbsentOrThrows_cachesNullResult() {
        listOf<Throwable?>(
                null,
                IllegalArgumentException("bad key"),
                AssertionError("missing key"),
            )
            .forEach { failure ->
                val countingMetadata =
                    CountingCameraExtensionMetadata(
                        delegate = extensionMetadata,
                        characteristics = mapOf(CameraCharacteristics.SENSOR_ORIENTATION to 90),
                        keysOverride =
                            setOf(
                                CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE,
                                CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES,
                            ),
                        onGet = { failure?.let { throw it } },
                    )
                val countingAdapter = CameraExtensionCapabilitiesAdapter(countingMetadata)

                assertThat(countingAdapter.getExtensionZoomRange()).isNull()
                assertThat(countingAdapter.getExtensionZoomRange()).isNull()
                assertThat(countingAdapter.getExtensionAvailableStabilizationModes()).isNull()
                assertThat(countingAdapter.getExtensionAvailableStabilizationModes()).isNull()

                assertThat(countingMetadata.queriedKeys)
                    .containsExactly(
                        CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE,
                        CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES,
                    )
            }
    }

    @Test
    fun getExtensionAvailableStabilizationModes_cachesAndReturnsDefensiveCopy() {
        val modes = intArrayOf(CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_ON)
        val countingMetadata =
            CountingCameraExtensionMetadata(
                delegate = extensionMetadata,
                characteristics =
                    mapOf(
                        CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES to modes
                    ),
            )
        val countingAdapter = CameraExtensionCapabilitiesAdapter(countingMetadata)

        val firstCall = requireNotNull(countingAdapter.getExtensionAvailableStabilizationModes())
        assertThat(firstCall.asList())
            .containsExactly(CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_ON)
        firstCall[0] = -1

        val secondCall = requireNotNull(countingAdapter.getExtensionAvailableStabilizationModes())
        assertThat(secondCall.asList())
            .containsExactly(CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_ON)
        assertThat(countingMetadata.queriedKeys)
            .containsExactly(CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES)
    }

    @Test
    fun getAvailableCaptureRequestKeys_returnsCorrectValue() {
        assertThat(adapter.getAvailableCaptureRequestKeys()).isEqualTo(requestKeys)
    }

    @Test
    fun getAvailableCaptureResultKeys_returnsCorrectValue() {
        assertThat(adapter.getAvailableCaptureResultKeys()).isEqualTo(resultKeys)
    }

    @Test
    fun getAvailableCharacteristicsKeyValues_returnsCorrectValue() {
        val expected = characteristics.map { Pair.create(it.key as Any, it.value as Any) }
        assertThat(adapter.getAvailableCharacteristicsKeyValues())
            .containsExactlyElementsIn(expected)
    }

    private class CountingCameraExtensionMetadata(
        private val delegate: CameraExtensionMetadata,
        private val characteristics: Map<CameraCharacteristics.Key<*>, Any?>,
        private val keysOverride: Set<CameraCharacteristics.Key<*>> = characteristics.keys,
        private val onGet: ((CameraCharacteristics.Key<*>) -> Unit)? = null,
    ) : CameraExtensionMetadata by delegate {
        val queriedKeys = mutableListOf<CameraCharacteristics.Key<*>>()

        override val keys: Set<CameraCharacteristics.Key<*>>
            get() = keysOverride

        @Suppress("UNCHECKED_CAST")
        override fun <T : Any> get(key: CameraCharacteristics.Key<T>): T? {
            queriedKeys.add(key)
            onGet?.invoke(key)
            return characteristics[key] as T?
        }
    }
}
