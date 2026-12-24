/*
 * Copyright 2022 The Android Open Source Project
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

package androidx.camera.core.processing;

import static android.opengl.GLES11Ext.GL_TEXTURE_EXTERNAL_OES;

import static androidx.camera.core.ImageProcessingUtil.copyByteBufferToBitmap;
import static androidx.camera.core.processing.util.GLUtils.EMPTY_ATTRIBS;
import static androidx.camera.core.processing.util.GLUtils.NO_OUTPUT_SURFACE;
import static androidx.camera.core.processing.util.GLUtils.PIXEL_STRIDE;
import static androidx.camera.core.processing.util.GLUtils.checkEglErrorOrLog;
import static androidx.camera.core.processing.util.GLUtils.checkEglErrorOrThrow;
import static androidx.camera.core.processing.util.GLUtils.checkGlErrorOrThrow;
import static androidx.camera.core.processing.util.GLUtils.checkGlThreadOrThrow;
import static androidx.camera.core.processing.util.GLUtils.checkInitializedOrThrow;
import static androidx.camera.core.processing.util.GLUtils.chooseSurfaceAttrib;
import static androidx.camera.core.processing.util.GLUtils.create4x4IdentityMatrix;
import static androidx.camera.core.processing.util.GLUtils.createPBufferSurface;
import static androidx.camera.core.processing.util.GLUtils.createPrograms;
import static androidx.camera.core.processing.util.GLUtils.createTexture;
import static androidx.camera.core.processing.util.GLUtils.createWindowSurface;
import static androidx.camera.core.processing.util.GLUtils.deleteFbo;
import static androidx.camera.core.processing.util.GLUtils.deleteTexture;
import static androidx.camera.core.processing.util.GLUtils.generateFbo;
import static androidx.camera.core.processing.util.GLUtils.generateTexture;
import static androidx.camera.core.processing.util.GLUtils.getGlVersionNumber;
import static androidx.camera.core.processing.util.GLUtils.getSurfaceSize;
import static androidx.core.util.Preconditions.checkArgument;

import static java.util.Objects.requireNonNull;

import android.graphics.Bitmap;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLExt;
import android.opengl.EGLSurface;
import android.opengl.GLES20;
import android.opengl.Matrix;
import android.util.Log;
import android.util.Size;
import android.view.Surface;

import androidx.annotation.VisibleForTesting;
import androidx.annotation.WorkerThread;
import androidx.camera.core.ColorSpace;
import androidx.camera.core.DynamicRange;
import androidx.camera.core.Logger;
import androidx.camera.core.SurfaceOutput;
import androidx.camera.core.internal.utils.ImageUtil;
import androidx.camera.core.processing.util.GLUtils.InputFormat;
import androidx.camera.core.processing.util.GLUtils.Program2D;
import androidx.camera.core.processing.util.GLUtils.SamplerShaderProgram;
import androidx.camera.core.processing.util.GlSurfaceLimits;
import androidx.camera.core.processing.util.GraphicDeviceInfo;
import androidx.camera.core.processing.util.OutputSurface;
import androidx.core.util.Pair;
import androidx.core.util.Preconditions;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.nio.ByteBuffer;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import javax.microedition.khronos.egl.EGL10;

/**
 * OpenGLRenderer renders texture image to the output surface.
 *
 * <p>OpenGLRenderer's methods must run on the same thread, so called GL thread. The GL thread is
 * locked as the thread running the {@link #init(DynamicRange, Map)} method, otherwise an
 * {@link IllegalStateException} will be thrown when other methods are called.
 */
@WorkerThread
public class OpenGlRenderer {

    private static final String TAG = "OpenGlRenderer";

    // Target byte budget (~2 MiB) for the intermediate FBO and glReadPixels strip buffer during
    // snapshot(). Banding avoids holding a full-resolution direct ByteBuffer alongside the FBO
    // texture during readback and alongside the destination Bitmap during copy (e.g. ~85-98 MiB
    // peak at 12.8 MP vs. ~52 MiB with banding).
    private static final int TARGET_SNAPSHOT_BAND_BYTES = 2 * 1024 * 1024;

    protected final AtomicBoolean mInitialized = new AtomicBoolean(false);
    protected final Map<Surface, OutputSurface> mOutputSurfaceMap = new HashMap<>();
    /**
     * Output surfaces that are encoder input surfaces. No EGL colorspace attributes are applied
     * to them, because the attributes would override the color range configured on the encoder.
     * See androidx.media3.common.util.GlUtil.
     */
    protected final Set<Surface> mEncoderInputSurfaces = new HashSet<>();
    protected final Map<Surface, ColorSpace> mOutputSurfaceColorSpaces = new HashMap<>();
    protected @Nullable Thread mGlThread;
    protected @NonNull EGLDisplay mEglDisplay = EGL14.EGL_NO_DISPLAY;
    protected @NonNull EGLContext mEglContext = EGL14.EGL_NO_CONTEXT;
    protected @NonNull DynamicRange mDynamicRange = DynamicRange.SDR;
    protected int @NonNull [] mSurfaceAttrib = EMPTY_ATTRIBS;
    protected @NonNull String mEglExtensions = "";
    protected @Nullable EGLConfig mEglConfig;
    protected @NonNull EGLSurface mTempSurface = EGL14.EGL_NO_SURFACE;
    protected @Nullable Surface mCurrentSurface;
    protected @NonNull Map<InputFormat, Program2D> mProgramHandles = Collections.emptyMap();
    protected @Nullable Program2D mCurrentProgram = null;
    protected @NonNull InputFormat mCurrentInputformat = InputFormat.UNKNOWN;
    // Whether the input texture is full range. Only used by the default HDR YUV shader. Defaults
    // to limited range because it's the common range of 10-bit HDR video (BT.2100), and it's the
    // range the HDR YUV shader always assumed before the range was read from the input data
    // space. It's also kept when the data space is unavailable (below API 33) or doesn't specify
    // the range.
    protected boolean mIsInputFullRange = false;

    private int mExternalTextureId = -1;

    /**
     * Initializes the OpenGLRenderer
     *
     * <p>This is equivalent to calling {@link #init(DynamicRange, Map)} without providing any
     * shader overrides. Default shaders will be used for the dynamic range specified.
     */
    public @NonNull GraphicDeviceInfo init(@NonNull DynamicRange dynamicRange) {
        return init(dynamicRange, Collections.emptyMap(), /* hasAdvancedStyling */ false);
    }

    /**
     * Initializes the OpenGLRenderer
     *
     * <p>Initialization must be done before calling other methods, otherwise an
     * {@link IllegalStateException} will be thrown. Following methods must run on the same
     * thread as this method, so called GL thread, otherwise an {@link IllegalStateException}
     * will be thrown.
     *
     * @param dynamicRange    the dynamic range used to select default shaders.
     * @param shaderOverrides specific shader overrides for fragment shaders
     *                        per {@link InputFormat}.
     * @return Info about the initialized graphics device.
     * @throws IllegalStateException    if the renderer is already initialized or failed to be
     *                                  initialized.
     * @throws IllegalArgumentException if the ShaderProvider fails to create shader or provides
     *                                  invalid shader string.
     */
    public @NonNull GraphicDeviceInfo init(@NonNull DynamicRange dynamicRange,
            @NonNull Map<InputFormat, ShaderProvider> shaderOverrides) {
        return init(dynamicRange, shaderOverrides, /* hasAdvancedStyling */ false);
    }

    /**
     * Initializes the OpenGLRenderer with composition enabled
     *
     * <p>Initialization must be done before calling other methods, otherwise an
     * {@link IllegalStateException} will be thrown. Following methods must run on the same
     * thread as this method, so called GL thread, otherwise an {@link IllegalStateException}
     * will be thrown.
     *
     * @param dynamicRange    the dynamic range used to select default shaders.
     * @param shaderOverrides specific shader overrides for fragment shaders
     *                        per {@link InputFormat}.
     * @param hasAdvancedStyling to determine if advanced styling is enabled or not.
     * @return Info about the initialized graphics device.
     * @throws IllegalStateException    if the renderer is already initialized or failed to be
     *                                  initialized.
     * @throws IllegalArgumentException if the ShaderProvider fails to create shader or provides
     *                                  invalid shader string.
     */
    public @NonNull GraphicDeviceInfo init(@NonNull DynamicRange dynamicRange,
            @NonNull Map<InputFormat, ShaderProvider> shaderOverrides,
            boolean hasAdvancedStyling) {
        checkInitializedOrThrow(mInitialized, false);
        GraphicDeviceInfo.Builder infoBuilder = GraphicDeviceInfo.builder();
        try {
            if (dynamicRange.is10BitHdr()) {
                Pair<String, String> extensions = getExtensionsBeforeInitialized(dynamicRange);
                String glExtensions = Preconditions.checkNotNull(extensions.first);
                String eglExtensions = Preconditions.checkNotNull(extensions.second);
                if (!glExtensions.contains("GL_EXT_YUV_target")) {
                    Logger.w(TAG, "Device does not support GL_EXT_YUV_target. Fallback to SDR.");
                    dynamicRange = DynamicRange.SDR;
                }
                mEglExtensions = eglExtensions;
                mSurfaceAttrib = chooseSurfaceAttrib(eglExtensions, dynamicRange);
                infoBuilder.setGlExtensions(glExtensions);
                infoBuilder.setEglExtensions(eglExtensions);
            }
            mDynamicRange = dynamicRange;
            createEglContext(dynamicRange, infoBuilder);
            createTempSurface();
            makeCurrent(mTempSurface);
            GlSurfaceLimits.cacheMaxSurfaceDimensionFromCurrentContext();
            if (mEglExtensions.isEmpty()) {
                String eglExtensions = EGL14.eglQueryString(mEglDisplay, EGL14.EGL_EXTENSIONS);
                mEglExtensions = eglExtensions != null ? eglExtensions : "";
            }
            infoBuilder.setGlVersion(getGlVersionNumber());
            mProgramHandles = createPrograms(dynamicRange, shaderOverrides, hasAdvancedStyling);
            mExternalTextureId = createTexture();
            useAndConfigureProgramWithTexture(mExternalTextureId);
        } catch (IllegalStateException | IllegalArgumentException e) {
            releaseInternal();
            throw e;
        }
        mGlThread = Thread.currentThread();
        mInitialized.set(true);
        return infoBuilder.build();
    }

    /**
     * Releases the OpenGLRenderer
     *
     * @throws IllegalStateException if the caller doesn't run on the GL thread.
     */
    public void release() {
        if (!mInitialized.getAndSet(false)) {
            return;
        }
        checkGlThreadOrThrow(mGlThread);
        releaseInternal();
    }

    /**
     * Register the output surface.
     *
     * @throws IllegalStateException if the renderer is not initialized or the caller doesn't run
     *                               on the GL thread.
     */
    public void registerOutputSurface(@NonNull Surface surface) {
        registerOutputSurface(surface, /*isEncoderInputSurface=*/false, ColorSpace.UNSPECIFIED);
    }

    /**
     * Register the output surface.
     *
     * <p>Registering a surface that is already registered is a no-op and doesn't change
     * {@code isEncoderInputSurface}.
     *
     * @param surface the output surface.
     * @param isEncoderInputSurface whether the surface is the input surface of a video encoder.
     *                              If true, no EGL colorspace attribute is set on the surface, so
     *                              the color aspects configured on the encoder take effect.
     * @throws IllegalStateException if the renderer is not initialized or the caller doesn't run
     *                               on the GL thread.
     */
    public void registerOutputSurface(@NonNull Surface surface, boolean isEncoderInputSurface) {
        registerOutputSurface(surface, isEncoderInputSurface, ColorSpace.UNSPECIFIED);
    }

    /**
     * Register the output surface with an expected {@link ColorSpace}.
     *
     * @throws IllegalStateException if the renderer is not initialized or the caller doesn't run
     *                               on the GL thread.
     */
    public void registerOutputSurface(@NonNull Surface surface, @NonNull ColorSpace colorSpace) {
        registerOutputSurface(surface, /*isEncoderInputSurface=*/false, colorSpace);
    }

    /**
     * Register the output surface with encoder input and {@link ColorSpace} configuration.
     *
     * <p>Registering a surface that is already registered does not change
     * {@code isEncoderInputSurface}, but recreates the EGL surface if {@code colorSpace} changes.
     *
     * @param surface the output surface.
     * @param isEncoderInputSurface whether the surface is the input surface of a video encoder.
     *                              If true, no EGL colorspace attribute is set on the surface, so
     *                              the color aspects configured on the encoder take effect.
     * @param colorSpace the expected {@link ColorSpace} for the output surface.
     * @throws IllegalStateException if the renderer is not initialized or the caller doesn't run
     *                               on the GL thread.
     */
    public void registerOutputSurface(@NonNull Surface surface, boolean isEncoderInputSurface,
            @NonNull ColorSpace colorSpace) {
        checkInitializedOrThrow(mInitialized, true);
        checkGlThreadOrThrow(mGlThread);

        ColorSpace previousColorSpace = mOutputSurfaceColorSpaces.put(surface, colorSpace);
        if (!mOutputSurfaceMap.containsKey(surface)) {
            mOutputSurfaceMap.put(surface, NO_OUTPUT_SURFACE);
            if (isEncoderInputSurface) {
                mEncoderInputSurfaces.add(surface);
            }
        } else if (!colorSpace.equals(previousColorSpace)) {
            removeOutputSurfaceInternal(surface, /* unregister= */ false);
        }
    }

    /**
     * Unregister the output surface.
     *
     * @throws IllegalStateException if the renderer is not initialized or the caller doesn't run
     *                               on the GL thread.
     */
    public void unregisterOutputSurface(@NonNull Surface surface) {
        checkInitializedOrThrow(mInitialized, true);
        checkGlThreadOrThrow(mGlThread);

        removeOutputSurfaceInternal(surface, true);
    }

    /**
     * Gets the texture name.
     *
     * @return the texture name
     * @throws IllegalStateException if the renderer is not initialized or the caller doesn't run
     *                               on the GL thread.
     */
    public int getTextureName() {
        checkInitializedOrThrow(mInitialized, true);
        checkGlThreadOrThrow(mGlThread);

        return mExternalTextureId;
    }

    /**
     * Sets the input format.
     *
     * <p>This will ensure the correct sampler is used for the input.
     *
     * @param inputFormat The input format for the input texture.
     * @throws IllegalStateException if the renderer is not initialized or the caller doesn't run
     *                               on the GL thread.
     */
    public void setInputFormat(@NonNull InputFormat inputFormat) {
        checkInitializedOrThrow(mInitialized, true);
        checkGlThreadOrThrow(mGlThread);

        if (mCurrentInputformat != inputFormat) {
            mCurrentInputformat = inputFormat;
            useAndConfigureProgramWithTexture(mExternalTextureId);
        }
    }

    /**
     * Sets whether the input texture is full range or limited range.
     *
     * <p>This is used by the default HDR YUV shader to select the YUV to RGB conversion. It has
     * no effect on other shaders. The default is limited range.
     *
     * @param isFullRange {@code true} if the input is full range, {@code false} if it is limited
     *                    range or unknown.
     * @throws IllegalStateException if the renderer is not initialized or the caller doesn't run
     *                               on the GL thread.
     */
    public void setInputFullRange(boolean isFullRange) {
        checkInitializedOrThrow(mInitialized, true);
        checkGlThreadOrThrow(mGlThread);

        if (mIsInputFullRange != isFullRange) {
            Logger.d(TAG, "Input color range changed to " + (isFullRange ? "full" : "limited"));
            mIsInputFullRange = isFullRange;
            updateInputFullRangeOfCurrentProgram();
        }
    }

    private void updateInputFullRangeOfCurrentProgram() {
        if (mCurrentProgram instanceof SamplerShaderProgram) {
            ((SamplerShaderProgram) mCurrentProgram).updateInputFullRange(mIsInputFullRange);
        }
    }

    private void activateExternalTexture(int externalTextureId) {
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        checkGlErrorOrThrow("glActiveTexture");

        GLES20.glBindTexture(GL_TEXTURE_EXTERNAL_OES, externalTextureId);
        checkGlErrorOrThrow("glBindTexture");
    }

    /**
     * Renders the texture image to the output surface.
     *
     * @throws IllegalStateException if the renderer is not initialized, the caller doesn't run
     *                               on the GL thread or the surface is not registered by
     *                               {@link #registerOutputSurface(Surface)}.
     */
    public void render(long timestampNs, float @NonNull [] textureTransform,
            @NonNull Surface surface) {
        checkInitializedOrThrow(mInitialized, true);
        checkGlThreadOrThrow(mGlThread);

        OutputSurface outputSurface = getOutSurfaceOrThrow(surface);

        // Workaround situations that out surface is failed to create or needs to be recreated.
        if (outputSurface == NO_OUTPUT_SURFACE) {
            outputSurface = createOutputSurfaceInternal(surface);
            if (outputSurface == null) {
                return;
            }

            mOutputSurfaceMap.put(surface, outputSurface);
        }

        // Set output surface.
        if (surface != mCurrentSurface) {
            makeCurrent(outputSurface.getEglSurface());
            mCurrentSurface = surface;
            GLES20.glViewport(0, 0, outputSurface.getWidth(), outputSurface.getHeight());
            GLES20.glScissor(0, 0, outputSurface.getWidth(), outputSurface.getHeight());
        }

        // TODO(b/245855601): Upload the matrix to GPU when textureTransform is changed.
        Program2D program = Preconditions.checkNotNull(mCurrentProgram);
        if (program instanceof SamplerShaderProgram) {
            // Copy the texture transformation matrix over.
            ((SamplerShaderProgram) program).updateTextureMatrix(textureTransform);
        }

        // Draw the rect.
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, /*firstVertex=*/0, /*vertexCount=*/4);
        checkGlErrorOrThrow("glDrawArrays");

        // Set timestamp
        EGLExt.eglPresentationTimeANDROID(mEglDisplay, outputSurface.getEglSurface(), timestampNs);

        // Swap buffer
        if (!EGL14.eglSwapBuffers(mEglDisplay, outputSurface.getEglSurface())) {
            Logger.w(TAG, "Failed to swap buffers with EGL error: 0x" + Integer.toHexString(
                    EGL14.eglGetError()));
            removeOutputSurfaceInternal(surface, false);
        }
    }

    /**
     * Takes a snapshot of the current external texture and returns a Bitmap.
     *
     * @param size             the size of the output {@link Bitmap}.
     * @param textureTransform the transformation matrix.
     *                         See: {@link SurfaceOutput#updateTransformMatrix(float[], float[])}
     */
    public @NonNull Bitmap snapshot(@NonNull Size size, float @NonNull [] textureTransform) {
        return snapshot(size, textureTransform, ColorSpace.UNSPECIFIED);
    }

    /**
     * Takes a snapshot of the current external texture and returns a {@link Bitmap} tagged with
     * {@code colorSpace} when supported.
     *
     * @param size             the size of the output {@link Bitmap}.
     * @param textureTransform the transformation matrix.
     *                         See: {@link SurfaceOutput#updateTransformMatrix(float[], float[])}
     * @param colorSpace       the {@link ColorSpace} to tag on the returned {@link Bitmap}.
     */
    public @NonNull Bitmap snapshot(@NonNull Size size, float @NonNull [] textureTransform,
            @NonNull ColorSpace colorSpace) {
        checkInitializedOrThrow(mInitialized, true);
        checkGlThreadOrThrow(mGlThread);
        int width = size.getWidth();
        int height = size.getHeight();
        checkArgument(width > 0 && height > 0, "Snapshot size must be positive.");
        long rowBytesLong = (long) width * PIXEL_STRIDE;
        checkArgument(rowBytesLong <= Integer.MAX_VALUE, "Snapshot row size overflow.");
        int maxBandHeight = (int) Math.max(1L,
                Math.min(height, TARGET_SNAPSHOT_BAND_BYTES / rowBytesLong));
        return snapshot(size, textureTransform, colorSpace, maxBandHeight);
    }

    /**
     * Takes a snapshot of the current external texture in horizontal bands of at most
     * {@code maxBandHeight} rows to bound intermediate FBO and readback buffer memory.
     */
    @VisibleForTesting
    @NonNull Bitmap snapshot(@NonNull Size size, float @NonNull [] textureTransform,
            @NonNull ColorSpace colorSpace, int maxBandHeight) {
        checkInitializedOrThrow(mInitialized, true);
        checkGlThreadOrThrow(mGlThread);
        int width = size.getWidth();
        int height = size.getHeight();
        checkArgument(width > 0 && height > 0, "Snapshot size must be positive.");
        checkArgument(maxBandHeight > 0, "maxBandHeight must be positive.");
        checkArgument(textureTransform.length >= 16,
                "textureTransform must have at least 16 elements.");

        int bandHeight = Math.min(height, maxBandHeight);
        long rowBytesLong = (long) width * PIXEL_STRIDE;
        long stripBytesLong = rowBytesLong * bandHeight;
        checkArgument(stripBytesLong <= Integer.MAX_VALUE, "Snapshot strip buffer size overflow.");
        int rowBytes = (int) rowBytesLong;
        Program2D program = Preconditions.checkNotNull(mCurrentProgram);

        Bitmap bitmap = ImageUtil.createArgb8888BitmapWithColorSpace(width, height, colorSpace);
        int texture = -1;
        int fbo = -1;
        try {
            ByteBuffer stripBuffer = ByteBuffer.allocateDirect((int) stripBytesLong);

            // Create and initialize intermediate band texture.
            texture = generateTexture();
            GLES20.glActiveTexture(GLES20.GL_TEXTURE1);
            checkGlErrorOrThrow("glActiveTexture");
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture);
            checkGlErrorOrThrow("glBindTexture");
            GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGB, width, bandHeight, 0,
                    GLES20.GL_RGB, GLES20.GL_UNSIGNED_BYTE, null);
            checkGlErrorOrThrow("glTexImage2D");
            GLES20.glTexParameteri(
                    GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(
                    GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);

            // Create and bind band FBO.
            fbo = generateFbo();
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fbo);
            checkGlErrorOrThrow("glBindFramebuffer");
            GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0,
                    GLES20.GL_TEXTURE_2D, texture, 0);
            checkGlErrorOrThrow("glFramebufferTexture2D");

            // Bind external texture (camera output).
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
            checkGlErrorOrThrow("glActiveTexture");
            GLES20.glBindTexture(GL_TEXTURE_EXTERNAL_OES, mExternalTextureId);
            checkGlErrorOrThrow("glBindTexture");

            mCurrentSurface = null;
            GLES20.glViewport(0, 0, width, bandHeight);
            GLES20.glScissor(0, 0, width, bandHeight);

            SamplerShaderProgram samplerProgram =
                    program instanceof SamplerShaderProgram ? (SamplerShaderProgram) program : null;
            float[] bandSliceMatrix = null;
            float[] bandTexTransform = null;
            if (samplerProgram != null) {
                if (bandHeight < height) {
                    bandSliceMatrix = create4x4IdentityMatrix();
                    bandSliceMatrix[5] = (float) bandHeight / height;
                    bandTexTransform = new float[16];
                } else {
                    samplerProgram.updateTextureMatrix(textureTransform);
                }
            }

            for (int y = 0; y < height; y += bandHeight) {
                int rows = Math.min(bandHeight, height - y);
                if (bandSliceMatrix != null) {
                    // Slice band rows [y, y + bandHeight) in normalized full-frame texture
                    // coordinates before applying textureTransform so vertices remain in [-1, 1]
                    // and the viewport stays at full bandHeight (avoiding off-screen vertex
                    // clipping and 1-row viewport driver bugs on remainder bands).
                    bandSliceMatrix[13] = (float) y / height;
                    Matrix.multiplyMM(
                            bandTexTransform, 0, textureTransform, 0, bandSliceMatrix, 0);
                    samplerProgram.updateTextureMatrix(bandTexTransform);
                }

                GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, /*firstVertex=*/0, /*vertexCount=*/4);
                checkGlErrorOrThrow("glDrawArrays");

                // Work around a PowerVR DDK 1.15 glReadPixels detwiddling bug where reading a
                // single row (height == 1) from a multi-row FBO texture corrupts pixels across
                // the row. Reading 2 rows when bandHeight >= 2 avoids the buggy 1-row path while
                // copyByteBufferToBitmap still copies only the requested `rows`.
                int readRows = Math.min(bandHeight, Math.max(rows, 2));
                stripBuffer.rewind();
                GLES20.glReadPixels(0, 0, width, readRows, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE,
                        stripBuffer);
                checkGlErrorOrThrow("glReadPixels");

                copyByteBufferToBitmap(bitmap, stripBuffer, rowBytes, y, rows);
            }
            return bitmap;
        } catch (RuntimeException | Error e) {
            bitmap.recycle();
            throw e;
        } finally {
            if (fbo != -1) {
                try {
                    GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0);
                    deleteFbo(fbo);
                } catch (RuntimeException e) {
                    Logger.w(TAG, "Failed to delete snapshot FBO", e);
                }
            }
            if (texture != -1) {
                try {
                    deleteTexture(texture);
                } catch (RuntimeException e) {
                    Logger.w(TAG, "Failed to delete snapshot texture", e);
                }
            }
            if (texture != -1 || fbo != -1) {
                try {
                    activateExternalTexture(mExternalTextureId);
                } catch (RuntimeException e) {
                    Logger.w(TAG, "Failed to reactivate external texture after snapshot", e);
                }
            }
        }
    }

    // Returns a pair of GL extension (first) and EGL extension (second) strings.
    private @NonNull Pair<String, String> getExtensionsBeforeInitialized(
            @NonNull DynamicRange dynamicRangeToInitialize) {
        checkInitializedOrThrow(mInitialized, false);
        try {
            createEglContext(dynamicRangeToInitialize, /*infoBuilder=*/null);
            createTempSurface();
            makeCurrent(mTempSurface);
            // eglMakeCurrent() has to be called before checking GL_EXTENSIONS.
            String glExtensions = GLES20.glGetString(GLES20.GL_EXTENSIONS);
            String eglExtensions = EGL14.eglQueryString(mEglDisplay, EGL14.EGL_EXTENSIONS);
            return new Pair<>(glExtensions != null ? glExtensions : "", eglExtensions != null
                    ? eglExtensions : "");
        } catch (IllegalStateException e) {
            Logger.w(TAG, "Failed to get GL or EGL extensions: " + e.getMessage(), e);
            return new Pair<>("", "");
        } finally {
            releaseInternal();
        }
    }

    private void createEglContext(@NonNull DynamicRange dynamicRange,
            GraphicDeviceInfo.@Nullable Builder infoBuilder) {
        mEglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
        if (Objects.equals(mEglDisplay, EGL14.EGL_NO_DISPLAY)) {
            throw new IllegalStateException("Unable to get EGL14 display");
        }
        int[] version = new int[2];
        if (!EGL14.eglInitialize(mEglDisplay, version, 0, version, 1)) {
            mEglDisplay = EGL14.EGL_NO_DISPLAY;
            throw new IllegalStateException("Unable to initialize EGL14");
        }

        if (infoBuilder != null) {
            infoBuilder.setEglVersion(version[0] + "." + version[1]);
        }

        int rgbBits = dynamicRange.is10BitHdr() ? 10 : 8;
        int alphaBits = dynamicRange.is10BitHdr() ? 2 : 8;
        int renderType = dynamicRange.is10BitHdr() ? EGLExt.EGL_OPENGL_ES3_BIT_KHR
                : EGL14.EGL_OPENGL_ES2_BIT;
        // TODO(b/319277249): It will crash on older Samsung devices for HDR video 10-bit
        //  because EGLExt.EGL_RECORDABLE_ANDROID is only supported from OneUI 6.1. We need to
        //  check by GPU Driver version when new OS is release.
        int recordableAndroid = dynamicRange.is10BitHdr() ? EGL10.EGL_DONT_CARE : EGL14.EGL_TRUE;
        int[] attribToChooseConfig = {
                EGL14.EGL_RED_SIZE, rgbBits,
                EGL14.EGL_GREEN_SIZE, rgbBits,
                EGL14.EGL_BLUE_SIZE, rgbBits,
                EGL14.EGL_ALPHA_SIZE, alphaBits,
                EGL14.EGL_DEPTH_SIZE, 0,
                EGL14.EGL_STENCIL_SIZE, 0,
                EGL14.EGL_RENDERABLE_TYPE, renderType,
                EGLExt.EGL_RECORDABLE_ANDROID, recordableAndroid,
                EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT | EGL14.EGL_PBUFFER_BIT,
                EGL14.EGL_NONE
        };
        EGLConfig[] configs = new EGLConfig[1];
        int[] numConfigs = new int[1];
        if (!EGL14.eglChooseConfig(mEglDisplay, attribToChooseConfig, 0, configs, 0, configs.length,
                numConfigs, 0)) {
            throw new IllegalStateException("Unable to find a suitable EGLConfig");
        }
        EGLConfig config = configs[0];
        int[] attribToCreateContext = {
                EGL14.EGL_CONTEXT_CLIENT_VERSION, dynamicRange.is10BitHdr() ? 3 : 2,
                EGL14.EGL_NONE
        };
        EGLContext context = EGL14.eglCreateContext(mEglDisplay, config, EGL14.EGL_NO_CONTEXT,
                attribToCreateContext, 0);
        checkEglErrorOrThrow("eglCreateContext");
        mEglConfig = config;
        mEglContext = context;

        // Confirm with query.
        int[] values = new int[1];
        EGL14.eglQueryContext(mEglDisplay, mEglContext, EGL14.EGL_CONTEXT_CLIENT_VERSION, values,
                0);
        Log.d(TAG, "EGLContext created, client version " + values[0]);
    }

    private void createTempSurface() {
        mTempSurface = createPBufferSurface(mEglDisplay, requireNonNull(mEglConfig), /*width=*/1,
                /*height=*/1);
    }

    protected void makeCurrent(@NonNull EGLSurface eglSurface) {
        Preconditions.checkNotNull(mEglDisplay);
        Preconditions.checkNotNull(mEglContext);
        if (!EGL14.eglMakeCurrent(mEglDisplay, eglSurface, eglSurface, mEglContext)) {
            throw new IllegalStateException("eglMakeCurrent failed");
        }
    }

    protected void useAndConfigureProgramWithTexture(int textureId) {
        Program2D program = mProgramHandles.get(mCurrentInputformat);
        if (program == null) {
            throw new IllegalStateException(
                    "Unable to configure program for input format: " + mCurrentInputformat);
        }
        if (mCurrentProgram != program) {
            mCurrentProgram = program;
            mCurrentProgram.use();
            // Uniforms are per program, so re-apply the input range to the new program.
            updateInputFullRangeOfCurrentProgram();
            Log.d(TAG, "Using program for input format " + mCurrentInputformat + ": "
                    + mCurrentProgram);
        }

        // Activate the texture
        activateExternalTexture(textureId);
    }

    private void releaseInternal() {
        // Delete program
        for (Program2D program : mProgramHandles.values()) {
            program.delete();
        }
        mProgramHandles = Collections.emptyMap();
        mCurrentProgram = null;

        if (!Objects.equals(mEglDisplay, EGL14.EGL_NO_DISPLAY)) {
            EGL14.eglMakeCurrent(mEglDisplay, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE,
                    EGL14.EGL_NO_CONTEXT);

            // Destroy EGLSurfaces
            for (OutputSurface outputSurface : mOutputSurfaceMap.values()) {
                if (!Objects.equals(outputSurface.getEglSurface(), EGL14.EGL_NO_SURFACE)) {
                    if (!EGL14.eglDestroySurface(mEglDisplay, outputSurface.getEglSurface())) {
                        checkEglErrorOrLog("eglDestroySurface");
                    }
                }
            }
            mOutputSurfaceMap.clear();

            // Destroy temp surface
            if (!Objects.equals(mTempSurface, EGL14.EGL_NO_SURFACE)) {
                EGL14.eglDestroySurface(mEglDisplay, mTempSurface);
                mTempSurface = EGL14.EGL_NO_SURFACE;
            }

            // Destroy EGLContext and terminate display
            if (!Objects.equals(mEglContext, EGL14.EGL_NO_CONTEXT)) {
                EGL14.eglDestroyContext(mEglDisplay, mEglContext);
                mEglContext = EGL14.EGL_NO_CONTEXT;
            }
            EGL14.eglReleaseThread();
            EGL14.eglTerminate(mEglDisplay);
            mEglDisplay = EGL14.EGL_NO_DISPLAY;
        }

        // Reset other members
        mEncoderInputSurfaces.clear();
        mOutputSurfaceColorSpaces.clear();
        mEglConfig = null;
        mDynamicRange = DynamicRange.SDR;
        mSurfaceAttrib = EMPTY_ATTRIBS;
        mEglExtensions = "";
        mExternalTextureId = -1;
        mCurrentInputformat = InputFormat.UNKNOWN;
        mIsInputFullRange = false;
        mCurrentSurface = null;
        mGlThread = null;
    }

    protected @NonNull OutputSurface getOutSurfaceOrThrow(@NonNull Surface surface) {
        Preconditions.checkState(mOutputSurfaceMap.containsKey(surface),
                "The surface is not registered.");

        return requireNonNull(mOutputSurfaceMap.get(surface));
    }

    protected @Nullable OutputSurface createOutputSurfaceInternal(@NonNull Surface surface) {
        boolean isEncoderInputSurface = mEncoderInputSurfaces.contains(surface);
        int[] baseSurfaceAttrib = isEncoderInputSurface ? EMPTY_ATTRIBS : mSurfaceAttrib;
        int[] surfaceAttrib = baseSurfaceAttrib;
        ColorSpace colorSpace = mOutputSurfaceColorSpaces.get(surface);
        if (!isEncoderInputSurface
                && !mDynamicRange.is10BitHdr()
                && surfaceAttrib == EMPTY_ATTRIBS
                && ColorSpace.DISPLAY_P3.equals(colorSpace)) {
            surfaceAttrib = chooseSurfaceAttrib(mEglExtensions, mDynamicRange, colorSpace);
        }
        EGLSurface eglSurface;
        try {
            eglSurface = createEglWindowSurface(surface, surfaceAttrib);
        } catch (IllegalStateException | IllegalArgumentException e) {
            if (surfaceAttrib != baseSurfaceAttrib) {
                Logger.w(TAG, "Failed to create Display P3 EGL surface, falling back to default: "
                        + e.getMessage(), e);
                try {
                    eglSurface = createEglWindowSurface(surface, baseSurfaceAttrib);
                } catch (IllegalStateException | IllegalArgumentException fallbackException) {
                    Logger.w(TAG, "Failed to create EGL surface: "
                            + fallbackException.getMessage(), fallbackException);
                    return null;
                }
            } else {
                Logger.w(TAG, "Failed to create EGL surface: " + e.getMessage(), e);
                return null;
            }
        }

        Size size = getSurfaceSize(mEglDisplay, eglSurface);
        return OutputSurface.of(eglSurface, size.getWidth(), size.getHeight());
    }

    /**
     * Creates an EGL window surface for the given {@link Surface} with the given attributes.
     *
     * @throws IllegalStateException    if the EGL surface cannot be created.
     * @throws IllegalArgumentException if the {@link Surface} is invalid.
     */
    @VisibleForTesting
    protected @NonNull EGLSurface createEglWindowSurface(@NonNull Surface surface,
            int @NonNull [] surfaceAttrib) {
        return createWindowSurface(mEglDisplay, requireNonNull(mEglConfig), surface,
                surfaceAttrib);
    }

    protected void removeOutputSurfaceInternal(@NonNull Surface surface, boolean unregister) {
        // Unmake current surface.
        if (mCurrentSurface == surface) {
            mCurrentSurface = null;
            makeCurrent(mTempSurface);
        }

        // Remove cached EGL surface.
        OutputSurface removedOutputSurface;
        if (unregister) {
            removedOutputSurface = mOutputSurfaceMap.remove(surface);
            mEncoderInputSurfaces.remove(surface);
            mOutputSurfaceColorSpaces.remove(surface);
        } else {
            removedOutputSurface = mOutputSurfaceMap.put(surface, NO_OUTPUT_SURFACE);
        }

        // Destroy EGL surface.
        if (removedOutputSurface != null && removedOutputSurface != NO_OUTPUT_SURFACE) {
            try {
                EGL14.eglDestroySurface(mEglDisplay, removedOutputSurface.getEglSurface());
            } catch (RuntimeException e) {
                Logger.w(TAG, "Failed to destroy EGL surface: " + e.getMessage(), e);
            }
        }
    }
}
