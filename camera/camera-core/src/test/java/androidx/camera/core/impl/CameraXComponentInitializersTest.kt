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

package androidx.camera.core.impl

import android.content.Context
import androidx.camera.core.impl.utils.executor.CameraXExecutors
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.internal.DoNotInstrument

@RunWith(RobolectricTestRunner::class)
@DoNotInstrument
@Config(sdk = [Config.ALL_SDKS])
class CameraXComponentInitializersTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val info =
        CameraXComponentInitializer.InitializationInfo(
            context,
            cameraInfos = emptyList(),
            backgroundExecutor = CameraXExecutors.directExecutor(),
        )

    @After
    fun tearDown() {
        RecordingCameraXComponentInitializer.reset()
        CameraXComponentInitializers.resetInitializerClassNames()
    }

    @Test
    fun knownInitializers_includeCameraVideo() {
        // camera-video isn't on this test's classpath, so check the names only.
        assertThat(CameraXComponentInitializers.initializerClassNames)
            .contains("androidx.camera.video.internal.VideoComponentInitializer")
    }

    @Test
    fun load_skipsClassesThatCannotBeInstantiated() {
        val initializers =
            CameraXComponentInitializers.load(
                listOf(
                    "missing.artifact.Initializer", // E.g. the app doesn't include the artifact.
                    String::class.java.name, // Not an initializer.
                    RecordingCameraXComponentInitializer::class.java.name,
                )
            )

        assertThat(initializers.map { it.javaClass })
            .containsExactly(RecordingCameraXComponentInitializer::class.java)
    }

    @Test
    fun load_returnsInitializersInListOrder() {
        val initializers =
            CameraXComponentInitializers.load(
                listOf(
                    RecordingCameraXComponentInitializer::class.java.name,
                    OtherInitializer::class.java.name,
                )
            )

        assertThat(initializers.map { it.javaClass })
            .containsExactly(
                RecordingCameraXComponentInitializer::class.java,
                OtherInitializer::class.java,
            )
            .inOrder()
    }

    @Test
    fun notifyCameraXInitialized_passesInfoToInitializer() {
        CameraXComponentInitializers.initializerClassNames =
            listOf(RecordingCameraXComponentInitializer::class.java.name)

        CameraXComponentInitializers.notifyCameraXInitialized(info)

        assertThat(RecordingCameraXComponentInitializer.receivedInfos).containsExactly(info)
    }

    @Test
    fun notifyCameraXInitialized_throwingInitializerDoesNotBlockOthers() {
        CameraXComponentInitializers.initializerClassNames =
            listOf(
                FailingInitializer::class.java.name,
                RecordingCameraXComponentInitializer::class.java.name,
            )

        CameraXComponentInitializers.notifyCameraXInitialized(info)

        assertThat(RecordingCameraXComponentInitializer.receivedInfos).containsExactly(info)
    }

    @Test
    fun notifyCameraXInitialized_initializerWithLinkageErrorDoesNotBlockOthers() {
        CameraXComponentInitializers.initializerClassNames =
            listOf(
                LinkageErrorInitializer::class.java.name,
                RecordingCameraXComponentInitializer::class.java.name,
            )

        CameraXComponentInitializers.notifyCameraXInitialized(info)

        assertThat(RecordingCameraXComponentInitializer.receivedInfos).containsExactly(info)
    }

    class OtherInitializer : CameraXComponentInitializer {
        override fun onCameraXInitialized(info: CameraXComponentInitializer.InitializationInfo) {}
    }

    class FailingInitializer : CameraXComponentInitializer {
        override fun onCameraXInitialized(info: CameraXComponentInitializer.InitializationInfo) {
            throw IllegalStateException("Expected failure")
        }
    }

    class LinkageErrorInitializer : CameraXComponentInitializer {
        override fun onCameraXInitialized(info: CameraXComponentInitializer.InitializationInfo) {
            throw NoClassDefFoundError("Expected failure")
        }
    }
}
