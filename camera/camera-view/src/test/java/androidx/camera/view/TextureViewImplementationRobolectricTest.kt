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

package androidx.camera.view

import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.util.Size
import android.view.TextureView
import android.widget.FrameLayout
import androidx.camera.core.ColorSpace
import androidx.camera.core.DynamicRange
import androidx.camera.core.SurfaceRequest
import androidx.camera.core.impl.SessionConfig
import androidx.camera.core.impl.StreamSpec
import androidx.camera.testing.fakes.FakeCamera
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
class TextureViewImplementationRobolectricTest {

    private class FakeAvailableTextureView(context: Context) : TextureView(context) {
        var passedBitmap: Bitmap? = null
        var calledNoArgGetBitmap: Boolean = false

        override fun isAvailable(): Boolean = true

        override fun getBitmap(bitmap: Bitmap): Bitmap {
            passedBitmap = bitmap
            return bitmap
        }

        override fun getBitmap(): Bitmap? {
            calledNoArgGetBitmap = true
            return Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
        }
    }

    @Test
    @Config(minSdk = Build.VERSION_CODES.O)
    fun getPreviewBitmap_withDisplayP3_passesDisplayP3BitmapToTextureView() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val parent = FrameLayout(context)
        val impl = TextureViewImplementation(parent, PreviewTransformation())
        val fakeTextureView = FakeAvailableTextureView(context).apply { layout(0, 0, 32, 24) }
        val surfaceRequest =
            SurfaceRequest(
                Size(32, 24),
                FakeCamera(),
                /* isPrimary= */ true,
                DynamicRange.SDR,
                SessionConfig.DEFAULT_SESSION_TYPE,
                StreamSpec.FRAME_RATE_RANGE_UNSPECIFIED,
                ColorSpace.DISPLAY_P3,
            ) {}
        impl.mTextureView = fakeTextureView
        impl.mSurfaceRequest = surfaceRequest

        val bitmap = impl.previewBitmap
        try {
            val expectedP3 =
                android.graphics.ColorSpace.get(android.graphics.ColorSpace.Named.DISPLAY_P3)
            assertThat(fakeTextureView.calledNoArgGetBitmap).isFalse()
            assertThat(fakeTextureView.passedBitmap).isSameInstanceAs(bitmap)
            assertThat(requireNotNull(bitmap).colorSpace).isEqualTo(expectedP3)
        } finally {
            bitmap?.recycle()
            surfaceRequest.willNotProvideSurface()
            surfaceRequest.deferrableSurface.close()
        }
    }

    @Test
    fun getPreviewBitmap_withSrgb_usesDefaultNoArgGetBitmap() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val parent = FrameLayout(context)
        val impl = TextureViewImplementation(parent, PreviewTransformation())
        val fakeTextureView = FakeAvailableTextureView(context).apply { layout(0, 0, 32, 24) }
        val surfaceRequest =
            SurfaceRequest(
                Size(32, 24),
                FakeCamera(),
                /* isPrimary= */ true,
                DynamicRange.SDR,
                SessionConfig.DEFAULT_SESSION_TYPE,
                StreamSpec.FRAME_RATE_RANGE_UNSPECIFIED,
                ColorSpace.SRGB,
            ) {}
        impl.mTextureView = fakeTextureView
        impl.mSurfaceRequest = surfaceRequest

        val bitmap = impl.previewBitmap
        try {
            assertThat(fakeTextureView.calledNoArgGetBitmap).isTrue()
            assertThat(fakeTextureView.passedBitmap).isNull()
            assertThat(bitmap).isNotNull()
        } finally {
            bitmap?.recycle()
            surfaceRequest.willNotProvideSurface()
            surfaceRequest.deferrableSurface.close()
        }
    }
}
