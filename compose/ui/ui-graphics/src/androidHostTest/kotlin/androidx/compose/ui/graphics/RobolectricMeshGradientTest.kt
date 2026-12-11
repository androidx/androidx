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

package androidx.compose.ui.graphics

import android.graphics.Bitmap
import android.graphics.Picture
import android.graphics.RenderNode
import android.os.Build
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowBuild

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(minSdk = Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
class RobolectricMeshGradientTest {

    @Test
    fun testRendererSelectionOnRobolectric() {
        assertThat(Build.FINGERPRINT).isEqualTo("robolectric")
        assertThat(MeshGradientRenderer()).isInstanceOf(MeshGradientRendererImpl::class.java)
    }

    @Test
    fun testRendererSelectionOnLayoutLib() {
        ShadowBuild.setFingerprint("fake-fingerprint")
        ShadowBuild.setDevice("layoutlib")

        assertThat(MeshGradientRenderer()).isInstanceOf(MeshGradientRendererImpl::class.java)
    }

    @Test
    fun testIsLayoutLibOrRobolectricFalseOnAndroidDevice() {
        ShadowBuild.setFingerprint("fake-fingerprint")
        ShadowBuild.setDevice("other")

        assertThat(isLayoutLibOrRobolectric).isFalse()
    }

    @Test
    fun testBilinearMeshGradientRendersOnHardwareAcceleratedRecordingCanvas() {
        verifyMeshGradientRendersOnRecordingCanvas(hasBicubicColor = false)
    }

    @Test
    fun testBicubicMeshGradientRendersOnHardwareAcceleratedRecordingCanvas() {
        verifyMeshGradientRendersOnRecordingCanvas(hasBicubicColor = true)
    }

    private fun verifyMeshGradientRendersOnRecordingCanvas(hasBicubicColor: Boolean) {
        val width = 100
        val height = 100
        val painter =
            MeshGradientPainter(rows = 1, columns = 1, hasBicubicColor = hasBicubicColor) {
                setVertex(row = 0, column = 0, position = Offset(0f, 0f), color = Color.Red)
                setVertex(row = 0, column = 1, position = Offset(1f, 0f), color = Color.Blue)
                setVertex(row = 1, column = 0, position = Offset(0f, 1f), color = Color.Green)
                setVertex(row = 1, column = 1, position = Offset(1f, 1f), color = Color.Yellow)
            }

        val renderNode = RenderNode("meshGradient")
        renderNode.setPosition(0, 0, width, height)
        val recordingCanvas = renderNode.beginRecording()
        try {
            // Confirm we are exercising the hardware-accelerated RecordingCanvas path where
            // SkBitmapDevice::drawMesh is a no-op under SkiaCpuPipeline.
            assertThat(recordingCanvas.isHardwareAccelerated).isTrue()
            CanvasDrawScope().draw(
                Density(1f),
                LayoutDirection.Ltr,
                Canvas(recordingCanvas),
                Size(width.toFloat(), height.toFloat()),
            ) {
                with(painter) { draw(size) }
            }
        } finally {
            renderNode.endRecording()
        }

        val bitmap = renderToBitmap(renderNode, width, height)
        val pixelMap = bitmap.asImageBitmap().toPixelMap()
        assertEqualsWithTolerance(Color.Red, pixelMap[0, 0], 0.05f)
        assertEqualsWithTolerance(Color.Blue, pixelMap[width - 1, 0], 0.05f)
        assertEqualsWithTolerance(Color.Green, pixelMap[0, height - 1], 0.05f)
        assertEqualsWithTolerance(Color.Yellow, pixelMap[width - 1, height - 1], 0.05f)
    }

    private fun renderToBitmap(renderNode: RenderNode, width: Int, height: Int): Bitmap =
        Bitmap.createBitmap(
            object : Picture() {
                override fun beginRecording(width: Int, height: Int) = android.graphics.Canvas()

                override fun endRecording() {}

                override fun getWidth() = width

                override fun getHeight() = height

                override fun requiresHardwareAcceleration() = true

                override fun draw(canvas: android.graphics.Canvas) {
                    canvas.drawRenderNode(renderNode)
                }
            }
        )

    private fun assertEqualsWithTolerance(expected: Color, actual: Color, tolerance: Float) {
        assertWithMessage("Red channel mismatch")
            .that(actual.red)
            .isWithin(tolerance)
            .of(expected.red)
        assertWithMessage("Green channel mismatch")
            .that(actual.green)
            .isWithin(tolerance)
            .of(expected.green)
        assertWithMessage("Blue channel mismatch")
            .that(actual.blue)
            .isWithin(tolerance)
            .of(expected.blue)
        assertWithMessage("Alpha channel mismatch")
            .that(actual.alpha)
            .isWithin(tolerance)
            .of(expected.alpha)
    }
}
