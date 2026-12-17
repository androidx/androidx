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

@file:Suppress("DEPRECATION")

package androidx.xr.scenecore

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.xr.runtime.math.FloatSize2d
import com.google.common.truth.Truth.assertThat
import kotlin.math.PI
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith

@OptIn(ExperimentalSurfaceEntityCurvedRectApi::class)
@RunWith(AndroidJUnit4::class)
class SurfaceEntityTest {

    @Test
    fun surfaceProtection_toString() {
        assertThat(SurfaceEntity.SurfaceProtection.NONE.toString()).isEqualTo("NONE")
        assertThat(SurfaceEntity.SurfaceProtection.PROTECTED.toString()).isEqualTo("PROTECTED")
    }

    @Test
    fun superSampling_toString() {
        assertThat(SurfaceEntity.SuperSampling.NONE.toString()).isEqualTo("NONE")
        assertThat(SurfaceEntity.SuperSampling.PENTAGON.toString()).isEqualTo("PENTAGON")
    }

    @Test
    fun drawMode_toString() {
        assertThat(SurfaceEntity.DrawMode.TRIANGLES.toString()).isEqualTo("TRIANGLES")
        assertThat(SurfaceEntity.DrawMode.TRIANGLE_STRIP.toString()).isEqualTo("TRIANGLE_STRIP")
        assertThat(SurfaceEntity.DrawMode.TRIANGLE_FAN.toString()).isEqualTo("TRIANGLE_FAN")
    }

    @Test
    fun stereoMode_toString() {
        assertThat(SurfaceEntity.StereoMode.MONO.toString()).isEqualTo("MONO")
        assertThat(SurfaceEntity.StereoMode.TOP_BOTTOM.toString()).isEqualTo("TOP_BOTTOM")
        assertThat(SurfaceEntity.StereoMode.SIDE_BY_SIDE.toString()).isEqualTo("SIDE_BY_SIDE")
        assertThat(SurfaceEntity.StereoMode.MULTIVIEW_LEFT_PRIMARY.toString())
            .isEqualTo("MULTIVIEW_LEFT_PRIMARY")
        assertThat(SurfaceEntity.StereoMode.MULTIVIEW_RIGHT_PRIMARY.toString())
            .isEqualTo("MULTIVIEW_RIGHT_PRIMARY")
    }

    @Test
    fun blendingMode_toString() {
        assertThat(SurfaceEntity.BlendingMode.TRANSPARENT.toString()).isEqualTo("TRANSPARENT")
        assertThat(SurfaceEntity.BlendingMode.OPAQUE.toString()).isEqualTo("OPAQUE")
    }

    @Test
    fun colorSpace_toString() {
        assertThat(SurfaceEntity.ContentColorMetadata.ColorSpace.BT709.toString())
            .isEqualTo("BT709")
        assertThat(SurfaceEntity.ContentColorMetadata.ColorSpace.BT601_PAL.toString())
            .isEqualTo("BT601_PAL")
        assertThat(SurfaceEntity.ContentColorMetadata.ColorSpace.BT2020.toString())
            .isEqualTo("BT2020")
        assertThat(SurfaceEntity.ContentColorMetadata.ColorSpace.BT601_525.toString())
            .isEqualTo("BT601_525")
        assertThat(SurfaceEntity.ContentColorMetadata.ColorSpace.DISPLAY_P3.toString())
            .isEqualTo("DISPLAY_P3")
        assertThat(SurfaceEntity.ContentColorMetadata.ColorSpace.DCI_P3.toString())
            .isEqualTo("DCI_P3")
        assertThat(SurfaceEntity.ContentColorMetadata.ColorSpace.ADOBE_RGB.toString())
            .isEqualTo("ADOBE_RGB")
    }

    @Test
    fun colorTransfer_toString() {
        assertThat(SurfaceEntity.ContentColorMetadata.ColorTransfer.LINEAR.toString())
            .isEqualTo("LINEAR")
        assertThat(SurfaceEntity.ContentColorMetadata.ColorTransfer.SRGB.toString())
            .isEqualTo("SRGB")
        assertThat(SurfaceEntity.ContentColorMetadata.ColorTransfer.SDR.toString()).isEqualTo("SDR")
        assertThat(SurfaceEntity.ContentColorMetadata.ColorTransfer.GAMMA_2_2.toString())
            .isEqualTo("GAMMA_2_2")
        assertThat(SurfaceEntity.ContentColorMetadata.ColorTransfer.ST2084.toString())
            .isEqualTo("ST2084")
        assertThat(SurfaceEntity.ContentColorMetadata.ColorTransfer.HLG.toString()).isEqualTo("HLG")
    }

    @Test
    fun colorRange_toString() {
        assertThat(SurfaceEntity.ContentColorMetadata.ColorRange.FULL.toString()).isEqualTo("FULL")
        assertThat(SurfaceEntity.ContentColorMetadata.ColorRange.LIMITED.toString())
            .isEqualTo("LIMITED")
    }

    @Test
    fun curvedRect_defaultValues() {
        val rect = SurfaceEntity.Shape.CurvedRect(FloatSize2d(2.0f, 1.0f), arcDegrees = 0.0f)
        assertThat(rect.extents).isEqualTo(FloatSize2d(2.0f, 1.0f))
        assertThat(rect.arcDegrees).isEqualTo(0.0f)
        assertThat(rect.cornerRadius).isEqualTo(0.0f)
        assertThat(rect.curveRadius).isEqualTo(Float.POSITIVE_INFINITY)
    }

    @Test
    fun curvedRect_validArcDegrees_computesCurveRadius() {
        val concaveRect =
            SurfaceEntity.Shape.CurvedRect(
                extents = FloatSize2d(2.0f, 1.0f),
                arcDegrees = 180.0f,
                cornerRadius = 0.1f,
            )
        assertThat(concaveRect.arcDegrees).isEqualTo(180.0f)
        assertThat(concaveRect.curveRadius).isWithin(1e-5f).of((2.0 / PI).toFloat())

        val convexRect =
            SurfaceEntity.Shape.CurvedRect(
                extents = FloatSize2d(2.0f, 1.0f),
                arcDegrees = -180.0f,
                cornerRadius = 0.1f,
            )
        assertThat(convexRect.arcDegrees).isEqualTo(-180.0f)
        assertThat(convexRect.curveRadius).isWithin(1e-5f).of((-2.0 / PI).toFloat())
    }

    @Test
    fun curvedRect_invalidArcDegrees_throwsIllegalArgumentException() {
        assertThrows(IllegalArgumentException::class.java) {
            SurfaceEntity.Shape.CurvedRect(FloatSize2d(2.0f, 1.0f), arcDegrees = 360.1f)
        }
        assertThrows(IllegalArgumentException::class.java) {
            SurfaceEntity.Shape.CurvedRect(FloatSize2d(2.0f, 1.0f), arcDegrees = -360.1f)
        }
        assertThrows(IllegalArgumentException::class.java) {
            SurfaceEntity.Shape.CurvedRect(FloatSize2d(2.0f, 1.0f), arcDegrees = Float.NaN)
        }
        assertThrows(IllegalArgumentException::class.java) {
            SurfaceEntity.Shape.CurvedRect(
                FloatSize2d(2.0f, 1.0f),
                arcDegrees = Float.POSITIVE_INFINITY,
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            SurfaceEntity.Shape.CurvedRect(
                FloatSize2d(2.0f, 1.0f),
                arcDegrees = Float.NEGATIVE_INFINITY,
            )
        }
    }

    @Test
    fun curvedRect_invalidExtents_throwsIllegalArgumentException() {
        assertThrows(IllegalArgumentException::class.java) {
            SurfaceEntity.Shape.CurvedRect(FloatSize2d(-1.0f, 1.0f), arcDegrees = 60.0f)
        }
        assertThrows(IllegalArgumentException::class.java) {
            SurfaceEntity.Shape.CurvedRect(FloatSize2d(2.0f, -1.0f), arcDegrees = 60.0f)
        }
        assertThrows(IllegalArgumentException::class.java) {
            SurfaceEntity.Shape.CurvedRect(FloatSize2d(Float.NaN, 1.0f), arcDegrees = 60.0f)
        }
        assertThrows(IllegalArgumentException::class.java) {
            SurfaceEntity.Shape.CurvedRect(FloatSize2d(2.0f, Float.NaN), arcDegrees = 60.0f)
        }
        assertThrows(IllegalArgumentException::class.java) {
            SurfaceEntity.Shape.CurvedRect(
                FloatSize2d(Float.POSITIVE_INFINITY, 1.0f),
                arcDegrees = 60.0f,
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            SurfaceEntity.Shape.CurvedRect(
                FloatSize2d(2.0f, Float.POSITIVE_INFINITY),
                arcDegrees = 60.0f,
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            SurfaceEntity.Shape.CurvedRect(
                FloatSize2d(Float.NEGATIVE_INFINITY, 1.0f),
                arcDegrees = 60.0f,
            )
        }
    }

    @Test
    fun curvedRect_invalidCornerRadius_throwsIllegalArgumentException() {
        assertThrows(IllegalArgumentException::class.java) {
            SurfaceEntity.Shape.CurvedRect(
                FloatSize2d(2.0f, 1.0f),
                arcDegrees = 60.0f,
                cornerRadius = -0.1f,
            )
        }
        // The maximum is half of the smaller dimension, which is 0.5f for these extents.
        assertThrows(IllegalArgumentException::class.java) {
            SurfaceEntity.Shape.CurvedRect(
                FloatSize2d(2.0f, 1.0f),
                arcDegrees = 60.0f,
                cornerRadius = 0.51f,
            )
        }
    }

    @Test
    fun curvedRect_nonFiniteCornerRadius_throwsIllegalArgumentException() {
        // NaN and Infinity are rejected by the dedicated finiteness check rather than by the
        // maxRadius comparison, so the message is asserted to pin down which check fires.
        val nanFailure =
            assertThrows(IllegalArgumentException::class.java) {
                SurfaceEntity.Shape.CurvedRect(
                    FloatSize2d(2.0f, 1.0f),
                    arcDegrees = 60.0f,
                    cornerRadius = Float.NaN,
                )
            }
        assertThat(nanFailure).hasMessageThat().contains("cornerRadius must be finite")

        val infinityFailure =
            assertThrows(IllegalArgumentException::class.java) {
                SurfaceEntity.Shape.CurvedRect(
                    FloatSize2d(2.0f, 1.0f),
                    arcDegrees = 60.0f,
                    cornerRadius = Float.POSITIVE_INFINITY,
                )
            }
        assertThat(infinityFailure).hasMessageThat().contains("cornerRadius must be finite")
    }

    @Test
    fun curvedRect_boundaryValues_doesNotThrow() {
        // cornerRadius may be exactly half of the smaller dimension.
        val corner =
            SurfaceEntity.Shape.CurvedRect(
                FloatSize2d(2.0f, 1.0f),
                arcDegrees = 60.0f,
                cornerRadius = 0.5f,
            )
        assertThat(corner.cornerRadius).isEqualTo(0.5f)

        // Both ends of the arcDegrees range are inclusive.
        val maxArc = SurfaceEntity.Shape.CurvedRect(FloatSize2d(2.0f, 1.0f), arcDegrees = 360.0f)
        assertThat(maxArc.arcDegrees).isEqualTo(360.0f)
        val minArc = SurfaceEntity.Shape.CurvedRect(FloatSize2d(2.0f, 1.0f), arcDegrees = -360.0f)
        assertThat(minArc.arcDegrees).isEqualTo(-360.0f)

        // Zero extents are allowed and yield an infinite curve radius.
        val empty = SurfaceEntity.Shape.CurvedRect(FloatSize2d(0.0f, 0.0f), arcDegrees = 90.0f)
        assertThat(empty.curveRadius).isEqualTo(Float.POSITIVE_INFINITY)
    }

    @Test
    fun curvedRect_equalsAndHashCode_sameValues_areEqual() {
        val rect1 =
            SurfaceEntity.Shape.CurvedRect(
                FloatSize2d(2.0f, 1.0f),
                arcDegrees = 60.0f,
                cornerRadius = 0.1f,
            )
        val rect2 =
            SurfaceEntity.Shape.CurvedRect(
                FloatSize2d(2.0f, 1.0f),
                arcDegrees = 60.0f,
                cornerRadius = 0.1f,
            )

        assertThat(rect1).isEqualTo(rect2)
        assertThat(rect1.hashCode()).isEqualTo(rect2.hashCode())
    }

    @Test
    fun curvedRect_equals_differentValues_areNotEqual() {
        val rect =
            SurfaceEntity.Shape.CurvedRect(
                FloatSize2d(2.0f, 1.0f),
                arcDegrees = 60.0f,
                cornerRadius = 0.1f,
            )

        assertThat(rect)
            .isNotEqualTo(
                SurfaceEntity.Shape.CurvedRect(
                    FloatSize2d(3.0f, 1.0f),
                    arcDegrees = 60.0f,
                    cornerRadius = 0.1f,
                )
            )
        assertThat(rect)
            .isNotEqualTo(
                SurfaceEntity.Shape.CurvedRect(
                    FloatSize2d(2.0f, 1.0f),
                    arcDegrees = 90.0f,
                    cornerRadius = 0.1f,
                )
            )
        assertThat(rect)
            .isNotEqualTo(
                SurfaceEntity.Shape.CurvedRect(
                    FloatSize2d(2.0f, 1.0f),
                    arcDegrees = 60.0f,
                    cornerRadius = 0.2f,
                )
            )
    }

    @Test
    fun curvedRect_toString_containsAllProperties() {
        val rect =
            SurfaceEntity.Shape.CurvedRect(
                FloatSize2d(2.0f, 1.0f),
                arcDegrees = 60.0f,
                cornerRadius = 0.1f,
            )

        assertThat(rect.toString()).contains("arcDegrees=60.0")
        assertThat(rect.toString()).contains("cornerRadius=0.1")
    }
}
