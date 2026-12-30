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

import android.content.Context
import androidx.camera.camera2.pipe.testing.RobolectricCameraPipeTestRunner
import androidx.camera.camera2.pipe.testing.RobolectricCameras
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricCameraPipeTestRunner::class)
@Config(sdk = [Config.ALL_SDKS])
internal class CameraPipeTest {
    private val cameraGraphs = mutableListOf<CameraGraph>()
    private val cameraPipes = mutableListOf<CameraPipe>()

    @After
    fun tearDown() {
        for (cameraGraph in cameraGraphs) {
            cameraGraph.close()
        }
        cameraGraphs.clear()
        for (cameraPipe in cameraPipes) {
            cameraPipe.shutdown()
        }
        cameraPipes.clear()
        RobolectricCameras.clear()
    }

    @Test
    fun createCameraPipe() {
        val context = ApplicationProvider.getApplicationContext() as Context
        assertThat(context).isNotNull()

        val cameraPipe = CameraPipe(CameraPipe.Config(context)).also(cameraPipes::add)
        assertThat(cameraPipe).isNotNull()
    }

    @Test
    fun createCameraGraph() {
        val fakeCameraId = RobolectricCameras.create()
        val context = ApplicationProvider.getApplicationContext() as Context
        val cameraPipe = CameraPipe(CameraPipe.Config(context)).also(cameraPipes::add)
        val cameraGraph =
            cameraPipe
                .createCameraGraph(
                    CameraGraph.Config(
                        camera = fakeCameraId,
                        streams = listOf(),
                        defaultTemplate = RequestTemplate(0),
                    )
                )
                .also(cameraGraphs::add)
        assertThat(cameraGraph).isNotNull()
    }

    @Test
    fun iterateCameraIds() = runTest {
        val fakeCameraId = RobolectricCameras.create()
        val context = ApplicationProvider.getApplicationContext() as Context
        val cameraPipe = CameraPipe(CameraPipe.Config(context)).also(cameraPipes::add)
        val cameras = cameraPipe.cameras()
        val cameraList = cameras.getCameraIds()

        assertThat(cameraList).isNotNull()
        assertThat(cameraList!!.size).isEqualTo(1)
        assertThat(cameraList).contains(fakeCameraId)
    }
}
