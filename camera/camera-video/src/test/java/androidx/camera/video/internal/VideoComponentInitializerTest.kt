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

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.camera.core.impl.CameraXComponentInitializer
import androidx.camera.core.impl.MetadataHolderService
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
    fun manifest_registersVideoComponentInitializer() {
        val metadata =
            context.packageManager
                .getServiceInfo(
                    ComponentName(context, MetadataHolderService::class.java),
                    PackageManager.GET_META_DATA or PackageManager.MATCH_DISABLED_COMPONENTS,
                )
                .metaData

        assertThat(metadata.getString(VideoComponentInitializer::class.java.name))
            .isEqualTo(CameraXComponentInitializer.METADATA_VALUE)
    }

    @Test
    fun canBeCreatedByReflection() {
        val initializer =
            Class.forName(VideoComponentInitializer::class.java.name).getConstructor().newInstance()

        assertThat(initializer).isInstanceOf(CameraXComponentInitializer::class.java)
    }
}
