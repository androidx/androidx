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

package androidx.camera.video.internal

import android.content.Context
import android.media.MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface
import android.media.MediaFormat.MIMETYPE_VIDEO_AVC
import android.media.MediaFormat.MIMETYPE_VIDEO_HEVC
import android.media.MediaFormat.createVideoFormat
import androidx.camera.core.impl.CameraXComponentInitializer
import androidx.camera.core.impl.utils.executor.CameraXExecutors
import androidx.camera.video.internal.utils.CodecUtil
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import java.util.concurrent.Executor
import java.util.concurrent.RejectedExecutionException
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.internal.DoNotInstrument
import org.robolectric.shadows.MediaCodecInfoBuilder
import org.robolectric.shadows.ShadowMediaCodecList

@RunWith(RobolectricTestRunner::class)
@DoNotInstrument
@Config(sdk = [Config.ALL_SDKS])
class VideoComponentInitializerTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Before
    fun setUp() {
        resetCodecState()
    }

    @After
    fun tearDown() {
        resetCodecState()
    }

    @Test
    fun className_matchesTheNameCameraXLooksUp() {
        // CameraXComponentInitializers in camera-core looks up this class by name. Renaming or
        // moving the class needs the same change there.
        assertThat(VideoComponentInitializer::class.java.name)
            .isEqualTo("androidx.camera.video.internal.VideoComponentInitializer")
    }

    @Test
    fun canBeCreatedByReflection() {
        val initializer =
            Class.forName(VideoComponentInitializer::class.java.name).getConstructor().newInstance()

        assertThat(initializer).isInstanceOf(CameraXComponentInitializer::class.java)
    }

    @Test
    fun onCameraXInitialized_preloadsEncoderInfos() {
        // Arrange.
        addVideoEncoder(MIMETYPE_VIDEO_AVC, "FakeAvcEncoder")
        val initializer = VideoComponentInitializer()

        // Act.
        initializer.onCameraXInitialized(
            CameraXComponentInitializer.InitializationInfo(
                context,
                cameraInfos = emptyList(),
                backgroundExecutor = CameraXExecutors.directExecutor(),
            )
        )
        // Codecs added after the preload are not seen, which shows the preload filled the cache.
        addVideoEncoder(MIMETYPE_VIDEO_HEVC, "FakeHevcEncoder")

        // Assert.
        assertThat(CodecUtil.getVideoEncoderMimeTypes()).containsExactly(MIMETYPE_VIDEO_AVC)
    }

    @Test
    fun onCameraXInitialized_rejectedExecution_doesNotThrow() {
        val rejectingExecutor = Executor { throw RejectedExecutionException() }
        val initializer = VideoComponentInitializer()

        initializer.onCameraXInitialized(
            CameraXComponentInitializer.InitializationInfo(
                context,
                cameraInfos = emptyList(),
                backgroundExecutor = rejectingExecutor,
            )
        )
    }

    @Test
    fun onCameraXInitialized_executorThrowsOtherException_doesNotThrow() {
        val throwingExecutor = Executor { throw IllegalStateException("Expected") }
        val initializer = VideoComponentInitializer()

        initializer.onCameraXInitialized(
            CameraXComponentInitializer.InitializationInfo(
                context,
                cameraInfos = emptyList(),
                backgroundExecutor = throwingExecutor,
            )
        )
    }

    private fun resetCodecState() {
        CodecUtil.reset()
        ShadowMediaCodecList.reset()
    }

    private fun addVideoEncoder(mimeType: String, name: String) {
        val capabilities =
            MediaCodecInfoBuilder.CodecCapabilitiesBuilder.newBuilder()
                .setMediaFormat(createVideoFormat(mimeType, 1920, 1080))
                .setIsEncoder(true)
                .setColorFormats(intArrayOf(COLOR_FormatSurface))
                .build()
        ShadowMediaCodecList.addCodec(
            MediaCodecInfoBuilder.newBuilder()
                .setName(name)
                .setIsEncoder(true)
                .setCapabilities(capabilities)
                .build()
        )
    }
}
