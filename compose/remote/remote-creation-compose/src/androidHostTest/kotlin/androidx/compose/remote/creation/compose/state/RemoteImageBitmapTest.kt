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

package androidx.compose.remote.creation.compose.state

import android.graphics.Bitmap
import androidx.compose.remote.creation.compose.capture.RemoteCreationDisplayInfo
import androidx.compose.remote.creation.compose.capture.captureRemoteDocument
import androidx.compose.remote.creation.compose.state.RemoteImageBitmap.Companion.createOffscreenRemoteBitmap
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.graphics.asImageBitmap
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Config.TARGET_SDK])
class RemoteImageBitmapTest {

    @Test
    fun remoteBitmap_cacheKey() {
        val bitmap = createOffscreenRemoteBitmap(100, 100)

        val cacheKey = bitmap.cacheKey

        assertThat(cacheKey).isNotNull()
    }

    @Test
    fun mutableRemoteBitmap_smokeTest() {
        val bitmap = Bitmap.createBitmap(10, 10, Bitmap.Config.ARGB_8888)
        val imageBitmap = bitmap.asImageBitmap()
        val mutableBitmap = MutableRemoteImageBitmap(imageBitmap)
        val constantValue = mutableBitmap.constantValueOrNull

        assertThat(constantValue).isEqualTo(imageBitmap)
    }

    @Test
    fun remoteBitmap_urlStaticFactory() {
        val url = "https://example.com/image.png"
        val bitmap = RemoteImageBitmap(url)

        assertThat(bitmap).isNotNull()
        assertThat(bitmap.cacheKey).isEqualTo(RemoteConstantCacheKey(url))
        assertThat(bitmap.constantValueOrNull).isNull()
    }

    @Test
    fun remoteBitmap_widthTransform_reconstruction() {
        val bitmap = Bitmap.createBitmap(10, 10, Bitmap.Config.ARGB_8888).asImageBitmap()
        val remoteBitmap = RemoteImageBitmap(bitmap)
        val width = remoteBitmap.width
        val scale = RemoteFloat.createNamedRemoteFloat("scale", 2f)
        val expr = width * scale

        val replaced = expr.transform { if (it == scale) 3f.rf else null }
        assertThat(replaced).isNotNull()
    }

    @Test
    fun remoteBitmap_namedUrlWithDimensions() {
        val url = "https://example.com/image.png"
        val bitmap =
            RemoteImageBitmap.createNamedRemoteImageBitmap(
                name = "avatar",
                url = url,
                width = 300,
                height = 200,
            )

        assertThat(bitmap).isNotNull()
        assertThat(bitmap.cacheKey)
            .isEqualTo(RemoteNamedCacheKey(RemoteValue.Domain.User, "avatar"))
        assertThat(bitmap.urlOrNull).isEqualTo(url)
        assertThat(bitmap.declaredWidth).isEqualTo(300)
        assertThat(bitmap.declaredHeight).isEqualTo(200)
        assertThat(bitmap.hasIntrinsicDimensions).isFalse()
    }

    @Test
    fun remoteBitmap_encodedImageBitmap_exposesDeclaredDimensions() {
        val bitmap = Bitmap.createBitmap(24, 16, Bitmap.Config.ARGB_8888).asImageBitmap()
        val remoteBitmap = RemoteImageBitmap(bitmap)

        assertThat(remoteBitmap.urlOrNull).isNull()
        assertThat(remoteBitmap.declaredWidth).isEqualTo(24)
        assertThat(remoteBitmap.declaredHeight).isEqualTo(16)
        assertThat(remoteBitmap.hasIntrinsicDimensions).isFalse()
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun rememberNamedRemoteImageBitmap_recreatesWhenUrlChanges() = runTest {
        val urlState = mutableStateOf("https://example.com/one.png")
        val observed = mutableListOf<RemoteImageBitmap>()

        val flow =
            captureRemoteDocument(
                creationDisplayInfo = RemoteCreationDisplayInfo(100, 100, 160, 1.0f),
                context = ApplicationProvider.getApplicationContext(),
                coroutineContext = coroutineContext,
                content = {
                    observed +=
                        rememberNamedRemoteImageBitmap(name = "avatar", url = urlState.value)
                },
            )

        val job = launch { flow.collect() }
        testScheduler.advanceUntilIdle()
        assertThat(observed).hasSize(1)
        assertThat(observed[0].urlOrNull).isEqualTo("https://example.com/one.png")

        Snapshot.withMutableSnapshot { urlState.value = "https://example.com/two.png" }
        Snapshot.sendApplyNotifications()
        testScheduler.advanceUntilIdle()

        assertThat(observed).hasSize(2)
        assertThat(observed[1].urlOrNull).isEqualTo("https://example.com/two.png")
        assertThat(observed[1]).isNotSameInstanceAs(observed[0])
        job.cancel()
    }
}
