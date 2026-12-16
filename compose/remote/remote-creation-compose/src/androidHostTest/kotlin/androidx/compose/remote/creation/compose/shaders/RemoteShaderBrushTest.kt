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

package androidx.compose.remote.creation.compose.shaders

import android.graphics.Bitmap
import androidx.compose.remote.creation.compose.capture.RemoteComposeCreationState
import androidx.compose.remote.creation.compose.layout.RemoteContentScale
import androidx.compose.remote.creation.compose.layout.RemoteSize
import androidx.compose.remote.creation.compose.state.RemoteImageBitmap
import androidx.compose.remote.creation.compose.state.RemoteMatrix3x3
import androidx.compose.remote.creation.compose.state.RemotePaint
import androidx.compose.remote.creation.compose.state.isIdentity
import androidx.compose.remote.creation.compose.state.rf
import androidx.compose.remote.document.RemotePaintWriter
import androidx.compose.ui.graphics.asImageBitmap
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Config.TARGET_SDK])
class RemoteShaderBrushTest {

    private class FakeShader(initialMatrix: RemoteMatrix3x3) : RemoteShader() {
        init {
            remoteMatrix3x3 = initialMatrix
        }

        override fun apply(
            creationState: RemoteComposeCreationState,
            paintWriter: RemotePaintWriter,
        ) {}
    }

    private class FakeShaderBrush(private val initialMatrix: RemoteMatrix3x3) :
        RemoteShaderBrush() {
        override fun createShader(size: RemoteSize): RemoteShader = FakeShader(initialMatrix)
    }

    @Test
    fun applyTo_composesMatrixWithExistingNonIdentityMatrix() {
        val existingMatrix = RemoteMatrix3x3.createScaleX(2f.rf)
        val extraMatrix = RemoteMatrix3x3.createTranslateXy(5f.rf, 7f.rf)
        val paint = RemotePaint()

        FakeShaderBrush(existingMatrix).applyTo(paint, RemoteSize(100f.rf, 100f.rf), extraMatrix)

        assertThat(paint.shader?.remoteMatrix3x3).isEqualTo(extraMatrix * existingMatrix)
        assertThat(paint.shader?.remoteMatrix3x3).isNotEqualTo(extraMatrix)
    }

    @Test
    fun applyTo_identityMatrix_preservesExistingNonIdentityMatrix() {
        val existingMatrix = RemoteMatrix3x3.createScaleX(2f.rf)
        val paint = RemotePaint()

        FakeShaderBrush(existingMatrix)
            .applyTo(paint, RemoteSize(100f.rf, 100f.rf), RemoteMatrix3x3.createIdentity())

        assertThat(paint.shader?.remoteMatrix3x3).isEqualTo(existingMatrix)
        assertThat(paint.shader?.remoteMatrix3x3?.isIdentity).isFalse()
    }

    @Test
    fun applyTo_existingIdentityMatrix_usesProvidedMatrixDirectly() {
        val extraMatrix = RemoteMatrix3x3.createTranslateXy(5f.rf, 7f.rf)
        val paint = RemotePaint()

        FakeShaderBrush(RemoteMatrix3x3.createIdentity())
            .applyTo(paint, RemoteSize(100f.rf, 100f.rf), extraMatrix)

        assertThat(paint.shader?.remoteMatrix3x3).isSameInstanceAs(extraMatrix)
    }

    @Test
    fun imageBrush_contentScaleNone_matchingSize_usesIdentityMatrix() {
        val bitmap =
            RemoteImageBitmap(Bitmap.createBitmap(10, 20, Bitmap.Config.ARGB_8888).asImageBitmap())
        val paint = RemotePaint()

        RemoteBrush.image(bitmap, contentScale = RemoteContentScale.None)
            .applyTo(paint, RemoteSize(10f.rf, 20f.rf))

        assertThat(paint.shader?.remoteMatrix3x3?.isIdentity).isTrue()
    }

    @Test
    fun imageBrush_contentScaleNone_differentSize_centersWithTranslateMatrix() {
        val bitmap =
            RemoteImageBitmap(Bitmap.createBitmap(10, 20, Bitmap.Config.ARGB_8888).asImageBitmap())
        val size = RemoteSize(30f.rf, 50f.rf)
        val paint = RemotePaint()

        RemoteBrush.image(bitmap, contentScale = RemoteContentScale.None).applyTo(paint, size)

        val expectedDx = (size.width - bitmap.width) / 2f.rf
        val expectedDy = (size.height - bitmap.height) / 2f.rf
        assertThat(paint.shader?.remoteMatrix3x3)
            .isEqualTo(RemoteMatrix3x3.createTranslateXy(expectedDx, expectedDy))
        assertThat(paint.shader?.remoteMatrix3x3?.isIdentity).isFalse()
    }

    @Test
    fun imageBrush_contentScaleNone_withExtraMatrix_composesCenteringAndExtraMatrix() {
        val bitmap =
            RemoteImageBitmap(Bitmap.createBitmap(10, 20, Bitmap.Config.ARGB_8888).asImageBitmap())
        val size = RemoteSize(30f.rf, 50f.rf)
        val extraMatrix = RemoteMatrix3x3.createRotate(45f.rf)
        val paint = RemotePaint()

        RemoteBrush.image(bitmap, contentScale = RemoteContentScale.None)
            .applyTo(paint, size, extraMatrix)

        val expectedDx = (size.width - bitmap.width) / 2f.rf
        val expectedDy = (size.height - bitmap.height) / 2f.rf
        val expectedCentering = RemoteMatrix3x3.createTranslateXy(expectedDx, expectedDy)
        assertThat(paint.shader?.remoteMatrix3x3).isEqualTo(extraMatrix * expectedCentering)
    }
}
