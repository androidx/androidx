/*
 * Copyright 2024 The Android Open Source Project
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

package androidx.camera.core.processing.util;

import static android.opengl.GLES11Ext.GL_TEXTURE_EXTERNAL_OES;

import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLDisplay;
import android.opengl.EGLSurface;
import android.opengl.GLES20;
import android.opengl.Matrix;
import android.os.Build;
import android.util.Log;
import android.util.Size;
import android.view.Surface;

import androidx.annotation.RestrictTo;
import androidx.camera.core.ColorSpace;
import androidx.camera.core.DynamicRange;
import androidx.camera.core.Logger;
import androidx.camera.core.processing.ShaderProvider;
import androidx.core.util.Preconditions;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Utility class for OpenGL ES.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public final class GLUtils {

    /** Unknown version information. */
    public static final String VERSION_UNKNOWN = "0.0";

    public static final String TAG = "GLUtils";

    public static final int EGL_GL_COLORSPACE_KHR = 0x309D;
    public static final int EGL_GL_COLORSPACE_DISPLAY_P3_PASSTHROUGH_EXT = 0x3490;
    public static final int EGL_GL_COLORSPACE_BT2020_HLG_EXT = 0x3540;
    public static final int EGL_GL_COLORSPACE_BT2020_PQ_EXT = 0x3340;

    public static final String VAR_TEXTURE_COORD = "vTextureCoord";
    public static final String VAR_TEXTURE = "sTexture";
    public static final int PIXEL_STRIDE = 4;
    public static final int[] EMPTY_ATTRIBS = {EGL14.EGL_NONE};
    public static final int[] DISPLAY_P3_PASSTHROUGH_SURFACE_ATTRIBS = {
            EGL_GL_COLORSPACE_KHR, EGL_GL_COLORSPACE_DISPLAY_P3_PASSTHROUGH_EXT,
            EGL14.EGL_NONE
    };
    public static final int[] HLG_SURFACE_ATTRIBS = {
            EGL_GL_COLORSPACE_KHR, EGL_GL_COLORSPACE_BT2020_HLG_EXT,
            EGL14.EGL_NONE
    };
    public static final int[] PQ_SURFACE_ATTRIBS = {
            EGL_GL_COLORSPACE_KHR, EGL_GL_COLORSPACE_BT2020_PQ_EXT,
            EGL14.EGL_NONE
    };

    public static final float[] VERTEX_COORDS = {
            -1.0f, -1.0f,   // 0 bottom left
            1.0f, -1.0f,    // 1 bottom right
            -1.0f, 1.0f,   // 2 top left
            1.0f, 1.0f,    // 3 top right
    };
    public static final FloatBuffer VERTEX_BUF = createFloatBuffer(VERTEX_COORDS);

    public static final float[] TEX_COORDS = {
            0.0f, 0.0f,     // 0 bottom left
            1.0f, 0.0f,     // 1 bottom right
            0.0f, 1.0f,     // 2 top left
            1.0f, 1.0f      // 3 top right
    };
    public static final FloatBuffer TEX_BUF = createFloatBuffer(TEX_COORDS);

    public static final int SIZEOF_FLOAT = 4;
    public static final OutputSurface NO_OUTPUT_SURFACE =
            OutputSurface.of(EGL14.EGL_NO_SURFACE, 0, 0);

    public enum InputFormat {
        /**
         * Input texture format is unknown.
         *
         * <p>When the input format is unknown, HDR content may require rendering blank frames
         * since we are not sure what type of sampler can be used. For SDR content, it is
         * typically safe to use samplerExternalOES since this can handle both RGB and YUV inputs
         * for SDR content.
         */
        UNKNOWN,
        /**
         * Input texture format is the default format.
         *
         * <p>The texture format may be RGB or YUV. For SDR content, using samplerExternalOES is
         * safe since it will be able to convert YUV to RGB automatically within the shader. For
         * HDR content, the input is expected to be RGB.
         */
        DEFAULT,
        /**
         * Input format is explicitly YUV.
         *
         * <p>This needs to be specified for HDR content. Only __samplerExternal2DY2YEXT should be
         * used for HDR YUV content as samplerExternalOES may not correctly convert to RGB.
         */
        YUV
    }

    private GLUtils() {
    }

    public abstract static class Program2D {
        protected int mProgramHandle;
        protected int mTransMatrixLoc = -1;
        protected int mAlphaScaleLoc = -1;
        protected int mCornerRadiusRatioLoc = -1;
        protected int mAspectRatioLoc = -1;
        protected int mBorderWidthLoc = -1;
        protected int mBorderColorLoc = -1;
        protected int mPositionLoc = -1;
        protected final boolean mHasAdvancedStyling;

        protected Program2D(@NonNull String vertexShaderSource,
                @NonNull String fragmentShaderSource) {
            this(vertexShaderSource, fragmentShaderSource, false);
        }

        protected Program2D(@NonNull String vertexShaderSource,
                @NonNull String fragmentShaderSource,
                boolean hasAdvancedStyling) {
            mHasAdvancedStyling = hasAdvancedStyling;
            int vertexShader = -1;
            int fragmentShader = -1;
            int program = -1;
            try {
                vertexShader = loadShader(GLES20.GL_VERTEX_SHADER, vertexShaderSource);
                fragmentShader = loadShader(GLES20.GL_FRAGMENT_SHADER, fragmentShaderSource);
                program = GLES20.glCreateProgram();
                checkGlErrorOrThrow("glCreateProgram");
                GLES20.glAttachShader(program, vertexShader);
                checkGlErrorOrThrow("glAttachShader");
                GLES20.glAttachShader(program, fragmentShader);
                checkGlErrorOrThrow("glAttachShader");
                GLES20.glLinkProgram(program);
                int[] linkStatus = new int[1];
                GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, linkStatus, /*offset=*/0);
                if (linkStatus[0] != GLES20.GL_TRUE) {
                    throw new IllegalStateException(
                            "Could not link program: " + GLES20.glGetProgramInfoLog(program));
                }
                mProgramHandle = program;
            } catch (IllegalStateException | IllegalArgumentException e) {
                if (vertexShader != -1) {
                    GLES20.glDeleteShader(vertexShader);
                }
                if (fragmentShader != -1) {
                    GLES20.glDeleteShader(fragmentShader);
                }
                if (program != -1) {
                    GLES20.glDeleteProgram(program);
                }
                throw e;
            }

            loadLocations();
        }

        /** Use this shader program */
        public void use() {
            // Select the program.
            GLES20.glUseProgram(mProgramHandle);
            checkGlErrorOrThrow("glUseProgram");

            // Enable the "aPosition" vertex attribute.
            GLES20.glEnableVertexAttribArray(mPositionLoc);
            checkGlErrorOrThrow("glEnableVertexAttribArray");

            // Connect vertexBuffer to "aPosition".
            int coordsPerVertex = 2;
            int vertexStride = 0;
            GLES20.glVertexAttribPointer(mPositionLoc, coordsPerVertex, GLES20.GL_FLOAT,
                    /*normalized=*/false, vertexStride, VERTEX_BUF);
            checkGlErrorOrThrow("glVertexAttribPointer");

            // Set to default value for single camera case
            updateTransformMatrix(create4x4IdentityMatrix());
            updateAlpha(1.0f);
            if (mHasAdvancedStyling) {
                updateCornerRadiusRatio(0.0f, 1.0f);
                updateBorderWidth(0.0f, new float[]{1.0f, 1.0f, 1.0f, 1.0f});
            }
        }

        /** Updates the global transform matrix */
        public void updateTransformMatrix(float @NonNull [] transformMat) {
            GLES20.glUniformMatrix4fv(mTransMatrixLoc,
                    /*count=*/1, /*transpose=*/false, transformMat,
                    /*offset=*/0);
            checkGlErrorOrThrow("glUniformMatrix4fv");
        }

        /** Updates the alpha of the drawn frame */
        public void updateAlpha(float alpha) {
            GLES20.glUniform1f(mAlphaScaleLoc, alpha);
            checkGlErrorOrThrow("glUniform1f");
        }

        /** Updates the corner radius and aspect ratio of the drawn frame */
        public void updateCornerRadiusRatio(float cornerRadiusRatio, float aspectRatio) {
            if (!mHasAdvancedStyling) return;
            GLES20.glUniform1f(mCornerRadiusRatioLoc, cornerRadiusRatio);
            checkGlErrorOrThrow("glUniform1f");
            GLES20.glUniform1f(mAspectRatioLoc, aspectRatio);
            checkGlErrorOrThrow("glUniform1f");
        }

        /** Updates the border width and color of the drawn frame */
        public void updateBorderWidth(float borderWidth, float @NonNull [] borderColor) {
            if (!mHasAdvancedStyling) return;
            GLES20.glUniform1f(mBorderWidthLoc, borderWidth);
            checkGlErrorOrThrow("glUniform1f");
            GLES20.glUniform4fv(mBorderColorLoc, 1, borderColor, 0);
            checkGlErrorOrThrow("glUniform4fv");
        }

        /**
         * Delete the shader program
         *
         * <p>Once called, this program should no longer be used.
         */
        public void delete() {
            GLES20.glDeleteProgram(mProgramHandle);
        }

        private void loadLocations() {
            mPositionLoc = GLES20.glGetAttribLocation(mProgramHandle, "aPosition");
            checkLocationOrThrow(mPositionLoc, "aPosition");
            mTransMatrixLoc = GLES20.glGetUniformLocation(mProgramHandle, "uTransMatrix");
            checkLocationOrThrow(mTransMatrixLoc, "uTransMatrix");
            mAlphaScaleLoc = GLES20.glGetUniformLocation(mProgramHandle, "uAlphaScale");
            checkLocationOrThrow(mAlphaScaleLoc, "uAlphaScale");

            if (mHasAdvancedStyling) {
                mCornerRadiusRatioLoc = GLES20.glGetUniformLocation(
                        mProgramHandle, "uCornerRadiusRatio");
                checkLocationOrThrow(mCornerRadiusRatioLoc, "uCornerRadiusRatio");
                mAspectRatioLoc = GLES20.glGetUniformLocation(mProgramHandle, "uAspectRatio");
                checkLocationOrThrow(mAspectRatioLoc, "uAspectRatio");
                mBorderWidthLoc = GLES20.glGetUniformLocation(mProgramHandle, "uBorderWidth");
                checkLocationOrThrow(mBorderWidthLoc, "uBorderWidth");
                mBorderColorLoc = GLES20.glGetUniformLocation(mProgramHandle, "uBorderColor");
                checkLocationOrThrow(mBorderColorLoc, "uBorderColor");
            }
        }
    }

    public static class SamplerShaderProgram extends Program2D {
        private int mSamplerLoc = -1;
        private int mTexMatrixLoc = -1;
        private int mTexCoordLoc = -1;
        private int mInputFullRangeLoc = -1;

        public SamplerShaderProgram(
                @NonNull DynamicRange dynamicRange,
                @NonNull InputFormat inputFormat
        ) {
            this(dynamicRange, inputFormat, /* hasAdvancedStyling */ false);
        }

        public SamplerShaderProgram(
                @NonNull DynamicRange dynamicRange,
                @NonNull InputFormat inputFormat,
                boolean hasAdvancedStyling
        ) {
            this(dynamicRange,
                    ShaderProviders.resolveDefaultShaderProvider(
                            dynamicRange, inputFormat, hasAdvancedStyling),
                    hasAdvancedStyling);
            if (ShaderProviders.isYuvHdr(dynamicRange, inputFormat)) {
                // Only the default HDR YUV shader declares this uniform. It's intentionally not
                // looked up for custom ShaderProviders, which may declare a uniform with the same
                // name but a different type.
                mInputFullRangeLoc = GLES20.glGetUniformLocation(mProgramHandle,
                        ShaderProviders.UNIFORM_IS_INPUT_FULL_RANGE);
                checkLocationOrThrow(mInputFullRangeLoc,
                        ShaderProviders.UNIFORM_IS_INPUT_FULL_RANGE);
            }
        }

        public SamplerShaderProgram(
                @NonNull DynamicRange dynamicRange,
                @NonNull ShaderProvider shaderProvider) {
            this(dynamicRange, shaderProvider, /* hasAdvancedStyling */ false);
        }

        public SamplerShaderProgram(
                @NonNull DynamicRange dynamicRange,
                @NonNull ShaderProvider shaderProvider,
                boolean hasAdvancedStyling) {
            super(dynamicRange.is10BitHdr() ? ShaderProviders.HDR_VERTEX_SHADER
                            : ShaderProviders.DEFAULT_VERTEX_SHADER,
                    getFragmentShaderSource(shaderProvider),
                    hasAdvancedStyling);

            loadLocations();
        }

        @Override
        public void use() {
            super.use();
            // Initialize the sampler to the correct texture unit offset
            GLES20.glUniform1i(mSamplerLoc, 0);

            // Enable the "aTextureCoord" vertex attribute.
            GLES20.glEnableVertexAttribArray(mTexCoordLoc);
            checkGlErrorOrThrow("glEnableVertexAttribArray");

            // Connect texBuffer to "aTextureCoord".
            int coordsPerTex = 2;
            int texStride = 0;
            GLES20.glVertexAttribPointer(mTexCoordLoc, coordsPerTex, GLES20.GL_FLOAT,
                    /*normalized=*/false, texStride, TEX_BUF);
            checkGlErrorOrThrow("glVertexAttribPointer");
        }

        /** Updates the texture transform matrix */
        public void updateTextureMatrix(float @NonNull [] textureMat) {
            GLES20.glUniformMatrix4fv(mTexMatrixLoc, /*count=*/1, /*transpose=*/false,
                    textureMat, /*offset=*/0);
            checkGlErrorOrThrow("glUniformMatrix4fv");
        }

        /**
         * Updates whether the input texture is full range or limited range.
         *
         * <p>This only takes effect for the default HDR YUV shader. It's a no-op for other
         * shaders, including the ones from custom {@link ShaderProvider}s. The program must be in
         * use.
         */
        public void updateInputFullRange(boolean isFullRange) {
            if (mInputFullRangeLoc == -1) {
                return;
            }
            GLES20.glUniform1i(mInputFullRangeLoc, isFullRange ? 1 : 0);
            checkGlErrorOrThrow("glUniform1i");
        }

        private void loadLocations() {
            super.loadLocations();
            mSamplerLoc = GLES20.glGetUniformLocation(mProgramHandle, VAR_TEXTURE);
            checkLocationOrThrow(mSamplerLoc, VAR_TEXTURE);
            mTexCoordLoc = GLES20.glGetAttribLocation(mProgramHandle, "aTextureCoord");
            checkLocationOrThrow(mTexCoordLoc, "aTextureCoord");
            mTexMatrixLoc = GLES20.glGetUniformLocation(mProgramHandle, "uTexMatrix");
            checkLocationOrThrow(mTexMatrixLoc, "uTexMatrix");
        }
    }

    public static class BlankShaderProgram extends Program2D {
        public BlankShaderProgram() {
            super(ShaderProviders.BLANK_VERTEX_SHADER,
                    ShaderProviders.BLANK_FRAGMENT_SHADER);
        }
    }

    /**
     * Creates an {@link EGLSurface}.
     */
    public static @NonNull EGLSurface createWindowSurface(@NonNull EGLDisplay eglDisplay,
            @NonNull EGLConfig eglConfig, @NonNull Surface surface, int @NonNull [] surfaceAttrib) {
        // Create a window surface, and attach it to the Surface we received.
        EGLSurface eglSurface = EGL14.eglCreateWindowSurface(eglDisplay, eglConfig, surface,
                surfaceAttrib, /*offset=*/0);
        checkEglErrorOrThrow("eglCreateWindowSurface");
        if (eglSurface == null) {
            throw new IllegalStateException("surface was null");
        }
        return eglSurface;
    }

    /**
     * Creates the vertex or fragment shader.
     */
    public static int loadShader(int shaderType, @NonNull String source) {
        int shader = GLES20.glCreateShader(shaderType);
        checkGlErrorOrThrow("glCreateShader type=" + shaderType);
        GLES20.glShaderSource(shader, source);
        GLES20.glCompileShader(shader);
        int[] compiled = new int[1];
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, compiled, /*offset=*/0);
        if (compiled[0] == 0) {
            Logger.w(TAG, "Could not compile shader: " + source);
            String shaderLog = GLES20.glGetShaderInfoLog(shader);
            GLES20.glDeleteShader(shader);
            throw new IllegalStateException(
                    "Could not compile shader type " + shaderType + ":" + shaderLog);
        }
        return shader;
    }

    /**
     * Queries the {@link EGLSurface} information.
     */
    public static int querySurface(@NonNull EGLDisplay eglDisplay, @NonNull EGLSurface eglSurface,
            int what) {
        int[] value = new int[1];
        EGL14.eglQuerySurface(eglDisplay, eglSurface, what, value, /*offset=*/0);
        return value[0];
    }

    /**
     * Gets the size of {@link EGLSurface}.
     */
    public static @NonNull Size getSurfaceSize(@NonNull EGLDisplay eglDisplay,
            @NonNull EGLSurface eglSurface) {
        int width = querySurface(eglDisplay, eglSurface, EGL14.EGL_WIDTH);
        int height = querySurface(eglDisplay, eglSurface, EGL14.EGL_HEIGHT);
        return new Size(width, height);
    }

    /**
     * Creates a {@link FloatBuffer}.
     */
    public static @NonNull FloatBuffer createFloatBuffer(float @NonNull [] coords) {
        ByteBuffer bb = ByteBuffer.allocateDirect(coords.length * SIZEOF_FLOAT);
        bb.order(ByteOrder.nativeOrder());
        FloatBuffer fb = bb.asFloatBuffer();
        fb.put(coords);
        fb.position(0);
        return fb;
    }

    /**
     * Creates a new EGL pixel buffer surface.
     */
    @SuppressWarnings("SameParameterValue") // currently hard code width/height with 1/1
    public static @NonNull EGLSurface createPBufferSurface(@NonNull EGLDisplay eglDisplay,
            @NonNull EGLConfig eglConfig, int width, int height) {
        int[] surfaceAttrib = {
                EGL14.EGL_WIDTH, width,
                EGL14.EGL_HEIGHT, height,
                EGL14.EGL_NONE
        };
        EGLSurface eglSurface = EGL14.eglCreatePbufferSurface(eglDisplay, eglConfig, surfaceAttrib,
                /*offset=*/0);
        checkEglErrorOrThrow("eglCreatePbufferSurface");
        if (eglSurface == null) {
            throw new IllegalStateException("surface was null");
        }
        return eglSurface;
    }

    /**
     * Creates program objects based on shaders which are appropriate for each input format.
     *
     * <p>Each {@link InputFormat} may have different sampler requirements based on the dynamic
     * range. For that reason, we create a separate program for each input format, and will switch
     * to the program when the input format changes so we correctly sample the input texture
     * (or no-op, in some cases).
     */
    public static @NonNull Map<InputFormat, Program2D> createPrograms(
            @NonNull DynamicRange dynamicRange,
            @NonNull Map<InputFormat, ShaderProvider> shaderProviderOverrides) {
        return createPrograms(dynamicRange, shaderProviderOverrides, false);
    }

    /**
     * Creates program objects based on shaders which are appropriate for each input format.
     */
    public static @NonNull Map<InputFormat, Program2D> createPrograms(
            @NonNull DynamicRange dynamicRange,
            @NonNull Map<InputFormat, ShaderProvider> shaderProviderOverrides,
            boolean hasAdvancedStyling) {
        HashMap<InputFormat, Program2D> programs = new HashMap<>();
        for (InputFormat inputFormat : InputFormat.values()) {
            ShaderProvider shaderProviderOverride = shaderProviderOverrides.get(inputFormat);
            Program2D program;
            if (shaderProviderOverride != null) {
                // Always use the overridden shader provider if present
                program = new SamplerShaderProgram(dynamicRange, shaderProviderOverride,
                        hasAdvancedStyling);
            } else if (inputFormat == InputFormat.YUV || inputFormat == InputFormat.DEFAULT) {
                // Use a default sampler shader for DEFAULT or YUV
                program = new SamplerShaderProgram(dynamicRange, inputFormat, hasAdvancedStyling);
            } else {
                Preconditions.checkState(inputFormat == InputFormat.UNKNOWN,
                        "Unhandled input format: " + inputFormat);
                if (dynamicRange.is10BitHdr()) {
                    // InputFormat is UNKNOWN and we don't know if we need to use a
                    // YUV-specific sampler for HDR. Use a blank shader program.
                    program = new BlankShaderProgram();
                } else {
                    // If we're not rendering HDR content, we can use the default sampler shader
                    // program since it can handle both YUV and DEFAULT inputs when the format
                    // is UNKNOWN.
                    ShaderProvider defaultShaderProviderOverride =
                            shaderProviderOverrides.get(InputFormat.DEFAULT);
                    if (defaultShaderProviderOverride != null) {
                        program = new SamplerShaderProgram(dynamicRange,
                                defaultShaderProviderOverride, hasAdvancedStyling);
                    } else {
                        program = new SamplerShaderProgram(dynamicRange, InputFormat.DEFAULT,
                                hasAdvancedStyling);
                    }
                }
            }
            Log.d(TAG, "Shader program for input format " + inputFormat + " created: "
                    + program);
            programs.put(inputFormat, program);
        }
        return programs;
    }

    /**
     * Creates a texture.
     */
    public static int createTexture() {
        int[] textures = new int[1];
        GLES20.glGenTextures(1, textures, 0);
        checkGlErrorOrThrow("glGenTextures");

        int texId = textures[0];
        GLES20.glBindTexture(GL_TEXTURE_EXTERNAL_OES, texId);
        checkGlErrorOrThrow("glBindTexture " + texId);

        GLES20.glTexParameteri(GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER,
                GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER,
                GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S,
                GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameteri(GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T,
                GLES20.GL_CLAMP_TO_EDGE);
        checkGlErrorOrThrow("glTexParameter");
        return texId;
    }

    /**
     * Creates a 4x4 identity matrix.
     */
    public static float @NonNull [] create4x4IdentityMatrix() {
        float[] matrix = new float[16];
        Matrix.setIdentityM(matrix, /* smOffset= */ 0);
        return matrix;
    }

    /**
     * Checks the location error.
     */
    public static void checkLocationOrThrow(int location, @NonNull String label) {
        if (location < 0) {
            throw new IllegalStateException("Unable to locate '" + label + "' in program");
        }
    }

    /**
     * Checks the egl error and throw.
     */
    public static void checkEglErrorOrThrow(@NonNull String op) {
        int error = EGL14.eglGetError();
        if (error != EGL14.EGL_SUCCESS) {
            throw new IllegalStateException(op + ": EGL error: 0x" + Integer.toHexString(error));
        }
    }

    /**
     * Checks the gl error and throw.
     */
    public static void checkGlErrorOrThrow(@NonNull String op) {
        int error = GLES20.glGetError();
        if (error != GLES20.GL_NO_ERROR) {
            throw new IllegalStateException(op + ": GL error 0x" + Integer.toHexString(error));
        }
    }

    /**
     * Checks the egl error and log.
     */
    public static void checkEglErrorOrLog(@NonNull String op) {
        try {
            checkEglErrorOrThrow(op);
        } catch (IllegalStateException e) {
            Logger.e(TAG, e.toString(), e);
        }
    }

    /**
     * Checks the initialization status.
     */
    public static void checkInitializedOrThrow(@NonNull AtomicBoolean initialized,
            boolean shouldInitialized) {
        boolean result = shouldInitialized == initialized.get();
        String message = shouldInitialized ? "OpenGlRenderer is not initialized"
                : "OpenGlRenderer is already initialized";
        Preconditions.checkState(result, message);
    }

    /**
     * Checks the gl thread.
     */
    public static void checkGlThreadOrThrow(@Nullable Thread thread) {
        Preconditions.checkState(thread == Thread.currentThread(),
                "Method call must be called on the GL thread.");
    }

    /**
     * Gets the gl version number.
     */
    public static @NonNull String getGlVersionNumber() {
        // Logic adapted from CTS Egl14Utils:
        // https://cs.android.com/android/platform/superproject/+/master:cts/tests/tests/opengl/src/android/opengl/cts/Egl14Utils.java;l=46;drc=1c705168ab5118c42e5831cd84871d51ff5176d1
        String glVersion = GLES20.glGetString(GLES20.GL_VERSION);
        Pattern pattern = Pattern.compile("OpenGL ES ([0-9]+)\\.([0-9]+).*");
        Matcher matcher = pattern.matcher(glVersion);
        if (matcher.find()) {
            String major = Preconditions.checkNotNull(matcher.group(1));
            String minor = Preconditions.checkNotNull(matcher.group(2));
            return major + "." + minor;
        }
        return VERSION_UNKNOWN;
    }

    /**
     * Chooses the surface attributes for HDR 10bit.
     *
     * <p>The attributes are for display and image output surfaces. Video encoder input surfaces
     * use {@link #EMPTY_ATTRIBS} instead, because these attributes map to full range data spaces.
     */
    public static int @NonNull [] chooseSurfaceAttrib(@NonNull String eglExtensions,
            @NonNull DynamicRange dynamicRange) {
        return chooseSurfaceAttrib(eglExtensions, dynamicRange, ColorSpace.UNSPECIFIED);
    }

    /**
     * Chooses the surface attributes for the given {@link DynamicRange} and {@link ColorSpace}.
     *
     * <p>The attributes are for display and image output surfaces. Video encoder input surfaces
     * use {@link #EMPTY_ATTRIBS} instead, because these attributes map to full range data spaces.
     */
    public static int @NonNull [] chooseSurfaceAttrib(@NonNull String eglExtensions,
            @NonNull DynamicRange dynamicRange, @NonNull ColorSpace colorSpace) {
        int[] attribs = EMPTY_ATTRIBS;
        if (dynamicRange.getEncoding() == DynamicRange.ENCODING_HLG
                || dynamicRange.getEncoding() == DynamicRange.ENCODING_HLG_SMPTE_2094_50) {
            if (eglExtensions.contains("EGL_EXT_gl_colorspace_bt2020_hlg")) {
                attribs = HLG_SURFACE_ATTRIBS;
            } else {
                Logger.w(TAG, "Dynamic range uses HLG encoding, but "
                        + "device does not support EGL_EXT_gl_colorspace_bt2020_hlg. "
                        + "Fallback to default colorspace.");
            }
        } else if (dynamicRange.getEncoding() == DynamicRange.ENCODING_HDR10
                || dynamicRange.getEncoding() == DynamicRange.ENCODING_HDR10_PLUS
                || dynamicRange.getEncoding() == DynamicRange.ENCODING_HDR10_SMPTE_2094_50) {
            // Below API 33, the system can't display PQ content correctly regardless of the
            // extension support. Same as androidx.media3.common.util.GlUtil.
            if (Build.VERSION.SDK_INT >= 33
                    && eglExtensions.contains("EGL_EXT_gl_colorspace_bt2020_pq")) {
                attribs = PQ_SURFACE_ATTRIBS;
            } else {
                Logger.w(TAG, "Dynamic range uses PQ encoding, but BT.2020 PQ output isn't "
                        + "supported. Fallback to default colorspace.");
            }
        } else if (!dynamicRange.is10BitHdr() && ColorSpace.DISPLAY_P3.equals(colorSpace)) {
            if (eglExtensions.contains("EGL_EXT_gl_colorspace_display_p3_passthrough")) {
                attribs = DISPLAY_P3_PASSTHROUGH_SURFACE_ATTRIBS;
            } else {
                Logger.w(TAG, "ColorSpace uses DISPLAY_P3, but device does not support "
                        + "EGL_EXT_gl_colorspace_display_p3_passthrough. "
                        + "Fallback to default colorspace.");
            }
        }
        return attribs;
    }

    /**
     * Generates framebuffer object.
     */
    public static int generateFbo() {
        int[] fbos = new int[1];
        GLES20.glGenFramebuffers(1, fbos, 0);
        checkGlErrorOrThrow("glGenFramebuffers");
        return fbos[0];
    }

    /**
     * Generates texture.
     */
    public static int generateTexture() {
        int[] textures = new int[1];
        GLES20.glGenTextures(1, textures, 0);
        checkGlErrorOrThrow("glGenTextures");
        return textures[0];
    }

    /**
     * Deletes texture.
     */
    public static void deleteTexture(int texture) {
        int[] textures = {texture};
        GLES20.glDeleteTextures(1, textures, 0);
        checkGlErrorOrThrow("glDeleteTextures");
    }

    /**
     * Deletes framebuffer object.
     */
    public static void deleteFbo(int fbo) {
        int[] fbos = {fbo};
        GLES20.glDeleteFramebuffers(1, fbos, 0);
        checkGlErrorOrThrow("glDeleteFramebuffers");
    }

    private static String getFragmentShaderSource(@NonNull ShaderProvider shaderProvider) {
        // Throw IllegalArgumentException if the shader provider can not provide a valid
        // fragment shader.
        try {
            String source = shaderProvider.createFragmentShader(VAR_TEXTURE, VAR_TEXTURE_COORD);
            // A simple check to workaround custom shader doesn't contain required variable.
            // See b/241193761.
            if (source == null || !source.contains(VAR_TEXTURE_COORD) || !source.contains(
                    VAR_TEXTURE)) {
                throw new IllegalArgumentException("Invalid fragment shader");
            }
            return source;
        } catch (Throwable t) {
            if (t instanceof IllegalArgumentException) {
                throw t;
            }
            throw new IllegalArgumentException("Unable retrieve fragment shader source", t);
        }
    }
}
