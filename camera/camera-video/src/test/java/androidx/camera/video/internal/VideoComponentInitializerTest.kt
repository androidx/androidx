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
import androidx.camera.core.impl.CameraXComponentInitializer
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.internal.DoNotInstrument

@RunWith(RobolectricTestRunner::class)
@DoNotInstrument
@Config(sdk = [Config.ALL_SDKS])
class VideoComponentInitializerTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()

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
}
