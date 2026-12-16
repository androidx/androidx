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

package androidx.camera.viewfinder.core

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

@RunWith(JUnit4::class)
class TransformationInfoTest {

    @Test
    fun equals_defaultInstancesWithCropNone_returnsTrueAndMatchingHashCode() {
        val first = TransformationInfo()
        val second = TransformationInfo()

        assertThat(first).isEqualTo(second)
        assertThat(first).isEqualTo(TransformationInfo.DEFAULT)
        assertThat(first.hashCode()).isEqualTo(second.hashCode())
        assertThat(first.hashCode()).isEqualTo(TransformationInfo.DEFAULT.hashCode())
    }

    @Test
    fun equals_sameExplicitValues_returnsTrueAndMatchingHashCode() {
        val first =
            TransformationInfo(
                sourceRotation = 90,
                isSourceMirroredHorizontally = true,
                isSourceMirroredVertically = false,
                cropRectLeft = 10f,
                cropRectTop = 20f,
                cropRectRight = 300f,
                cropRectBottom = 400f,
                transformationMode = TransformationMode.PRE_APPLIED,
            )
        val second =
            TransformationInfo(
                sourceRotation = 90,
                isSourceMirroredHorizontally = true,
                isSourceMirroredVertically = false,
                cropRectLeft = 10f,
                cropRectTop = 20f,
                cropRectRight = 300f,
                cropRectBottom = 400f,
                transformationMode = TransformationMode.PRE_APPLIED,
            )

        assertThat(first).isEqualTo(second)
        assertThat(second).isEqualTo(first)
        assertThat(first.hashCode()).isEqualTo(second.hashCode())
    }

    @Test
    fun equals_nonCanonicalNan_returnsTrueAndMatchingHashCode() {
        val nonCanonicalNan = Float.fromBits(0x7fc00001)
        val first =
            TransformationInfo(
                cropRectLeft = TransformationInfo.CROP_NONE,
                cropRectTop = TransformationInfo.CROP_NONE,
                cropRectRight = TransformationInfo.CROP_NONE,
                cropRectBottom = TransformationInfo.CROP_NONE,
            )
        val second =
            TransformationInfo(
                cropRectLeft = nonCanonicalNan,
                cropRectTop = nonCanonicalNan,
                cropRectRight = nonCanonicalNan,
                cropRectBottom = nonCanonicalNan,
            )

        assertThat(first).isEqualTo(second)
        assertThat(second).isEqualTo(first)
        assertThat(first.hashCode()).isEqualTo(second.hashCode())
    }

    @Test
    fun equals_cropNoneAndZeroOffset_returnsFalse() {
        val defaultCrop = TransformationInfo()
        val zeroLeftCrop = TransformationInfo(cropRectLeft = 0f)

        assertThat(defaultCrop).isNotEqualTo(zeroLeftCrop)
        assertThat(zeroLeftCrop).isNotEqualTo(defaultCrop)
    }

    @Test
    fun equals_mixedFiniteAndCropNone_returnsTrueAndMatchingHashCode() {
        val first = TransformationInfo(cropRectLeft = 10f, cropRectRight = 300f)
        val second = TransformationInfo(cropRectLeft = 10f, cropRectRight = 300f)

        assertThat(first).isEqualTo(second)
        assertThat(second).isEqualTo(first)
        assertThat(first.hashCode()).isEqualTo(second.hashCode())
    }

    @Test
    fun equals_negativeAndPositiveZero_consistentWithHashCode() {
        val positiveZero =
            TransformationInfo(
                cropRectLeft = 0.0f,
                cropRectTop = 0.0f,
                cropRectRight = 100f,
                cropRectBottom = 100f,
            )
        val negativeZero =
            TransformationInfo(
                cropRectLeft = -0.0f,
                cropRectTop = 0.0f,
                cropRectRight = 100f,
                cropRectBottom = 100f,
            )

        assertThat(positiveZero).isNotEqualTo(negativeZero)
        assertThat(negativeZero).isNotEqualTo(positiveZero)
        assertThat(positiveZero.hashCode()).isNotEqualTo(negativeZero.hashCode())
    }

    @Test
    fun equals_differentFields_returnsFalse() {
        val base =
            TransformationInfo(
                sourceRotation = 90,
                isSourceMirroredHorizontally = true,
                isSourceMirroredVertically = false,
                cropRectLeft = 10f,
                cropRectTop = 20f,
                cropRectRight = 300f,
                cropRectBottom = 400f,
                transformationMode = TransformationMode.PRE_APPLIED,
            )

        val variants =
            listOf(
                TransformationInfo(
                    sourceRotation = 180,
                    isSourceMirroredHorizontally = base.isSourceMirroredHorizontally,
                    isSourceMirroredVertically = base.isSourceMirroredVertically,
                    cropRectLeft = base.cropRectLeft,
                    cropRectTop = base.cropRectTop,
                    cropRectRight = base.cropRectRight,
                    cropRectBottom = base.cropRectBottom,
                    transformationMode = base.transformationMode,
                ),
                TransformationInfo(
                    sourceRotation = base.sourceRotation,
                    isSourceMirroredHorizontally = false,
                    isSourceMirroredVertically = base.isSourceMirroredVertically,
                    cropRectLeft = base.cropRectLeft,
                    cropRectTop = base.cropRectTop,
                    cropRectRight = base.cropRectRight,
                    cropRectBottom = base.cropRectBottom,
                    transformationMode = base.transformationMode,
                ),
                TransformationInfo(
                    sourceRotation = base.sourceRotation,
                    isSourceMirroredHorizontally = base.isSourceMirroredHorizontally,
                    isSourceMirroredVertically = true,
                    cropRectLeft = base.cropRectLeft,
                    cropRectTop = base.cropRectTop,
                    cropRectRight = base.cropRectRight,
                    cropRectBottom = base.cropRectBottom,
                    transformationMode = base.transformationMode,
                ),
                TransformationInfo(
                    sourceRotation = base.sourceRotation,
                    isSourceMirroredHorizontally = base.isSourceMirroredHorizontally,
                    isSourceMirroredVertically = base.isSourceMirroredVertically,
                    cropRectLeft = 11f,
                    cropRectTop = base.cropRectTop,
                    cropRectRight = base.cropRectRight,
                    cropRectBottom = base.cropRectBottom,
                    transformationMode = base.transformationMode,
                ),
                TransformationInfo(
                    sourceRotation = base.sourceRotation,
                    isSourceMirroredHorizontally = base.isSourceMirroredHorizontally,
                    isSourceMirroredVertically = base.isSourceMirroredVertically,
                    cropRectLeft = base.cropRectLeft,
                    cropRectTop = 21f,
                    cropRectRight = base.cropRectRight,
                    cropRectBottom = base.cropRectBottom,
                    transformationMode = base.transformationMode,
                ),
                TransformationInfo(
                    sourceRotation = base.sourceRotation,
                    isSourceMirroredHorizontally = base.isSourceMirroredHorizontally,
                    isSourceMirroredVertically = base.isSourceMirroredVertically,
                    cropRectLeft = base.cropRectLeft,
                    cropRectTop = base.cropRectTop,
                    cropRectRight = 301f,
                    cropRectBottom = base.cropRectBottom,
                    transformationMode = base.transformationMode,
                ),
                TransformationInfo(
                    sourceRotation = base.sourceRotation,
                    isSourceMirroredHorizontally = base.isSourceMirroredHorizontally,
                    isSourceMirroredVertically = base.isSourceMirroredVertically,
                    cropRectLeft = base.cropRectLeft,
                    cropRectTop = base.cropRectTop,
                    cropRectRight = base.cropRectRight,
                    cropRectBottom = 401f,
                    transformationMode = base.transformationMode,
                ),
                TransformationInfo(
                    sourceRotation = base.sourceRotation,
                    isSourceMirroredHorizontally = base.isSourceMirroredHorizontally,
                    isSourceMirroredVertically = base.isSourceMirroredVertically,
                    cropRectLeft = base.cropRectLeft,
                    cropRectTop = base.cropRectTop,
                    cropRectRight = base.cropRectRight,
                    cropRectBottom = base.cropRectBottom,
                    transformationMode = TransformationMode.DEFERRED,
                ),
            )

        for (variant in variants) {
            assertThat(base).isNotEqualTo(variant)
        }
    }

    @Test
    fun equals_sameInstanceNullAndOtherType() {
        val info = TransformationInfo(sourceRotation = 90)

        assertThat(info == info).isTrue()
        assertThat(info.equals(null)).isFalse()
        assertThat(info.equals("other")).isFalse()
    }
}
