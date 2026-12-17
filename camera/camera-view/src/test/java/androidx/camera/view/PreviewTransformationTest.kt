/*
 * Copyright 2021 The Android Open Source Project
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
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.RectF
import android.util.LayoutDirection
import android.util.Size
import android.view.Surface
import android.view.Surface.ROTATION_0
import android.view.TextureView
import android.view.View
import androidx.camera.core.CameraInfo
import androidx.camera.core.CameraSelector
import androidx.camera.core.SurfaceRequest
import androidx.camera.core.impl.AdapterCameraInfo
import androidx.camera.core.impl.CameraConfigs
import androidx.camera.core.impl.CameraInfoInternal
import androidx.camera.core.impl.ForwardingCameraInfo
import androidx.camera.core.impl.ImageOutputConfig.ROTATION_NOT_SPECIFIED
import androidx.camera.core.impl.ImageOutputConfig.RotationValue
import androidx.camera.core.impl.utils.TransformUtils.getRectToRect
import androidx.camera.core.impl.utils.TransformUtils.rotateSize
import androidx.camera.core.impl.utils.TransformUtils.sizeToVertices
import androidx.camera.core.impl.utils.TransformUtils.within360
import androidx.camera.testing.fakes.FakeCameraInfoInternal
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import kotlin.math.roundToInt
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.internal.DoNotInstrument

// Size of the PreviewView. Aspect ratio 2:1.
private val PREVIEW_VIEW_SIZE = Size(400, 200)
private val PIVOTED_PREVIEW_VIEW_SIZE = Size(PREVIEW_VIEW_SIZE.height, PREVIEW_VIEW_SIZE.width)

// Size of the Surface. Aspect ratio 3:2.
private val SURFACE_SIZE = Size(60, 40)

// 2:1 crop rect.
private val CROP_RECT = Rect(20, 0, 40, 40)

// Off-center crop rect with 0 rotation.
private val CROP_RECT_0 = Rect(0, 15, 20, 25)

// Off-center crop rect with 90 rotation.
private val CROP_RECT_90 = Rect(10, 0, 50, 20)

// 1:1 crop rect.
private val FIT_SURFACE_SIZE = Size(60, 60)
private val MISMATCHED_CROP_RECT = Rect(0, 0, 60, 60)
private const val FLOAT_ERROR = 1e-3f

private const val FRONT_CAMERA = true
private const val BACK_CAMERA = false

private const val ARBITRARY_ROTATION = Surface.ROTATION_0

/** Instrument tests for [PreviewTransformation]. */
@RunWith(RobolectricTestRunner::class)
@DoNotInstrument
@Config(sdk = [Config.ALL_SDKS])
class PreviewTransformationTest {

    private lateinit var mPreviewTransform: PreviewTransformation
    private lateinit var mView: View

    @Before
    fun setUp() {
        mPreviewTransform = PreviewTransformation()
        mView = View(ApplicationProvider.getApplicationContext())
    }

    @Test
    fun cropRectWidthOffByOnePixel_match() {
        assertThat(
                isCropRectAspectRatioMatchPreviewView(
                    Rect(0, 0, PREVIEW_VIEW_SIZE.height + 1, PREVIEW_VIEW_SIZE.width - 1)
                )
            )
            .isTrue()
    }

    @Test
    fun cropRectWidthOffByTwoPixels_mismatch() {
        assertThat(
                isCropRectAspectRatioMatchPreviewView(
                    Rect(0, 0, PREVIEW_VIEW_SIZE.height + 2, PREVIEW_VIEW_SIZE.width - 2)
                )
            )
            .isFalse()
    }

    private fun isCropRectAspectRatioMatchPreviewView(cropRect: Rect): Boolean {
        mPreviewTransform.setTransformationInfo(
            // Height and width is swapped because rotation is 90°.
            SurfaceRequest.TransformationInfo.of(
                cropRect,
                90,
                ARBITRARY_ROTATION,
                /*hasCameraTransform=*/ true,
                /*sensorToBufferTransform=*/ Matrix(),
                /*mirroring=*/ false,
            ),
            SURFACE_SIZE,
            BACK_CAMERA,
        )
        return mPreviewTransform.isViewportAspectRatioMatchPreviewView(PREVIEW_VIEW_SIZE)
    }

    @Test
    fun surfaceViewContentRotation_withoutCameraTransform_isRemainingRotation() {
        setTransformationInfoForContentRotation(hasCameraTransform = false)

        assertThat(mPreviewTransform.surfaceViewContentRotationDegrees).isEqualTo(90)
    }

    @Test
    fun surfaceViewContentRotation_withCameraTransform_isZero() {
        setTransformationInfoForContentRotation(hasCameraTransform = true)

        assertThat(mPreviewTransform.surfaceViewContentRotationDegrees).isEqualTo(0)
    }

    @Test
    fun surfaceViewContentRotation_withoutTransformationInfo_isZero() {
        assertThat(mPreviewTransform.surfaceViewContentRotationDegrees).isEqualTo(0)
    }

    private fun setTransformationInfoForContentRotation(hasCameraTransform: Boolean) {
        mPreviewTransform.setTransformationInfo(
            SurfaceRequest.TransformationInfo.of(
                Rect(0, 0, SURFACE_SIZE.width, SURFACE_SIZE.height),
                90,
                ROTATION_0,
                hasCameraTransform,
                /*sensorToBufferTransform=*/ Matrix(),
                /*mirroring=*/ false,
            ),
            SURFACE_SIZE,
            BACK_CAMERA,
        )
    }

    @Test
    fun getSensorToViewTransformWithBackCamera_returnConcatenatedTransform() {
        getSensorToViewTransform_returnConcatenatedTransform(BACK_CAMERA)
    }

    @Test
    fun getSensorToViewTransformWithFrontCamera_returnConcatenatedTransform() {
        getSensorToViewTransform_returnConcatenatedTransform(FRONT_CAMERA)
    }

    @Test
    fun getSensorToViewTransformWithBackCameraMirrored_returnMirroredTransform() {
        getSensorToViewTransform_returnConcatenatedTransform(BACK_CAMERA, /* mirroring= */ true)
    }

    @Test
    fun getSensorToViewTransformWithFrontCameraNotMirrored_returnNonMirroredTransform() {
        getSensorToViewTransform_returnConcatenatedTransform(FRONT_CAMERA, /* mirroring= */ false)
    }

    private fun getSensorToViewTransform_returnConcatenatedTransform(
        useFrontCameraRotation: Boolean,
        mirroring: Boolean = useFrontCameraRotation,
    ) {
        // Arrange: set up a SurfaceRequest sensor -> surface transform
        val surfaceSize = Size(640, 480)
        val sensorSize = Size(320, 240)
        val viewSize = Size(1280, 960)
        val sensorToBuffer =
            getRectToRect(
                RectF(0f, 0f, sensorSize.width.toFloat(), sensorSize.height.toFloat()),
                RectF(0f, 0f, surfaceSize.width.toFloat(), surfaceSize.height.toFloat()),
                /*rotationDegrees=*/ 0,
            )
        mPreviewTransform.setTransformationInfo(
            SurfaceRequest.TransformationInfo.of(
                Rect(0, 0, surfaceSize.width, surfaceSize.height),
                /*rotationDegrees*/ 0,
                ROTATION_0,
                /*hasCameraTransform=*/ true,
                sensorToBuffer,
                /*mirroring=*/ mirroring,
            ),
            surfaceSize,
            useFrontCameraRotation,
        )

        // Act: apply the PreviewView size
        val sensorToView =
            mPreviewTransform.getSensorToViewTransform(
                Size(viewSize.width, viewSize.height),
                LayoutDirection.LTR,
            )

        // Assert: the overall transformation is sensor -> view, mirrored only if the stream is
        // mirrored regardless of the lens facing.
        val expected =
            getRectToRect(
                RectF(0f, 0f, sensorSize.width.toFloat(), sensorSize.height.toFloat()),
                RectF(0f, 0f, viewSize.width.toFloat(), viewSize.height.toFloat()),
                /*rotationDegrees=*/ 0,
                /*mirroring=*/ mirroring,
            )
        assertThat(sensorToView).isEqualTo(expected)
    }

    @Test
    fun withoutCameraTransform_isScalingOnly() {
        // Arrange: set up a stream that is already corrected, crop rect is full rect, no
        // rotation and no camera transform.
        val croppedSize = Size(40, 20)
        mPreviewTransform.setTransformationInfo(
            SurfaceRequest.TransformationInfo.of(
                Rect(0, 0, croppedSize.width, croppedSize.height),
                /*rotationDegrees*/ 0,
                ROTATION_NOT_SPECIFIED,
                /*hasCameraTransform=*/ false,
                /*sensorToBufferTransform=*/ Matrix(),
                /*mirroring=*/ false,
            ),
            croppedSize,
            /*useFrontCameraRotation=*/ false,
        )

        // Act.
        mPreviewTransform.transformView(PREVIEW_VIEW_SIZE, LayoutDirection.LTR, mView)

        // Assert: PreviewView simply scales the output.
        assertThat(mView.scaleX)
            .isWithin(FLOAT_ERROR)
            .of(PREVIEW_VIEW_SIZE.width / croppedSize.width.toFloat())
        assertThat(mView.scaleY)
            .isWithin(FLOAT_ERROR)
            .of(PREVIEW_VIEW_SIZE.height / croppedSize.height.toFloat())
        assertThat(mView.translationX).isWithin(FLOAT_ERROR).of(0f)
        assertThat(mView.translationY).isWithin(FLOAT_ERROR).of(0f)
        // Assert: no correction needed because the stream is already correct.
        assertThat(mPreviewTransform.textureViewCorrectionMatrix.isIdentity).isTrue()
    }

    @Test
    fun correctTextureViewWith0Rotation() {
        assertThat(getTextureViewCorrection(Surface.ROTATION_0))
            .isEqualTo(
                intArrayOf(
                    0,
                    0,
                    SURFACE_SIZE.width,
                    0,
                    SURFACE_SIZE.width,
                    SURFACE_SIZE.height,
                    0,
                    SURFACE_SIZE.height,
                )
            )
    }

    @Test
    fun correctTextureViewWith90Rotation() {
        assertThat(getTextureViewCorrection(Surface.ROTATION_90))
            .isEqualTo(
                intArrayOf(
                    0,
                    SURFACE_SIZE.height,
                    0,
                    0,
                    SURFACE_SIZE.width,
                    0,
                    SURFACE_SIZE.width,
                    SURFACE_SIZE.height,
                )
            )
    }

    @Test
    fun correctTextureViewWith180Rotation() {
        assertThat(getTextureViewCorrection(Surface.ROTATION_180))
            .isEqualTo(
                intArrayOf(
                    SURFACE_SIZE.width,
                    SURFACE_SIZE.height,
                    0,
                    SURFACE_SIZE.height,
                    0,
                    0,
                    SURFACE_SIZE.width,
                    0,
                )
            )
    }

    @Test
    fun correctTextureViewWith270Rotation() {
        assertThat(getTextureViewCorrection(Surface.ROTATION_270))
            .isEqualTo(
                intArrayOf(
                    SURFACE_SIZE.width,
                    0,
                    SURFACE_SIZE.width,
                    SURFACE_SIZE.height,
                    0,
                    SURFACE_SIZE.height,
                    0,
                    0,
                )
            )
    }

    @Test
    fun correctTextureViewWithNonDefaultMirroring_adds180Degrees() {
        // With non-default mirroring, the remaining rotation is negated (equivalent to +180
        // degrees for 90/270), which swaps the ROTATION_90 and ROTATION_270 vertices.
        val expected90Vertices = getTextureViewCorrection(Surface.ROTATION_270)
        val expected270Vertices = getTextureViewCorrection(Surface.ROTATION_90)
        // Back camera with mirroring on.
        assertThat(
                getTextureViewCorrection(Surface.ROTATION_90, BACK_CAMERA, /* mirroring= */ true)
            )
            .isEqualTo(expected90Vertices)
        assertThat(
                getTextureViewCorrection(Surface.ROTATION_270, BACK_CAMERA, /* mirroring= */ true)
            )
            .isEqualTo(expected270Vertices)
        // Front camera with mirroring off.
        assertThat(
                getTextureViewCorrection(Surface.ROTATION_90, FRONT_CAMERA, /* mirroring= */ false)
            )
            .isEqualTo(expected90Vertices)
        assertThat(
                getTextureViewCorrection(Surface.ROTATION_270, FRONT_CAMERA, /* mirroring= */ false)
            )
            .isEqualTo(expected270Vertices)
    }

    @Test
    fun correctTextureViewWithExternalCamera_usesFrontCameraRotation() {
        // External cameras use the front camera rotation convention (same as CameraX core) but
        // are not mirrored by default, so the remaining rotation is negated at 90/270 degrees.
        assertThat(
                getTextureViewCorrection(
                    Surface.ROTATION_90,
                    /* useFrontCameraRotation= */ true,
                    /* mirroring= */ false,
                )
            )
            .isEqualTo(getTextureViewCorrection(Surface.ROTATION_270))
        assertThat(
                getTextureViewCorrection(
                    Surface.ROTATION_270,
                    /* useFrontCameraRotation= */ true,
                    /* mirroring= */ false,
                )
            )
            .isEqualTo(getTextureViewCorrection(Surface.ROTATION_90))
    }

    private fun getTextureViewCorrection(@RotationValue rotation: Int): IntArray {
        return getTextureViewCorrection(rotation, BACK_CAMERA)
    }

    /** Corrects TextureView based on target rotation and return the corrected vertices. */
    private fun getTextureViewCorrection(
        @RotationValue rotation: Int,
        useFrontCameraRotation: Boolean,
        mirroring: Boolean = useFrontCameraRotation,
    ): IntArray {
        // Arrange.
        mPreviewTransform.setTransformationInfo(
            SurfaceRequest.TransformationInfo.of(
                CROP_RECT,
                90,
                rotation,
                /*hasCameraTransform=*/ true,
                /*sensorToBufferTransform=*/ Matrix(),
                /*mirroring=*/ mirroring,
            ),
            SURFACE_SIZE,
            useFrontCameraRotation,
        )

        // Act.
        val surfaceVertexes = sizeToVertices(SURFACE_SIZE)
        mPreviewTransform.textureViewCorrectionMatrix.mapPoints(surfaceVertexes)
        return convertToIntArray(surfaceVertexes)
    }

    private fun convertToIntArray(elements: FloatArray): IntArray {
        val result = IntArray(elements.size)

        for ((index, element) in elements.withIndex()) {
            result[index] = element.roundToInt()
        }

        return result
    }

    @Test
    fun ratioMatch_surfaceIsScaledToFillPreviewView() {
        // Arrange.
        mPreviewTransform.setTransformationInfo(
            SurfaceRequest.TransformationInfo.of(
                CROP_RECT,
                90,
                ARBITRARY_ROTATION,
                /*hasCameraTransform=*/ true,
                /*sensorToBufferTransform=*/ Matrix(),
                /*mirroring=*/ false,
            ),
            SURFACE_SIZE,
            BACK_CAMERA,
        )

        // Act.
        mPreviewTransform.transformView(PREVIEW_VIEW_SIZE, LayoutDirection.LTR, mView)

        // Assert.
        val correctCropRectWidth =
            CROP_RECT.height().toFloat() / SURFACE_SIZE.height * SURFACE_SIZE.width
        assertThat(mView.scaleX)
            .isWithin(FLOAT_ERROR)
            .of(PREVIEW_VIEW_SIZE.width / correctCropRectWidth)
        val correctCropRectHeight: Float =
            CROP_RECT.width().toFloat() / SURFACE_SIZE.width * SURFACE_SIZE.height
        assertThat(mView.scaleY)
            .isWithin(FLOAT_ERROR)
            .of(PREVIEW_VIEW_SIZE.height / correctCropRectHeight)
        assertThat(mView.translationX).isWithin(FLOAT_ERROR).of(0f)
        assertThat(mView.translationY).isWithin(FLOAT_ERROR).of(-200f)
    }

    @Test
    fun mismatchedCropRect_fitStart() {
        assertForMismatchedCropRect(
            PreviewView.ScaleType.FIT_START,
            LayoutDirection.LTR,
            PREVIEW_VIEW_SIZE.height.toFloat() / MISMATCHED_CROP_RECT.height(),
            0f,
            0f,
            BACK_CAMERA,
        )
    }

    @Test
    fun mismatchedCropRect_fitCenter() {
        assertForMismatchedCropRect(
            PreviewView.ScaleType.FIT_CENTER,
            LayoutDirection.LTR,
            PREVIEW_VIEW_SIZE.height.toFloat() / MISMATCHED_CROP_RECT.height(),
            100f,
            0f,
            BACK_CAMERA,
        )
    }

    @Test
    fun mismatchedCropRect_fitEnd() {
        assertForMismatchedCropRect(
            PreviewView.ScaleType.FIT_END,
            LayoutDirection.LTR,
            PREVIEW_VIEW_SIZE.height.toFloat() / MISMATCHED_CROP_RECT.height(),
            200f,
            0f,
            BACK_CAMERA,
        )
    }

    @Test
    fun mismatchedCropRectFrontCamera_fitStart() {
        assertForMismatchedCropRect(
            PreviewView.ScaleType.FIT_START,
            LayoutDirection.LTR,
            PREVIEW_VIEW_SIZE.height.toFloat() / MISMATCHED_CROP_RECT.height(),
            0f,
            0f,
            FRONT_CAMERA,
        )
    }

    @Test
    fun mismatchedCropRect_fillStart() {
        assertForMismatchedCropRect(
            PreviewView.ScaleType.FILL_START,
            LayoutDirection.LTR,
            PREVIEW_VIEW_SIZE.width.toFloat() / MISMATCHED_CROP_RECT.width(),
            0f,
            0f,
            BACK_CAMERA,
        )
    }

    @Test
    fun mismatchedCropRect_fillCenter() {
        assertForMismatchedCropRect(
            PreviewView.ScaleType.FILL_CENTER,
            LayoutDirection.LTR,
            PREVIEW_VIEW_SIZE.width.toFloat() / MISMATCHED_CROP_RECT.width(),
            0f,
            -100f,
            BACK_CAMERA,
        )
    }

    @Test
    fun mismatchedCropRect_fillEnd() {
        assertForMismatchedCropRect(
            PreviewView.ScaleType.FILL_END,
            LayoutDirection.LTR,
            PREVIEW_VIEW_SIZE.width.toFloat() / MISMATCHED_CROP_RECT.width(),
            0f,
            -200f,
            BACK_CAMERA,
        )
    }

    @Test
    fun mismatchedCropRect_fitStartWithRtl_actsLikeFitEnd() {
        assertForMismatchedCropRect(
            PreviewView.ScaleType.FIT_START,
            LayoutDirection.RTL,
            PREVIEW_VIEW_SIZE.height.toFloat() / MISMATCHED_CROP_RECT.height(),
            200f,
            0f,
            BACK_CAMERA,
        )
    }

    private fun assertForMismatchedCropRect(
        scaleType: PreviewView.ScaleType,
        layoutDirection: Int,
        scale: Float,
        translationX: Float,
        translationY: Float,
        isFrontCamera: Boolean,
    ) {
        // Arrange.
        mPreviewTransform.setTransformationInfo(
            SurfaceRequest.TransformationInfo.of(
                MISMATCHED_CROP_RECT,
                90,
                ARBITRARY_ROTATION,
                /*hasCameraTransform=*/ true,
                /*sensorToBufferTransform=*/ Matrix(),
                /*mirroring=*/ isFrontCamera,
            ),
            FIT_SURFACE_SIZE,
            isFrontCamera,
        )
        mPreviewTransform.scaleType = scaleType

        // Act.
        mPreviewTransform.transformView(PREVIEW_VIEW_SIZE, layoutDirection, mView)

        // Assert.
        assertThat(mView.scaleX).isWithin(FLOAT_ERROR).of(scale)
        assertThat(mView.scaleY).isWithin(FLOAT_ERROR).of(scale)
        assertThat(mView.translationX).isWithin(FLOAT_ERROR).of(translationX)
        assertThat(mView.translationY).isWithin(FLOAT_ERROR).of(translationY)
    }

    @Test
    fun frontCamera0_transformationIsMirrored() {
        testOffCenterCropRectMirroring(FRONT_CAMERA, CROP_RECT_0, PREVIEW_VIEW_SIZE, 0)

        // Assert:
        assertThat(mView.scaleX).isWithin(FLOAT_ERROR).of(20F)
        assertThat(mView.scaleY).isWithin(FLOAT_ERROR).of(20F)
        assertThat(mView.translationX).isWithin(FLOAT_ERROR).of(-800F)
        assertThat(mView.translationY).isWithin(FLOAT_ERROR).of(-300F)
    }

    @Test
    fun backCamera0_transformationIsNotMirrored() {
        testOffCenterCropRectMirroring(BACK_CAMERA, CROP_RECT_0, PREVIEW_VIEW_SIZE, 0)

        // Assert:
        assertThat(mView.scaleX).isWithin(FLOAT_ERROR).of(20F)
        assertThat(mView.scaleY).isWithin(FLOAT_ERROR).of(20F)
        assertThat(mView.translationX).isWithin(FLOAT_ERROR).of(0F)
        assertThat(mView.translationY).isWithin(FLOAT_ERROR).of(-300F)
    }

    @Test
    fun frontCameraRotated90_transformationIsMirrored() {
        testOffCenterCropRectMirroring(FRONT_CAMERA, CROP_RECT_90, PIVOTED_PREVIEW_VIEW_SIZE, 90)

        // Assert:
        assertThat(mView.scaleX).isWithin(FLOAT_ERROR).of(6.666F)
        assertThat(mView.scaleY).isWithin(FLOAT_ERROR).of(15F)
        assertThat(mView.translationX).isWithin(FLOAT_ERROR).of(0F)
        assertThat(mView.translationY).isWithin(FLOAT_ERROR).of(-100F)
    }

    @Test
    fun previewViewSizeIs0_noOps() {
        testOffCenterCropRectMirroring(FRONT_CAMERA, CROP_RECT_90, Size(0, 0), 90)

        // Assert: no transform applied.
        assertThat(mView.scaleX).isWithin(FLOAT_ERROR).of(1F)
        assertThat(mView.scaleY).isWithin(FLOAT_ERROR).of(1F)
        assertThat(mView.translationX).isWithin(FLOAT_ERROR).of(0F)
        assertThat(mView.translationY).isWithin(FLOAT_ERROR).of(0F)
    }

    @Test
    fun backCameraRotated90_transformationIsNotMirrored() {
        testOffCenterCropRectMirroring(BACK_CAMERA, CROP_RECT_90, PIVOTED_PREVIEW_VIEW_SIZE, 90)

        // Assert:
        assertThat(mView.scaleX).isWithin(FLOAT_ERROR).of(6.666F)
        assertThat(mView.scaleY).isWithin(FLOAT_ERROR).of(15F)
        assertThat(mView.translationX).isWithin(FLOAT_ERROR).of(-200F)
        assertThat(mView.translationY).isWithin(FLOAT_ERROR).of(-100F)
    }

    @Test
    fun backCameraRotated90Mirrored_transformationIsMirrored() {
        testOffCenterCropRectMirroring(
            BACK_CAMERA,
            CROP_RECT_90,
            PIVOTED_PREVIEW_VIEW_SIZE,
            90,
            /* mirroring= */ true,
        )

        // Assert:
        assertThat(mView.scaleX).isWithin(FLOAT_ERROR).of(6.666F)
        assertThat(mView.scaleY).isWithin(FLOAT_ERROR).of(15F)
        assertThat(mView.translationX).isWithin(FLOAT_ERROR).of(0F)
        assertThat(mView.translationY).isWithin(FLOAT_ERROR).of(-100F)
    }

    @Test
    fun frontCameraRotated90NotMirrored_transformationIsNotMirrored() {
        testOffCenterCropRectMirroring(
            FRONT_CAMERA,
            CROP_RECT_90,
            PIVOTED_PREVIEW_VIEW_SIZE,
            90,
            /* mirroring= */ false,
        )

        // Assert:
        assertThat(mView.scaleX).isWithin(FLOAT_ERROR).of(6.666F)
        assertThat(mView.scaleY).isWithin(FLOAT_ERROR).of(15F)
        assertThat(mView.translationX).isWithin(FLOAT_ERROR).of(-200F)
        assertThat(mView.translationY).isWithin(FLOAT_ERROR).of(-100F)
    }

    private fun testOffCenterCropRectMirroring(
        useFrontCameraRotation: Boolean,
        cropRect: Rect,
        previewViewSize: Size,
        rotationDegrees: Int,
        mirroring: Boolean = useFrontCameraRotation,
    ) {
        mPreviewTransform.setTransformationInfo(
            SurfaceRequest.TransformationInfo.of(
                cropRect,
                rotationDegrees,
                ARBITRARY_ROTATION,
                /*hasCameraTransform=*/ true,
                /*sensorToBufferTransform=*/ Matrix(),
                /*mirroring=*/ mirroring,
            ),
            SURFACE_SIZE,
            useFrontCameraRotation,
        )
        mPreviewTransform.transformView(previewViewSize, LayoutDirection.LTR, mView)
    }

    @Test
    fun transformViewWithTextureView_invalidatesOnlyWhenCorrectionChanges() {
        var invalidateCount = 0
        val context = ApplicationProvider.getApplicationContext<Context>()
        val textureView =
            object : TextureView(context) {
                override fun invalidate() {
                    super.invalidate()
                    invalidateCount++
                }
            }
        invalidateCount = 0

        mPreviewTransform.setTransformationInfo(
            SurfaceRequest.TransformationInfo.of(
                CROP_RECT,
                /* rotationDegrees= */ 0,
                Surface.ROTATION_90,
                /* hasCameraTransform= */ true,
                /* sensorToBufferTransform= */ Matrix(),
                /* mirroring= */ false,
            ),
            SURFACE_SIZE,
            BACK_CAMERA,
        )

        // First non-identity correction updates transform and invalidates TextureView.
        mPreviewTransform.transformView(PREVIEW_VIEW_SIZE, LayoutDirection.LTR, textureView)
        assertThat(textureView.getTransform(null))
            .isEqualTo(mPreviewTransform.textureViewCorrectionMatrix)
        assertThat(invalidateCount).isEqualTo(1)

        // Re-transforming with unchanged correction (e.g. view resize) does not re-invalidate.
        mPreviewTransform.transformView(Size(800, 400), LayoutDirection.LTR, textureView)
        assertThat(invalidateCount).isEqualTo(1)

        // 180-degree flip updates correction matrix and invalidates TextureView.
        mPreviewTransform.setTransformationInfo(
            SurfaceRequest.TransformationInfo.of(
                CROP_RECT,
                /* rotationDegrees= */ 180,
                Surface.ROTATION_270,
                /* hasCameraTransform= */ true,
                /* sensorToBufferTransform= */ Matrix(),
                /* mirroring= */ false,
            ),
            SURFACE_SIZE,
            BACK_CAMERA,
        )
        mPreviewTransform.transformView(PREVIEW_VIEW_SIZE, LayoutDirection.LTR, textureView)
        assertThat(textureView.getTransform(null))
            .isEqualTo(mPreviewTransform.textureViewCorrectionMatrix)
        assertThat(invalidateCount).isEqualTo(2)
    }

    @Test
    fun overrideWithDisplayRotation_beforeSetTransformationInfo_noOps() {
        val cameraInfo = FakeCameraInfoInternal(90, CameraSelector.LENS_FACING_BACK)
        mPreviewTransform.overrideWithDisplayRotation(cameraInfo, Surface.ROTATION_90)
        assertThat(mPreviewTransform.surfaceViewContentRotationDegrees).isEqualTo(0)
        assertThat(mPreviewTransform.getSensorToViewTransform(PREVIEW_VIEW_SIZE, 0)).isNull()
    }

    @Test
    fun overrideWithDisplayRotation_withoutCameraTransform_mapsSensorUprightAcrossAllRotations() {
        val sensorSize = Size(640, 480)
        val sensorRectF = RectF(0f, 0f, sensorSize.width.toFloat(), sensorSize.height.toFloat())
        val sensorCorners =
            floatArrayOf(
                0f,
                0f,
                sensorSize.width.toFloat(),
                0f,
                sensorSize.width.toFloat(),
                sensorSize.height.toFloat(),
                0f,
                sensorSize.height.toFloat(),
            )
        val rotations =
            listOf(
                Surface.ROTATION_0,
                Surface.ROTATION_90,
                Surface.ROTATION_180,
                Surface.ROTATION_270,
            )

        for (sensorOrientation in listOf(0, 90, 180, 270)) {
            for (lensFacing in
                listOf(CameraSelector.LENS_FACING_BACK, CameraSelector.LENS_FACING_FRONT)) {
                val cameraInfo = FakeCameraInfoInternal(sensorOrientation, lensFacing)
                val useFrontCameraRotation = lensFacing != CameraSelector.LENS_FACING_BACK
                for (mirroring in listOf(false, true)) {
                    for (bindRotation in rotations) {
                        val bakedRotation = cameraInfo.getSensorRotationDegrees(bindRotation)
                        val bufferSize = rotateSize(sensorSize, bakedRotation)
                        val bufferRect = Rect(0, 0, bufferSize.width, bufferSize.height)
                        val sensorToBuffer =
                            getRectToRect(
                                sensorRectF,
                                RectF(bufferRect),
                                bakedRotation,
                                mirroring,
                            )

                        for (displayRotation in rotations) {
                            val totalSensorRotation =
                                cameraInfo.getSensorRotationDegrees(displayRotation)
                            val viewSize = rotateSize(sensorSize, totalSensorRotation)
                            val viewRectF =
                                RectF(0f, 0f, viewSize.width.toFloat(), viewSize.height.toFloat())

                            mPreviewTransform.setTransformationInfo(
                                SurfaceRequest.TransformationInfo.of(
                                    bufferRect,
                                    /* rotationDegrees= */ 0,
                                    ROTATION_NOT_SPECIFIED,
                                    /* hasCameraTransform= */ false,
                                    sensorToBuffer,
                                    /* mirroring= */ false,
                                ),
                                bufferSize,
                                useFrontCameraRotation,
                            )
                            mPreviewTransform.overrideWithDisplayRotation(
                                cameraInfo,
                                displayRotation,
                            )

                            val actualPoints = sensorCorners.copyOf()
                            checkNotNull(
                                    mPreviewTransform.getSensorToViewTransform(
                                        viewSize,
                                        LayoutDirection.LTR,
                                    )
                                )
                                .mapPoints(actualPoints)

                            val expectedPoints = sensorCorners.copyOf()
                            getRectToRect(sensorRectF, viewRectF, totalSensorRotation, mirroring)
                                .mapPoints(expectedPoints)

                            for (i in actualPoints.indices) {
                                assertThat(actualPoints[i])
                                    .isWithin(FLOAT_ERROR)
                                    .of(expectedPoints[i])
                            }
                        }
                    }
                }
            }
        }
    }

    @Test
    fun getSensorCameraInfo_unwrapsVirtualCameraToImplementation() {
        val implementation = FakeCameraInfoInternal(90, CameraSelector.LENS_FACING_BACK)
        // Mimics VirtualCameraInfo, which subtracts the rotation it has already applied.
        val virtualCameraInfo =
            object : ForwardingCameraInfo(implementation) {
                override fun getSensorRotationDegrees(relativeRotation: Int): Int =
                    within360(super.getSensorRotationDegrees(relativeRotation) - 90)
            }

        assertThat(PreviewTransformation.getSensorCameraInfo(virtualCameraInfo))
            .isSameInstanceAs(implementation)
    }

    @Test
    fun getSensorCameraInfo_unwrapsVirtualCameraToSelectedPhysicalCamera() {
        val physicalCameraId = "2"
        val physicalSelector =
            CameraSelector.Builder()
                .requireLensFacing(CameraSelector.LENS_FACING_BACK)
                .setPhysicalCameraId(physicalCameraId)
                .build()
        val physicalCameraInfo =
            object :
                ForwardingCameraInfo(
                    FakeCameraInfoInternal(physicalCameraId, 270, CameraSelector.LENS_FACING_BACK)
                ) {
                override fun getCameraSelector(): CameraSelector = physicalSelector
            }
        val logicalCameraInfo =
            object :
                ForwardingCameraInfo(FakeCameraInfoInternal(90, CameraSelector.LENS_FACING_BACK)) {
                override fun getPhysicalCameraInfos(): Set<CameraInfo> = setOf(physicalCameraInfo)

                override fun getImplementation(): CameraInfoInternal = this
            }
        val adapterCameraInfo =
            AdapterCameraInfo(logicalCameraInfo, physicalCameraId, CameraConfigs.defaultConfig())
        val virtualCameraInfo = object : ForwardingCameraInfo(adapterCameraInfo) {}

        assertThat(PreviewTransformation.getSensorCameraInfo(adapterCameraInfo))
            .isSameInstanceAs(physicalCameraInfo)
        assertThat(PreviewTransformation.getSensorCameraInfo(virtualCameraInfo))
            .isSameInstanceAs(physicalCameraInfo)
    }

    @Test
    fun overrideWithDisplayRotation_withoutCameraTransform_ignoresVirtualCameraRotation() {
        val implementation = FakeCameraInfoInternal(90, CameraSelector.LENS_FACING_BACK)
        val virtualCameraRotation = 90
        val virtualCameraInfo =
            object : ForwardingCameraInfo(implementation) {
                override fun getSensorRotationDegrees(relativeRotation: Int): Int =
                    within360(
                        super.getSensorRotationDegrees(relativeRotation) - virtualCameraRotation
                    )
            }
        // The virtual camera applied 90 degrees to the buffer.
        val sensorToBuffer =
            getRectToRect(RectF(0f, 0f, 60f, 40f), RectF(0f, 0f, 40f, 60f), virtualCameraRotation)
        mPreviewTransform.setTransformationInfo(
            SurfaceRequest.TransformationInfo.of(
                Rect(0, 0, 40, 60),
                /* rotationDegrees= */ 0,
                ROTATION_NOT_SPECIFIED,
                /* hasCameraTransform= */ false,
                sensorToBuffer,
                /* mirroring= */ false,
            ),
            Size(40, 60),
            BACK_CAMERA,
        )

        mPreviewTransform.overrideWithDisplayRotation(virtualCameraInfo, Surface.ROTATION_90)

        // 90 degrees sensor at ROTATION_90 needs 0 degrees in total, so the 90 degrees applied by
        // the virtual camera remain to be reverted.
        assertThat(mPreviewTransform.surfaceViewContentRotationDegrees).isEqualTo(270)
    }

    @Test
    @Config(minSdk = android.os.Build.VERSION_CODES.O)
    fun createTransformedBitmap_preservesDisplayP3ColorSpace() {
        mPreviewTransform.setTransformationInfo(
            SurfaceRequest.TransformationInfo.of(
                CROP_RECT_0,
                /* rotationDegrees= */ 0,
                Surface.ROTATION_0,
                /* hasCameraTransform= */ true,
                Matrix(),
                /* mirroring= */ false,
            ),
            SURFACE_SIZE,
            BACK_CAMERA,
        )
        val displayP3 =
            android.graphics.ColorSpace.get(android.graphics.ColorSpace.Named.DISPLAY_P3)
        val original =
            android.graphics.Bitmap.createBitmap(
                SURFACE_SIZE.width,
                SURFACE_SIZE.height,
                android.graphics.Bitmap.Config.ARGB_8888,
                /* hasAlpha= */ true,
                displayP3,
            )
        var transformed: android.graphics.Bitmap? = null
        try {
            transformed =
                mPreviewTransform.createTransformedBitmap(
                    original,
                    PREVIEW_VIEW_SIZE,
                    LayoutDirection.LTR,
                )
            assertThat(transformed.colorSpace).isEqualTo(displayP3)
        } finally {
            transformed?.recycle()
            original.recycle()
        }
    }
}
