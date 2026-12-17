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

package androidx.xr.scenecore.runtime

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.xr.runtime.math.FloatSize2d
import com.google.common.truth.Truth.assertThat
import kotlin.math.PI
import kotlin.math.sqrt
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SurfaceEntityTest {

    @Test
    fun curvedRect_dimensions_infiniteCurveRadius_returnsFlatQuadDimensions() {
        val shape =
            SurfaceEntity.Shape.CurvedRect(
                extents = FloatSize2d(4.0f, 5.0f),
                cornerRadius = 0.0f,
                curveRadius = Float.POSITIVE_INFINITY,
            )

        assertThat(shape.dimensions).isEqualTo(Dimensions(4.0f, 5.0f, 0.0f))
    }

    @Test
    fun curvedRect_dimensions_zeroWidthOrZeroCurveRadius_returnsZeroWidthAndDepth() {
        val zeroWidth =
            SurfaceEntity.Shape.CurvedRect(
                extents = FloatSize2d(0.0f, 5.0f),
                cornerRadius = 0.0f,
                curveRadius = 1.0f,
            )
        assertThat(zeroWidth.dimensions).isEqualTo(Dimensions(0.0f, 5.0f, 0.0f))

        val zeroRadius =
            SurfaceEntity.Shape.CurvedRect(
                extents = FloatSize2d(4.0f, 5.0f),
                cornerRadius = 0.0f,
                curveRadius = 0.0f,
            )
        assertThat(zeroRadius.dimensions).isEqualTo(Dimensions(0.0f, 5.0f, 0.0f))
    }

    @Test
    fun curvedRect_dimensions_arcLessThan180Degrees_computesChordWidthAndSagittaDepth() {
        // 120° total arc (half-angle theta = 60° < PI/2) with radius = 1:
        // width = 2 * R * sin(60°) = sqrt(3), depth = R * (1 - cos(60°)) = 0.5
        val shape =
            SurfaceEntity.Shape.CurvedRect(
                extents = FloatSize2d((2.0 * PI / 3.0).toFloat(), 5.0f),
                cornerRadius = 0.0f,
                curveRadius = 1.0f,
            )

        assertThat(shape.dimensions.width).isWithin(TOLERANCE).of(sqrt(3.0f))
        assertThat(shape.dimensions.height).isWithin(TOLERANCE).of(5.0f)
        assertThat(shape.dimensions.depth).isWithin(TOLERANCE).of(0.5f)
    }

    @Test
    fun curvedRect_dimensions_180DegreeArc_returnsDiameterWidthAndRadiusDepth() {
        // 180° semicircle (half-angle theta = PI/2) with radius = 1:
        // width = 2 * R = 2, depth = R = 1
        val shape =
            SurfaceEntity.Shape.CurvedRect(
                extents = FloatSize2d(PI.toFloat(), 5.0f),
                cornerRadius = 0.0f,
                curveRadius = 1.0f,
            )

        assertThat(shape.dimensions.width).isWithin(TOLERANCE).of(2.0f)
        assertThat(shape.dimensions.height).isWithin(TOLERANCE).of(5.0f)
        assertThat(shape.dimensions.depth).isWithin(TOLERANCE).of(1.0f)
    }

    @Test
    fun curvedRect_dimensions_arcBetween180And360Degrees_clampsWidthToDiameter() {
        // 240° total arc (half-angle theta = 120°, PI/2 < theta < PI) with radius = 1:
        // width is clamped at 2 * R = 2, depth = R * (1 - cos(120°)) = 1.5
        val shape =
            SurfaceEntity.Shape.CurvedRect(
                extents = FloatSize2d((4.0 * PI / 3.0).toFloat(), 5.0f),
                cornerRadius = 0.0f,
                curveRadius = 1.0f,
            )

        assertThat(shape.dimensions.width).isWithin(TOLERANCE).of(2.0f)
        assertThat(shape.dimensions.height).isWithin(TOLERANCE).of(5.0f)
        assertThat(shape.dimensions.depth).isWithin(TOLERANCE).of(1.5f)
    }

    @Test
    fun curvedRect_dimensions_360DegreeCylinder_returnsDiameterWidthAndDepth() {
        // 360° full cylinder (half-angle theta = PI) with radius = 1:
        // width = 2 * R = 2, depth = 2 * R = 2
        val shape =
            SurfaceEntity.Shape.CurvedRect(
                extents = FloatSize2d((2.0 * PI).toFloat(), 5.0f),
                cornerRadius = 0.0f,
                curveRadius = 1.0f,
            )

        assertThat(shape.dimensions.width).isWithin(TOLERANCE).of(2.0f)
        assertThat(shape.dimensions.height).isWithin(TOLERANCE).of(5.0f)
        assertThat(shape.dimensions.depth).isWithin(TOLERANCE).of(2.0f)
    }

    @Test
    fun curvedRect_dimensions_negativeCurveRadius_matchesPositiveCurveRadius() {
        // Negative (convex) radius of -1 with 120° arc has the same bounding box dimensions
        val shape =
            SurfaceEntity.Shape.CurvedRect(
                extents = FloatSize2d((2.0 * PI / 3.0).toFloat(), 5.0f),
                cornerRadius = 0.0f,
                curveRadius = -1.0f,
            )

        assertThat(shape.dimensions.width).isWithin(TOLERANCE).of(sqrt(3.0f))
        assertThat(shape.dimensions.height).isWithin(TOLERANCE).of(5.0f)
        assertThat(shape.dimensions.depth).isWithin(TOLERANCE).of(0.5f)
    }

    private companion object {
        const val TOLERANCE = 1e-5f
    }
}
