/*
 * Copyright 2023 The Android Open Source Project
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

package androidx.camera.effects.opengl;

import static androidx.camera.core.ImageProcessingUtil.copyByteBufferToBitmap;
import static androidx.camera.effects.opengl.Utils.checkGlErrorOrThrow;
import static androidx.camera.effects.opengl.Utils.checkLocationOrThrow;
import static androidx.camera.effects.opengl.Utils.configureTexture2D;
import static androidx.camera.effects.opengl.Utils.createFbo;
import static androidx.camera.effects.opengl.Utils.createTextureId;
import static androidx.camera.effects.opengl.Utils.drawArrays;
import static androidx.core.util.Preconditions.checkArgument;

import android.graphics.Bitmap;
import android.opengl.GLES11Ext;
import android.opengl.GLES20;
import android.view.Surface;

import androidx.camera.core.ColorSpace;
import androidx.camera.core.Logger;
import androidx.camera.core.internal.utils.ImageUtil;

import org.jspecify.annotations.NonNull;

import java.nio.ByteBuffer;

/**
 * A GL program that copies the source while overlaying a texture on top of it.
 */
class GlProgramOverlay extends GlProgram {

    private static final String TAG = "GlProgramOverlay";

    private static final int SNAPSHOT_PIXEL_STRIDE = 4;

    static final String TEXTURE_MATRIX = "uTexMatrix";
    static final String OVERLAY_SAMPLER = "samplerOverlayTexture";
    static final String IS_DISPLAY_P3 = "uIsDisplayP3";

    private static final String VERTEX_SHADER = "uniform mat4 " + TEXTURE_MATRIX + ";\n"
            + "attribute vec4 " + POSITION_ATTRIBUTE + ";\n"
            + "attribute vec4 " + TEXTURE_ATTRIBUTE + ";\n"
            + "varying vec2 " + TEXTURE_COORDINATES + ";\n"
            + "void main() {\n"
            + "    gl_Position = " + POSITION_ATTRIBUTE + ";\n"
            + "    " + TEXTURE_COORDINATES + " = (" + TEXTURE_MATRIX + " * "
            + TEXTURE_ATTRIBUTE + ").xy;\n"
            + "}";

    private static final String SAMPLER_EXTERNAL = "samplerExternalOES";
    private static final String SAMPLER_2D = "sampler2D";

    // Location of the texture matrix used in vertex shader.
    private int mTextureMatrixLoc = -1;
    // Location of the Display P3 flag uniform used in fragment shader.
    private int mIsDisplayP3Loc = -1;

    private @NonNull ColorSpace mColorSpace = ColorSpace.UNSPECIFIED;

    GlProgramOverlay(int queueDepth) {
        super(
                VERTEX_SHADER,
                // When the queue exists, the overlay program's input is the buffered 2D textures.
                createFragmentShader(queueDepth > 0 ? SAMPLER_2D : SAMPLER_EXTERNAL)
        );
    }

    void setColorSpace(@NonNull ColorSpace colorSpace) {
        mColorSpace = colorSpace;
    }

    @Override
    protected void configure() {
        super.configure();
        // Associate input sampler with texture unit 0 (GL_TEXTURE0).
        int inputSamplerLoc = GLES20.glGetUniformLocation(mProgramHandle, INPUT_SAMPLER);
        checkLocationOrThrow(inputSamplerLoc, INPUT_SAMPLER);
        GLES20.glUniform1i(inputSamplerLoc, 0);

        // Associate overlay sampler with texture unit 1 (GL_TEXTURE1);
        int overlaySamplerLoc = GLES20.glGetUniformLocation(mProgramHandle, OVERLAY_SAMPLER);
        checkLocationOrThrow(overlaySamplerLoc, OVERLAY_SAMPLER);
        GLES20.glUniform1i(overlaySamplerLoc, 1);

        // Setup the location of the texture matrix.
        mTextureMatrixLoc = GLES20.glGetUniformLocation(mProgramHandle, TEXTURE_MATRIX);
        checkLocationOrThrow(mTextureMatrixLoc, TEXTURE_MATRIX);

        // Setup the location of the Display P3 uniform.
        mIsDisplayP3Loc = GLES20.glGetUniformLocation(mProgramHandle, IS_DISPLAY_P3);
        checkLocationOrThrow(mIsDisplayP3Loc, IS_DISPLAY_P3);
        GLES20.glUniform1i(mIsDisplayP3Loc, ColorSpace.DISPLAY_P3.equals(mColorSpace) ? 1 : 0);
    }

    @Override
    protected void release() {
        super.release();
        mTextureMatrixLoc = -1;
        mIsDisplayP3Loc = -1;
    }

    /**
     * Draws the input texture to the Surface with the overlay texture.
     *
     * @param inputTextureTarget the texture target of the input texture. This could be either
     *                           GLES11Ext.GL_TEXTURE_EXTERNAL_OES or GLES20.GL_TEXTURE_2D,
     *                           depending if copying from an external texture or a 2D texture.
     * @param inputTextureId     the texture id of the input texture. This could be either an
     *                           external texture or a 2D texture.
     * @param overlayTextureId   the texture id of the overlay texture. This must be a 2D texture.
     * @param matrix             the texture transformation matrix.
     * @param glContext          the GL context which has the EGLSurface of the Surface.
     * @param surface            the surface to draw to.
     * @param timestampNs        the timestamp of the frame in nanoseconds.
     */
    void draw(int inputTextureTarget, int inputTextureId, int overlayTextureId,
            float @NonNull [] matrix, @NonNull GlContext glContext, @NonNull Surface surface,
            long timestampNs) {
        use();
        uploadParameters(inputTextureTarget, inputTextureId, overlayTextureId, matrix);
        try {
            glContext.drawAndSwap(surface, timestampNs);
        } catch (IllegalStateException e) {
            Logger.w(TAG, "Failed to draw the frame", e);
        }
    }

    /**
     * Draws the input texture and overlay to a Bitmap.
     *
     * @param inputTextureTarget the texture target of the input texture. This could be either
     *                           GLES11Ext.GL_TEXTURE_EXTERNAL_OES or GLES20.GL_TEXTURE_2D,
     *                           depending if copying from an external texture or a 2D texture.
     * @param inputTextureId     the texture id of the input texture. This could be either an
     *                           external texture or a 2D texture.
     * @param overlayTextureId   the texture id of the overlay texture. This must be a 2D texture.
     * @param width              the width of the output bitmap.
     * @param height             the height of the output bitmap.
     * @param matrix             the texture transformation matrix.
     */
    @NonNull Bitmap snapshot(int inputTextureTarget, int inputTextureId, int overlayTextureId,
            int width, int height, float @NonNull [] matrix) {
        use();
        // Allocate buffer.
        ByteBuffer byteBuffer = ByteBuffer.allocateDirect(width * height * SNAPSHOT_PIXEL_STRIDE);
        // Take a snapshot.
        snapshot(inputTextureTarget, inputTextureId, overlayTextureId, width, height,
                matrix, byteBuffer);
        // Create a Bitmap and copy the bytes over.
        Bitmap bitmap = ImageUtil.createArgb8888BitmapWithColorSpace(width, height, mColorSpace);
        byteBuffer.rewind();
        copyByteBufferToBitmap(bitmap, byteBuffer, width * SNAPSHOT_PIXEL_STRIDE);
        return bitmap;
    }

    private static @NonNull String createFragmentShader(@NonNull String inputSampler) {
        return "#extension GL_OES_EGL_image_external : require\n"
                + "#ifdef GL_FRAGMENT_PRECISION_HIGH\n"
                + "precision highp float;\n"
                + "#else\n"
                + "precision mediump float;\n"
                + "#endif\n"
                + "varying vec2 " + TEXTURE_COORDINATES + ";\n"
                + "uniform " + inputSampler + " " + INPUT_SAMPLER + ";\n"
                + "uniform samplerExternalOES " + OVERLAY_SAMPLER + ";\n"
                + "uniform int " + IS_DISPLAY_P3 + ";\n"
                + "float srgbToLinear(float c) {\n"
                + "    return c <= 0.04045 ? (c / 12.92) : pow((c + 0.055) / 1.055, 2.4);\n"
                + "}\n"
                + "float linearToSrgb(float c) {\n"
                + "    c = clamp(c, 0.0, 1.0);\n"
                + "    return c <= 0.0031308 ? (c * 12.92) : (1.055 * pow(c, 1.0 / 2.4) - 0.055);\n"
                + "}\n"
                + "void main() {\n"
                + "    vec4 inputColor = texture2D(" + INPUT_SAMPLER + ", "
                + TEXTURE_COORDINATES + ");\n"
                + "    vec4 overlayColor = texture2D(" + OVERLAY_SAMPLER + ", "
                + TEXTURE_COORDINATES + ");\n"
                + "    if (" + IS_DISPLAY_P3 + " == 1 && overlayColor.a > 0.0) {\n"
                + "        vec3 srgb = clamp(overlayColor.rgb / overlayColor.a, 0.0, 1.0);\n"
                + "        vec3 linearSrgb = vec3(\n"
                + "            srgbToLinear(srgb.r), srgbToLinear(srgb.g), srgbToLinear(srgb.b));\n"
                + "        mat3 srgbToP3 = mat3(\n"
                + "            0.8224621, 0.0331941, 0.0170827,\n"
                + "            0.1775380, 0.9668058, 0.0723974,\n"
                + "            0.0000000, 0.0000000, 0.9105199);\n"
                + "        vec3 linearP3 = srgbToP3 * linearSrgb;\n"
                + "        vec3 p3 = vec3(\n"
                + "            linearToSrgb(linearP3.r),\n"
                + "            linearToSrgb(linearP3.g),\n"
                + "            linearToSrgb(linearP3.b));\n"
                + "        overlayColor = vec4(p3 * overlayColor.a, overlayColor.a);\n"
                + "    }\n"
                + "    gl_FragColor = inputColor * (1.0 - overlayColor.a) + overlayColor;\n"
                + "}";
    }

    /**
     * Draws the input texture and overlay to a FBO and download the bytes to the given ByteBuffer.
     */
    private void snapshot(int inputTextureTarget,
            int inputTextureId, int overlayTextureId, int width,
            int height, float @NonNull [] textureTransform, @NonNull ByteBuffer byteBuffer) {
        checkArgument(byteBuffer.capacity() == width * height * 4,
                "ByteBuffer capacity is not equal to width * height * 4.");
        checkArgument(byteBuffer.isDirect(), "ByteBuffer is not direct.");

        // Create a FBO as the drawing target.
        int fbo = createFbo();
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fbo);
        checkGlErrorOrThrow("glBindFramebuffer");
        // Create the texture behind the FBO
        int textureId = createTextureId();
        configureTexture2D(textureId);
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGB, width,
                height, 0, GLES20.GL_RGB, GLES20.GL_UNSIGNED_BYTE, null);
        checkGlErrorOrThrow("glTexImage2D");
        // Attach the texture to the FBO
        GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0,
                GLES20.GL_TEXTURE_2D, textureId, 0);
        checkGlErrorOrThrow("glFramebufferTexture2D");

        // Draw
        uploadParameters(inputTextureTarget, inputTextureId, overlayTextureId, textureTransform);
        drawArrays(width, height);

        // Download the pixels from the FBO
        GLES20.glReadPixels(0, 0, width, height, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE,
                byteBuffer);
        checkGlErrorOrThrow("glReadPixels");

        // Clean up
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0);
        checkGlErrorOrThrow("glBindFramebuffer");
        GLES20.glDeleteTextures(1, new int[]{textureId}, 0);
        checkGlErrorOrThrow("glDeleteTextures");
        GLES20.glDeleteFramebuffers(1, new int[]{fbo}, 0);
        checkGlErrorOrThrow("glDeleteFramebuffers");
    }

    /**
     * Uploads the parameters to the shader.
     */
    private void uploadParameters(int inputTextureTarget, int inputTextureId, int overlayTextureId,
            float @NonNull [] matrix) {
        // Uploads the texture transformation matrix.
        GLES20.glUniformMatrix4fv(mTextureMatrixLoc, 1, false, matrix, 0);
        checkGlErrorOrThrow("glUniformMatrix4fv");
        GLES20.glUniform1i(mIsDisplayP3Loc, ColorSpace.DISPLAY_P3.equals(mColorSpace) ? 1 : 0);
        checkGlErrorOrThrow("glUniform1i");

        // Bind the input texture to GL_TEXTURE0
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glBindTexture(inputTextureTarget, inputTextureId);
        checkGlErrorOrThrow("glBindTexture");

        // Bind the overlay texture to TEXTURE1
        GLES20.glActiveTexture(GLES20.GL_TEXTURE1);
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, overlayTextureId);
        checkGlErrorOrThrow("glBindTexture");
    }
}
