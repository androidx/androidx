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

package androidx.camera.core.processing.util;

import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLSurface;
import android.opengl.GLES20;
import android.util.Size;

import androidx.annotation.GuardedBy;
import androidx.annotation.RestrictTo;
import androidx.annotation.VisibleForTesting;
import androidx.camera.core.CameraXThreads;
import androidx.camera.core.Logger;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.Collection;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Utility class for querying and caching OpenGL ES surface dimension limits.
 *
 * <p>Kept separate from {@link GLUtils} so callers querying GPU limits do not eagerly initialize
 * EGL-typed static fields such as {@link GLUtils#NO_OUTPUT_SURFACE}.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public final class GlSurfaceLimits {

    /** Unknown maximum OpenGL ES surface dimension. */
    public static final int MAX_SURFACE_DIMENSION_UNKNOWN = 0;

    private static final String TAG = "GlSurfaceLimits";
    private static final int MAX_SURFACE_DIMENSION_UNQUERIED = -1;
    // OpenGL ES 3.0 mandates GL_MAX_TEXTURE_SIZE and GL_MAX_RENDERBUFFER_SIZE >= 2048, and
    // shipped API 24+ Android GPUs report >= 2048 across all three limits in practice. Skipping
    // uncached EGL probes when all candidates fit within this threshold avoids main-thread EGL
    // initialization on standard FHD/HD stream-sharing bindings and dry-run capability queries.
    private static final int MIN_QUERY_THRESHOLD_DIMENSION = 2048;
    // Healthy isolated EGL probes complete in ~20-310 ms across real devices; bound waiting well
    // below Android's 5s main-thread ANR threshold in case a GPU driver hangs.
    private static final long QUERY_TIMEOUT_MS = 2_000L;

    private static final Object MAX_SURFACE_DIMENSION_LOCK = new Object();
    private static final Object DEFAULT_DISPLAY_PIN_LOCK = new Object();

    private static volatile int sCachedMaxSurfaceDimension = MAX_SURFACE_DIMENSION_UNQUERIED;

    @GuardedBy("MAX_SURFACE_DIMENSION_LOCK")
    private static @Nullable InFlightQuery sInFlightQuery = null;

    @GuardedBy("DEFAULT_DISPLAY_PIN_LOCK")
    private static boolean sDefaultDisplayPinned = false;

    private static final class InFlightQuery {
        final @NonNull CountDownLatch mDone = new CountDownLatch(1);
        final long mDeadlineNanos =
                System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(QUERY_TIMEOUT_MS);
        final @NonNull AtomicBoolean mTimeoutLogged = new AtomicBoolean(false);
        volatile int mResult = MAX_SURFACE_DIMENSION_UNQUERIED;
    }

    private GlSurfaceLimits() {}

    /**
     * Returns the cached maximum OpenGL ES surface dimension, querying EGL only if the limit has
     * not yet been cached and at least one size in {@code candidateSizes} exceeds the baseline GPU
     * floor ({@value #MIN_QUERY_THRESHOLD_DIMENSION}px).
     *
     * <p>If a limit has already been cached (for example by {@code OpenGlRenderer.init()} or a test
     * override), that cached limit is returned immediately regardless of candidate sizes.
     * Otherwise, the first call whose candidates exceed {@value #MIN_QUERY_THRESHOLD_DIMENSION}px
     * (including dry-run capability queries) delegates to {@link #getMaxSurfaceDimension()}, which
     * may block the calling thread up to {@value #QUERY_TIMEOUT_MS}ms and pin {@code
     * EGL_DEFAULT_DISPLAY} for the process lifetime.
     */
    public static int getMaxSurfaceDimensionForSizes(@NonNull Collection<Size> candidateSizes) {
        int cached = sCachedMaxSurfaceDimension;
        if (cached != MAX_SURFACE_DIMENSION_UNQUERIED) {
            return cached;
        }
        boolean needsQuery = false;
        for (Size size : candidateSizes) {
            if (size.getWidth() > MIN_QUERY_THRESHOLD_DIMENSION
                    || size.getHeight() > MIN_QUERY_THRESHOLD_DIMENSION) {
                needsQuery = true;
                break;
            }
        }
        if (!needsQuery) {
            return MAX_SURFACE_DIMENSION_UNKNOWN;
        }
        return getMaxSurfaceDimension();
    }

    /**
     * Returns the minimum supported pixel dimension across OpenGL ES textures, renderbuffers, and
     * viewports, or {@link #MAX_SURFACE_DIMENSION_UNKNOWN} if it cannot be queried.
     *
     * <p>The result is lazily queried once and cached for the process lifetime. If no OpenGL ES
     * 2.0+ EGL context is current on the calling thread, the query runs on a single-flight
     * short-lived dedicated thread, pins {@code EGL_DEFAULT_DISPLAY} once for the process lifetime,
     * and blocks the calling thread against a shared {@value #QUERY_TIMEOUT_MS}ms deadline so the
     * caller's thread-local EGL state is never modified and main-thread callers cannot block
     * indefinitely. If the isolated query fails, {@link #MAX_SURFACE_DIMENSION_UNKNOWN} is cached
     * until {@link #cacheMaxSurfaceDimensionFromCurrentContext()} (for example from {@code
     * OpenGlRenderer.init()}) resolves a positive limit.
     */
    public static int getMaxSurfaceDimension() {
        int cached = sCachedMaxSurfaceDimension;
        if (cached != MAX_SURFACE_DIMENSION_UNQUERIED) {
            return cached;
        }
        int currentContextMax = tryQueryAndCacheFromCurrentContext();
        if (currentContextMax > MAX_SURFACE_DIMENSION_UNKNOWN) {
            return currentContextMax;
        }
        if (Thread.currentThread().isInterrupted()) {
            Logger.w(TAG, "Caller thread interrupted before querying max GL surface dimension.");
            return MAX_SURFACE_DIMENSION_UNKNOWN;
        }

        // All EGL calls that may load vendor drivers (eglGetDisplay/eglInitialize) run strictly on
        // the bounded single-flight worker below so callers never block unboundedly.
        InFlightQuery query;
        synchronized (MAX_SURFACE_DIMENSION_LOCK) {
            cached = sCachedMaxSurfaceDimension;
            if (cached != MAX_SURFACE_DIMENSION_UNQUERIED) {
                return cached;
            }
            if (sInFlightQuery == null) {
                InFlightQuery newQuery = new InFlightQuery();
                Thread worker =
                        new Thread(
                                () -> {
                                    int maxDim = MAX_SURFACE_DIMENSION_UNKNOWN;
                                    try {
                                        maxDim = queryMaxSurfaceDimensionInIsolatedContext();
                                    } finally {
                                        newQuery.mResult = maxDim;
                                        synchronized (MAX_SURFACE_DIMENSION_LOCK) {
                                            if (sInFlightQuery == newQuery) {
                                                if (sCachedMaxSurfaceDimension
                                                        == MAX_SURFACE_DIMENSION_UNQUERIED) {
                                                    sCachedMaxSurfaceDimension = maxDim;
                                                }
                                                sInFlightQuery = null;
                                            }
                                        }
                                        newQuery.mDone.countDown();
                                    }
                                },
                                CameraXThreads.TAG + "gl_query");
                worker.setDaemon(true);
                // Start before publishing so start() failure cannot pin sInFlightQuery; the worker
                // acquires MAX_SURFACE_DIMENSION_LOCK before comparing against sInFlightQuery.
                try {
                    worker.start();
                } catch (OutOfMemoryError e) {
                    Logger.w(TAG, "Failed to start GL surface limit query thread.", e);
                    return MAX_SURFACE_DIMENSION_UNKNOWN;
                }
                sInFlightQuery = newQuery;
            }
            query = sInFlightQuery;
        }

        // Wait outside MAX_SURFACE_DIMENSION_LOCK against the shared deadline so
        // OpenGlRenderer.init() is never blocked and repeated calls do not stack waits if a driver
        // hangs.
        long remainingNanos = query.mDeadlineNanos - System.nanoTime();
        if (remainingNanos > 0L) {
            try {
                query.mDone.await(remainingNanos, TimeUnit.NANOSECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                Logger.w(TAG, "Interrupted while querying max GL surface dimension.", e);
                // Do not cache UNKNOWN on interruption; the single-flight worker will still publish
                // its result once finished.
                return MAX_SURFACE_DIMENSION_UNKNOWN;
            }
        }

        cached = sCachedMaxSurfaceDimension;
        if (cached > MAX_SURFACE_DIMENSION_UNKNOWN) {
            return cached;
        }
        int resolved = query.mResult;
        if (resolved != MAX_SURFACE_DIMENSION_UNQUERIED) {
            return resolved;
        }
        if (cached != MAX_SURFACE_DIMENSION_UNQUERIED) {
            return cached;
        }
        if (query.mTimeoutLogged.compareAndSet(false, true)) {
            Logger.w(
                    TAG,
                    "Timed out after "
                            + QUERY_TIMEOUT_MS
                            + "ms waiting for max GL surface dimension query.");
        }
        return MAX_SURFACE_DIMENSION_UNKNOWN;
    }

    /**
     * Queries and caches the maximum OpenGL ES surface dimension from the calling thread's current
     * EGL context if no positive limit has been cached yet.
     */
    public static void cacheMaxSurfaceDimensionFromCurrentContext() {
        tryQueryAndCacheFromCurrentContext();
    }

    /**
     * Returns whether {@code size} fits within {@code maxSurfaceDimension} in both width and
     * height, or {@code true} when {@code maxSurfaceDimension} is unknown ({@code <= }{@link
     * #MAX_SURFACE_DIMENSION_UNKNOWN}).
     */
    public static boolean isSizeSupported(@NonNull Size size, int maxSurfaceDimension) {
        return maxSurfaceDimension <= MAX_SURFACE_DIMENSION_UNKNOWN
                || (size.getWidth() <= maxSurfaceDimension
                        && size.getHeight() <= maxSurfaceDimension);
    }

    /** Overrides the cached maximum OpenGL ES surface dimension for testing. */
    @VisibleForTesting
    public static void setMaxSurfaceDimensionForTesting(int maxSurfaceDimension) {
        synchronized (MAX_SURFACE_DIMENSION_LOCK) {
            sInFlightQuery = null;
            sCachedMaxSurfaceDimension =
                    Math.max(MAX_SURFACE_DIMENSION_UNKNOWN, maxSurfaceDimension);
        }
    }

    /** Resets the cached maximum OpenGL ES surface dimension back to unqueried for testing. */
    @VisibleForTesting
    public static void resetMaxSurfaceDimensionCacheForTesting() {
        synchronized (MAX_SURFACE_DIMENSION_LOCK) {
            sInFlightQuery = null;
            sCachedMaxSurfaceDimension = MAX_SURFACE_DIMENSION_UNQUERIED;
        }
    }

    /**
     * Resets the display-pin flag for host/shadowed unit tests only. Do not call against a real EGL
     * driver, as re-pinning leaks an extra {@code eglInitialize()} reference per call.
     */
    @VisibleForTesting
    static void resetDefaultDisplayPinForTesting() {
        synchronized (DEFAULT_DISPLAY_PIN_LOCK) {
            sDefaultDisplayPinned = false;
        }
    }

    private static int tryQueryAndCacheFromCurrentContext() {
        int cached = sCachedMaxSurfaceDimension;
        if (cached > MAX_SURFACE_DIMENSION_UNKNOWN) {
            return cached;
        }
        int maxDim;
        try {
            if (!hasUsableCurrentGles2Context()) {
                return MAX_SURFACE_DIMENSION_UNKNOWN;
            }
            maxDim = queryMaxSurfaceDimensionFromCurrentContext();
        } catch (RuntimeException | LinkageError e) {
            Logger.w(TAG, "Failed to query max GL surface dimension from current context.", e);
            return MAX_SURFACE_DIMENSION_UNKNOWN;
        }
        if (maxDim > MAX_SURFACE_DIMENSION_UNKNOWN) {
            InFlightQuery inFlightToWake = null;
            int result;
            synchronized (MAX_SURFACE_DIMENSION_LOCK) {
                if (sCachedMaxSurfaceDimension <= MAX_SURFACE_DIMENSION_UNKNOWN) {
                    sCachedMaxSurfaceDimension = maxDim;
                    inFlightToWake = sInFlightQuery;
                }
                result = sCachedMaxSurfaceDimension;
            }
            if (inFlightToWake != null) {
                inFlightToWake.mDone.countDown();
            }
            return result;
        }
        return MAX_SURFACE_DIMENSION_UNKNOWN;
    }

    private static boolean hasUsableCurrentGles2Context() {
        EGLContext currentContext = EGL14.eglGetCurrentContext();
        if (currentContext == null || Objects.equals(currentContext, EGL14.EGL_NO_CONTEXT)) {
            return false;
        }
        EGLDisplay currentDisplay = EGL14.eglGetCurrentDisplay();
        if (currentDisplay == null || Objects.equals(currentDisplay, EGL14.EGL_NO_DISPLAY)) {
            return false;
        }
        int[] clientVersion = new int[1];
        if (!EGL14.eglQueryContext(
                currentDisplay,
                currentContext,
                EGL14.EGL_CONTEXT_CLIENT_VERSION,
                clientVersion,
                /* offset= */ 0)) {
            // Drain any pending EGL error on the caller's thread before falling back.
            EGL14.eglGetError();
            return false;
        }
        return clientVersion[0] >= 2;
    }

    /**
     * Pins one process-lifetime {@code eglInitialize()} reference on {@code EGL_DEFAULT_DISPLAY}
     * without a matching {@code eglTerminate()}, mirroring Android's {@code RenderThread}.
     *
     * <p>In headless processes or early startup before {@code RenderThread} initializes EGL,
     * dropping {@code EGL_DEFAULT_DISPLAY}'s refcount from 1 to 0 via {@code eglTerminate()}
     * exposes {@code libEGL}'s teardown race (b/583337721) and triggers redundant GPU driver
     * teardown immediately before {@code OpenGlRenderer.init()} re-initializes EGL.
     */
    private static boolean pinDefaultDisplay(@NonNull EGLDisplay display) {
        synchronized (DEFAULT_DISPLAY_PIN_LOCK) {
            if (sDefaultDisplayPinned) {
                return true;
            }
            int[] version = new int[2];
            if (EGL14.eglInitialize(
                    display, version, /* majorOffset= */ 0, version, /* minorOffset= */ 1)) {
                sDefaultDisplayPinned = true;
                return true;
            }
            return false;
        }
    }

    private static int queryMaxSurfaceDimensionInIsolatedContext() {
        EGLDisplay display = EGL14.EGL_NO_DISPLAY;
        EGLContext context = EGL14.EGL_NO_CONTEXT;
        EGLSurface surface = EGL14.EGL_NO_SURFACE;
        boolean eglInitialized = false;
        try {
            display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
            if (display == null || Objects.equals(display, EGL14.EGL_NO_DISPLAY)) {
                return MAX_SURFACE_DIMENSION_UNKNOWN;
            }
            if (!pinDefaultDisplay(display)) {
                logEglFailure("eglInitialize(pin)");
                return MAX_SURFACE_DIMENSION_UNKNOWN;
            }
            // Take a balanced per-query reference on top of the one-time pin so a stray unbalanced
            // external eglTerminate() cannot drop the display refcount to 0 during this query.
            int[] version = new int[2];
            if (!EGL14.eglInitialize(
                    display, version, /* majorOffset= */ 0, version, /* minorOffset= */ 1)) {
                logEglFailure("eglInitialize");
                return MAX_SURFACE_DIMENSION_UNKNOWN;
            }
            eglInitialized = true;

            int[] configAttribs = {
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
                EGL14.EGL_NONE
            };
            EGLConfig[] configs = new EGLConfig[1];
            int[] numConfigs = new int[1];
            if (!EGL14.eglChooseConfig(
                            display,
                            configAttribs,
                            /* attrib_listOffset= */ 0,
                            configs,
                            /* configsOffset= */ 0,
                            configs.length,
                            numConfigs,
                            /* num_configOffset= */ 0)
                    || numConfigs[0] <= 0
                    || configs[0] == null) {
                logEglFailure("eglChooseConfig");
                return MAX_SURFACE_DIMENSION_UNKNOWN;
            }

            int[] contextAttribs = {EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE};
            context =
                    EGL14.eglCreateContext(
                            display,
                            configs[0],
                            EGL14.EGL_NO_CONTEXT,
                            contextAttribs,
                            /* offset= */ 0);
            if (context == null || Objects.equals(context, EGL14.EGL_NO_CONTEXT)) {
                logEglFailure("eglCreateContext");
                return MAX_SURFACE_DIMENSION_UNKNOWN;
            }

            int[] surfaceAttribs = {
                EGL14.EGL_WIDTH, 1,
                EGL14.EGL_HEIGHT, 1,
                EGL14.EGL_NONE
            };
            surface =
                    EGL14.eglCreatePbufferSurface(
                            display, configs[0], surfaceAttribs, /* offset= */ 0);
            if (surface == null || Objects.equals(surface, EGL14.EGL_NO_SURFACE)) {
                logEglFailure("eglCreatePbufferSurface");
                return MAX_SURFACE_DIMENSION_UNKNOWN;
            }

            if (!EGL14.eglMakeCurrent(display, surface, surface, context)) {
                logEglFailure("eglMakeCurrent");
                return MAX_SURFACE_DIMENSION_UNKNOWN;
            }

            return queryMaxSurfaceDimensionFromCurrentContext();
        } catch (RuntimeException | LinkageError e) {
            Logger.w(TAG, "Failed to query max GL surface dimension.", e);
            return MAX_SURFACE_DIMENSION_UNKNOWN;
        } finally {
            if (eglInitialized) {
                EGL14.eglMakeCurrent(
                        display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
                if (surface != null && !Objects.equals(surface, EGL14.EGL_NO_SURFACE)) {
                    EGL14.eglDestroySurface(display, surface);
                }
                if (context != null && !Objects.equals(context, EGL14.EGL_NO_CONTEXT)) {
                    EGL14.eglDestroyContext(display, context);
                }
                // Terminate display reference before releasing thread-local EGL state.
                EGL14.eglTerminate(display);
                EGL14.eglReleaseThread();
            }
        }
    }

    private static int queryMaxSurfaceDimensionFromCurrentContext() {
        int maxDimension = Integer.MAX_VALUE;
        int[] singleValue = new int[1];

        GLES20.glGetIntegerv(GLES20.GL_MAX_TEXTURE_SIZE, singleValue, /* offset= */ 0);
        int maxTextureSize = singleValue[0];
        maxDimension = minPositive(maxDimension, maxTextureSize);

        singleValue[0] = 0;
        GLES20.glGetIntegerv(GLES20.GL_MAX_RENDERBUFFER_SIZE, singleValue, /* offset= */ 0);
        int maxRenderbufferSize = singleValue[0];
        maxDimension = minPositive(maxDimension, maxRenderbufferSize);

        int[] viewportDims = new int[2];
        GLES20.glGetIntegerv(GLES20.GL_MAX_VIEWPORT_DIMS, viewportDims, /* offset= */ 0);
        maxDimension = minPositive(maxDimension, viewportDims[0]);
        maxDimension = minPositive(maxDimension, viewportDims[1]);

        int resolved =
                maxDimension == Integer.MAX_VALUE ? MAX_SURFACE_DIMENSION_UNKNOWN : maxDimension;
        if (resolved > MAX_SURFACE_DIMENSION_UNKNOWN) {
            Logger.d(
                    TAG,
                    "Max GL surface dimension: "
                            + resolved
                            + " (texture="
                            + maxTextureSize
                            + ", renderbuffer="
                            + maxRenderbufferSize
                            + ", viewport="
                            + viewportDims[0]
                            + "x"
                            + viewportDims[1]
                            + ")");
        }
        return resolved;
    }

    private static void logEglFailure(@NonNull String operation) {
        Logger.w(
                TAG,
                operation
                        + " failed with EGL error: 0x"
                        + Integer.toHexString(EGL14.eglGetError()));
    }

    private static int minPositive(int currentMin, int candidate) {
        return candidate > 0 ? Math.min(currentMin, candidate) : currentMin;
    }
}
