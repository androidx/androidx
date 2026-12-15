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
import android.content.pm.ServiceInfo
import android.os.Bundle
import androidx.camera.core.impl.CameraXComponentInitializer.Companion.METADATA_VALUE
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.internal.DoNotInstrument

@RunWith(RobolectricTestRunner::class)
@DoNotInstrument
@Config(sdk = [Config.ALL_SDKS])
class CameraXComponentInitializersTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val info =
        CameraXComponentInitializer.InitializationInfo(context, cameraInfos = emptyList())

    @After
    fun tearDown() {
        RecordingCameraXComponentInitializer.reset()
    }

    @Test
    fun load_withoutMetadata_returnsEmpty() {
        registerMetadataHolderService(metadata = null)

        assertThat(CameraXComponentInitializers.load(context)).isEmpty()
    }

    @Test
    fun load_returnsOnlyEntriesMarkedAsInitializer() {
        registerMetadataHolderService(
            Bundle().apply {
                putString(RecordingCameraXComponentInitializer::class.java.name, METADATA_VALUE)
                // An unrelated entry, e.g. the default CameraXConfig provider.
                putString(OtherInitializer::class.java.name, "some.other.Value")
            }
        )

        val initializers = CameraXComponentInitializers.load(context)

        assertThat(initializers.map { it.javaClass })
            .containsExactly(RecordingCameraXComponentInitializer::class.java)
    }

    @Test
    fun load_skipsEntriesThatCannotBeInstantiated() {
        registerMetadataHolderService(
            Bundle().apply {
                putString("invalid.class.Name", METADATA_VALUE)
                putString(String::class.java.name, METADATA_VALUE) // Not an initializer.
                putString(RecordingCameraXComponentInitializer::class.java.name, METADATA_VALUE)
            }
        )

        val initializers = CameraXComponentInitializers.load(context)

        assertThat(initializers.map { it.javaClass })
            .containsExactly(RecordingCameraXComponentInitializer::class.java)
    }

    @Test
    fun load_returnsInitializersOrderedByClassName() {
        registerMetadataHolderService(
            Bundle().apply {
                putString(RecordingCameraXComponentInitializer::class.java.name, METADATA_VALUE)
                putString(OtherInitializer::class.java.name, METADATA_VALUE)
            }
        )

        val initializers = CameraXComponentInitializers.load(context)

        assertThat(initializers.map { it.javaClass })
            .containsExactly(
                OtherInitializer::class.java,
                RecordingCameraXComponentInitializer::class.java,
            )
            .inOrder()
    }

    @Test
    fun notifyCameraXInitialized_passesInfoToInitializer() {
        registerMetadataHolderService(
            Bundle().apply {
                putString(RecordingCameraXComponentInitializer::class.java.name, METADATA_VALUE)
            }
        )

        CameraXComponentInitializers.notifyCameraXInitialized(info)

        assertThat(RecordingCameraXComponentInitializer.receivedInfos).containsExactly(info)
    }

    @Test
    fun notifyCameraXInitialized_throwingInitializerDoesNotBlockOthers() {
        registerMetadataHolderService(
            Bundle().apply {
                // FailingInitializer sorts before RecordingCameraXComponentInitializer, so it runs
                // first.
                putString(FailingInitializer::class.java.name, METADATA_VALUE)
                putString(RecordingCameraXComponentInitializer::class.java.name, METADATA_VALUE)
            }
        )

        CameraXComponentInitializers.notifyCameraXInitialized(info)

        assertThat(RecordingCameraXComponentInitializer.receivedInfos).containsExactly(info)
    }

    @Test
    fun notifyCameraXInitialized_initializerWithLinkageErrorDoesNotBlockOthers() {
        registerMetadataHolderService(
            Bundle().apply {
                // LinkageErrorInitializer sorts before RecordingCameraXComponentInitializer, so it
                // runs first.
                putString(LinkageErrorInitializer::class.java.name, METADATA_VALUE)
                putString(RecordingCameraXComponentInitializer::class.java.name, METADATA_VALUE)
            }
        )

        CameraXComponentInitializers.notifyCameraXInitialized(info)

        assertThat(RecordingCameraXComponentInitializer.receivedInfos).containsExactly(info)
    }

    private fun registerMetadataHolderService(metadata: Bundle?) {
        shadowOf(context.packageManager)
            .addOrUpdateService(
                ServiceInfo().apply {
                    name = MetadataHolderService::class.java.name
                    packageName = context.packageName
                    enabled = false
                    exported = false
                    metaData = metadata
                }
            )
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
