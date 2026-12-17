/*
 * Copyright (C) 2019 The Android Open Source Project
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

package androidx.camera.core;

import android.app.Application;
import android.os.Handler;
import android.util.Log;

import androidx.annotation.IntRange;
import androidx.annotation.OptIn;
import androidx.annotation.RestrictTo;
import androidx.annotation.RestrictTo.Scope;
import androidx.camera.core.impl.CameraDeviceSurfaceManager;
import androidx.camera.core.impl.CameraFactory;
import androidx.camera.core.impl.Config;
import androidx.camera.core.impl.MutableConfig;
import androidx.camera.core.impl.MutableOptionsBundle;
import androidx.camera.core.impl.OptionsBundle;
import androidx.camera.core.impl.QuirkSettings;
import androidx.camera.core.impl.UseCaseConfigFactory;
import androidx.camera.core.internal.TargetConfig;
import androidx.core.util.Preconditions;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.Executor;

/**
 * A configuration for adding implementation and user-specific behavior to CameraX.
 *
 * <p>{@link CameraXConfig} provides customizable options for camera provider instances that
 * persist for the lifetime of the provider.
 *
 * <p>An implementation of {@link CameraXConfig} can be provided by subclassing the
 * {@link Application} object and implementing {@link CameraXConfig.Provider}. Alternatively,
 * other methods configuration exist such as
 * {@link androidx.camera.lifecycle.ProcessCameraProvider#configureInstance(CameraXConfig)}.
 * {@linkplain androidx.camera.lifecycle.ProcessCameraProvider#getInstance(android.content.Context)
 * Examples} of how this is used can be found in the {@link androidx.camera.lifecycle} package.
 *
 * <p>Applications can create and use {@linkplain androidx.camera.camera2.Camera2Config the
 * implementation} of {@link CameraXConfig} provided in {@link androidx.camera.camera2}.
 *
 * @see androidx.camera.lifecycle.ProcessCameraProvider#configureInstance(CameraXConfig)
 * @see CameraXConfig.Builder
 */
@SuppressWarnings("HiddenSuperclass")
public final class CameraXConfig implements TargetConfig<CameraX> {

    /**
     * An interface which can be implemented to provide the configuration for CameraX.
     *
     * <p>When implemented by an {@link Application}, this can provide on-demand initialization
     * of CameraX.
     *
     * <p>{@linkplain
     * androidx.camera.lifecycle.ProcessCameraProvider#getInstance(android.content.Context)
     * Examples} of how this is used can be found in the {@link androidx.camera.lifecycle} package.
     */
    public interface Provider {
        /** Returns the configuration to use for initializing an instance of CameraX. */
        @NonNull CameraXConfig getCameraXConfig();
    }

    // Option Declarations:
    // *********************************************************************************************

    static final Option<CameraFactory.Provider> OPTION_CAMERA_FACTORY_PROVIDER =
            Option.create("camerax.core.appConfig.cameraFactoryProvider",
                    CameraFactory.Provider.class);
    static final Option<CameraDeviceSurfaceManager.Provider>
            OPTION_DEVICE_SURFACE_MANAGER_PROVIDER =
            Option.create(
                    "camerax.core.appConfig.deviceSurfaceManagerProvider",
                    CameraDeviceSurfaceManager.Provider.class);
    static final Option<UseCaseConfigFactory.Provider> OPTION_USECASE_CONFIG_FACTORY_PROVIDER =
            Option.create(
                    "camerax.core.appConfig.useCaseConfigFactoryProvider",
                    UseCaseConfigFactory.Provider.class);
    static final Option<Executor> OPTION_CAMERA_EXECUTOR =
            Option.create(
                    "camerax.core.appConfig.cameraExecutor",
                    Executor.class);
    static final Option<Handler> OPTION_SCHEDULER_HANDLER =
            Option.create(
                    "camerax.core.appConfig.schedulerHandler",
                    Handler.class);
    static final Option<Integer> OPTION_MIN_LOGGING_LEVEL =
            Option.create(
                    "camerax.core.appConfig.minimumLoggingLevel",
                    int.class);
    static final Option<CameraSelector> OPTION_AVAILABLE_CAMERAS_LIMITER =
            Option.create(
                    "camerax.core.appConfig.availableCamerasLimiter",
                    CameraSelector.class);

    static final Option<Long> OPTION_CAMERA_OPEN_RETRY_MAX_TIMEOUT_IN_MILLIS_WHILE_RESUMING =
            Option.create(
                    "camerax.core.appConfig.cameraOpenRetryMaxTimeoutInMillisWhileResuming",
                    long.class);

    @OptIn(markerClass = ExperimentalRetryPolicy.class)
    static final Option<RetryPolicy> OPTION_CAMERA_PROVIDER_INIT_RETRY_POLICY =
            Option.create(
                    "camerax.core.appConfig.cameraProviderInitRetryPolicy",
                    RetryPolicy.class);

    static final long DEFAULT_OPTION_CAMERA_OPEN_RETRY_MAX_TIMEOUT_IN_MILLIS_WHILE_RESUMING = -1L;

    static final Option<QuirkSettings> OPTION_QUIRK_SETTINGS =
            Option.create(
                    "camerax.core.appConfig.quirksSettings",
                    QuirkSettings.class);

    static final Option<Boolean> OPTION_REPEATING_STREAM_FORCED = Option.create(
            "camerax.core.appConfig.repeatingStreamForced", boolean.class);

    static final Option<Boolean> OPTION_PREVIEW_RESOLUTION_BYPASS_ENABLED = Option.create(
            "camerax.core.appConfig.previewResolutionBypassEnabled", boolean.class);

    static final Option<String> OPTION_EXTRA_SUPPORTED_SURFACE_COMBINATIONS = Option.create(
            "camerax.core.appConfig.extraSupportedSurfaceCombinations", String.class);

    // *********************************************************************************************

    private final OptionsBundle mConfig;

    CameraXConfig(OptionsBundle options) {
        mConfig = options;
    }

    /**
     * Returns the {@link CameraFactory} implementation for the application.
     *
     */
    @RestrictTo(Scope.LIBRARY_GROUP)
    public CameraFactory.@Nullable Provider getCameraFactoryProvider(
            CameraFactory.@Nullable Provider valueIfMissing) {
        return mConfig.retrieveOption(OPTION_CAMERA_FACTORY_PROVIDER, valueIfMissing);
    }

    /**
     * Returns the {@link CameraDeviceSurfaceManager} implementation for the application.
     *
     */
    @RestrictTo(Scope.LIBRARY_GROUP)
    public CameraDeviceSurfaceManager.@Nullable Provider getDeviceSurfaceManagerProvider(
            CameraDeviceSurfaceManager.@Nullable Provider valueIfMissing) {
        return mConfig.retrieveOption(OPTION_DEVICE_SURFACE_MANAGER_PROVIDER, valueIfMissing);
    }

    /**
     * Returns the {@link UseCaseConfigFactory} implementation for the application.
     *
     * <p>This factory should produce all default configurations for the application's use cases.
     *
     */
    @RestrictTo(Scope.LIBRARY_GROUP)
    public UseCaseConfigFactory.@Nullable Provider getUseCaseConfigFactoryProvider(
            UseCaseConfigFactory.@Nullable Provider valueIfMissing) {
        return mConfig.retrieveOption(OPTION_USECASE_CONFIG_FACTORY_PROVIDER, valueIfMissing);
    }

    /**
     * Returns the camera executor which CameraX will use to drive the camera stack.
     *
     * @see Builder#setCameraExecutor(Executor)
     */
    public @Nullable Executor getCameraExecutor(@Nullable Executor valueIfMissing) {
        return mConfig.retrieveOption(OPTION_CAMERA_EXECUTOR, valueIfMissing);
    }

    /**
     * Returns the scheduling handler that CameraX will use internally for scheduling future tasks.
     *
     * @see Builder#setSchedulerHandler(Handler)
     */
    public @Nullable Handler getSchedulerHandler(@Nullable Handler valueIfMissing) {
        return mConfig.retrieveOption(OPTION_SCHEDULER_HANDLER, valueIfMissing);
    }

    /**
     * Returns the minimum logging level to be used for CameraX logs.
     *
     * @see Builder#setMinimumLoggingLevel(int)
     */
    public int getMinimumLoggingLevel() {
        return mConfig.retrieveOption(OPTION_MIN_LOGGING_LEVEL, Logger.DEFAULT_MIN_LOG_LEVEL);
    }

    /**
     * Returns the {@link CameraSelector} used to determine the available cameras.
     *
     * @see Builder#setAvailableCamerasLimiter(CameraSelector)
     */
    public @Nullable CameraSelector getAvailableCamerasLimiter(
            @Nullable CameraSelector valueIfMissing) {
        return mConfig.retrieveOption(OPTION_AVAILABLE_CAMERAS_LIMITER, valueIfMissing);
    }

    /**
     * Returns the camera open retry maximum timeout in milliseconds when in active resuming mode.
     *
     * <p>If this value is not set, -1L will be returned by default.
     *
     * @see Builder#setCameraOpenRetryMaxTimeoutInMillisWhileResuming(long)
     */
    public long getCameraOpenRetryMaxTimeoutInMillisWhileResuming() {
        return mConfig.retrieveOption(OPTION_CAMERA_OPEN_RETRY_MAX_TIMEOUT_IN_MILLIS_WHILE_RESUMING,
                DEFAULT_OPTION_CAMERA_OPEN_RETRY_MAX_TIMEOUT_IN_MILLIS_WHILE_RESUMING);
    }

    /**
     * Retrieves the {@link RetryPolicy} for the {@link CameraProvider} initialization. This policy
     * determines whether to retry the {@link CameraProvider} initialization if it fails.
     *
     * @return The {@link RetryPolicy} to be used for the {@link CameraProvider} initialization. If
     *   not explicitly set, it defaults to {@link RetryPolicy#DEFAULT}.
     *
     * @see Builder#setCameraProviderInitRetryPolicy(RetryPolicy)
     */
    @ExperimentalRetryPolicy
    public @NonNull RetryPolicy getCameraProviderInitRetryPolicy() {
        return Objects.requireNonNull(
                mConfig.retrieveOption(OPTION_CAMERA_PROVIDER_INIT_RETRY_POLICY,
                        RetryPolicy.DEFAULT));
    }

    /**
     * Returns whether the internal repeating stream should be added.
     *
     * <p>If not set, default to {@code true}.
     *
     * @see Builder#setRepeatingStreamForced(boolean)
     */
    public boolean isRepeatingStreamForced() {
        return mConfig.retrieveOption(OPTION_REPEATING_STREAM_FORCED, true);
    }

    /**
     * Returns the quirk settings.
     *
     * <p>If this value is not set, a default quirk settings will be returned.
     *
     * @return the quirk settings.
     *
     * @see Builder#setQuirkSettings(QuirkSettings)
     */
    @RestrictTo(Scope.LIBRARY_GROUP)
    public @Nullable QuirkSettings getQuirkSettings() {
        return mConfig.retrieveOption(OPTION_QUIRK_SETTINGS, null);
    }

    /**
     * Returns whether the preview resolution restriction should be bypassed.
     */
    @RestrictTo(Scope.LIBRARY_GROUP)
    public boolean isPreviewResolutionBypassEnabled() {
        return mConfig.retrieveOption(OPTION_PREVIEW_RESOLUTION_BYPASS_ENABLED, false);
    }

    /**
     * Returns the formatted string of extra supported surface combinations.
     */
    @RestrictTo(Scope.LIBRARY_GROUP)
    public @Nullable String getExtraSupportedSurfaceCombinations() {
        return mConfig.retrieveOption(OPTION_EXTRA_SUPPORTED_SURFACE_COMBINATIONS, null);
    }

    @RestrictTo(Scope.LIBRARY_GROUP)
    @Override
    public @NonNull Config getConfig() {
        return mConfig;
    }

    /** A builder for generating {@link CameraXConfig} objects. */
    @SuppressWarnings({"ObjectToString", "HiddenSuperclass"})
    public static final class Builder
            implements TargetConfig.Builder<CameraX, CameraXConfig.Builder> {

        private final MutableOptionsBundle mMutableConfig;

        /**
         * Creates a new Builder object.
         *
         */
        @RestrictTo(Scope.LIBRARY_GROUP)
        public Builder() {
            this(MutableOptionsBundle.create());
        }

        private Builder(MutableOptionsBundle mutableConfig) {
            mMutableConfig = mutableConfig;

            Class<?> oldConfigClass =
                    mutableConfig.retrieveOption(TargetConfig.OPTION_TARGET_CLASS, null);
            if (oldConfigClass != null && !oldConfigClass.equals(CameraX.class)) {
                throw new IllegalArgumentException(
                        "Invalid target class configuration for "
                                + CameraXConfig.Builder.this
                                + ": "
                                + oldConfigClass);
            }

            setTargetClass(CameraX.class);
        }

        /**
         * Generates a Builder from another {@link CameraXConfig} object
         *
         * @param configuration An immutable configuration to pre-populate this builder.
         * @return The new Builder.
         */
        public static @NonNull Builder fromConfig(@NonNull CameraXConfig configuration) {
            return new Builder(MutableOptionsBundle.from(configuration));
        }

        /**
         * Sets the {@link CameraFactory} implementation for the application.
         *
         */
        @RestrictTo(Scope.LIBRARY_GROUP)
        public @NonNull Builder setCameraFactoryProvider(
                CameraFactory.@NonNull Provider cameraFactory) {
            getMutableConfig().insertOption(OPTION_CAMERA_FACTORY_PROVIDER, cameraFactory);
            return this;
        }

        /**
         * Sets the {@link CameraDeviceSurfaceManager} implementation for the application.
         *
         */
        @RestrictTo(Scope.LIBRARY_GROUP)
        public @NonNull Builder setDeviceSurfaceManagerProvider(
                CameraDeviceSurfaceManager.@NonNull Provider surfaceManagerProvider) {
            getMutableConfig().insertOption(OPTION_DEVICE_SURFACE_MANAGER_PROVIDER,
                    surfaceManagerProvider);
            return this;
        }

        /**
         * Sets the {@link UseCaseConfigFactory} implementation for the application.
         *
         * <p>This factory should produce all default configurations for the application's use
         * cases.
         *
         */
        @RestrictTo(Scope.LIBRARY_GROUP)
        public @NonNull Builder setUseCaseConfigFactoryProvider(
                UseCaseConfigFactory.@NonNull Provider configFactoryProvider) {
            getMutableConfig().insertOption(OPTION_USECASE_CONFIG_FACTORY_PROVIDER,
                    configFactoryProvider);
            return this;
        }

        /**
         * Sets an executor which CameraX will use to drive the camera stack.
         *
         * <p>This option can be used to override the default internal executor created by
         * CameraX, and will be used by the implementation to drive all cameras.
         *
         * <p>It is not necessary to set an executor for normal use, and should only be used in
         * applications with very specific threading requirements. If not set, CameraX will
         * create and use an optimized default internal executor.
         */
        public @NonNull Builder setCameraExecutor(@NonNull Executor executor) {
            getMutableConfig().insertOption(OPTION_CAMERA_EXECUTOR, executor);
            return this;
        }

        /**
         * Sets a handler that CameraX will use internally for scheduling future tasks.
         *
         * <p>This scheduler may also be used for legacy APIs which require a {@link Handler}. Tasks
         * that are scheduled with this handler will always be executed by the camera executor. No
         * business logic will be executed directly by this handler.
         *
         * <p>It is not necessary to set a scheduler handler for normal use, and should only be
         * used in applications with very specific threading requirements. If not set, CameraX
         * will create and use an optimized default internal handler.
         *
         * @see #setCameraExecutor(Executor)
         */
        public @NonNull Builder setSchedulerHandler(@NonNull Handler handler) {
            getMutableConfig().insertOption(OPTION_SCHEDULER_HANDLER, handler);
            return this;
        }

        /**
         * Sets the minimum logging level to be used for CameraX logs.
         * <p>
         * The logging level should be one of the following: {@link Log#DEBUG}, {@link Log#INFO},
         * {@link Log#WARN} or {@link Log#ERROR}.
         * <p>
         * When not specified, the default minimum logging level used inside CameraX is
         * {@link Log#DEBUG}.
         * <p>
         * For apps that want to reduce the logs produced by CameraX, set it to {@link Log#ERROR}
         * to avoid all logs except for error.
         *
         * @param logLevel The minimum logging level, which should be {@link Log#DEBUG},
         *                 {@link Log#INFO}, {@link Log#WARN} or {@link Log#ERROR}.
         * @return This {@link Builder} instance.
         */
        public @NonNull Builder setMinimumLoggingLevel(
                @IntRange(from = Log.DEBUG, to = Log.ERROR) int logLevel) {
            getMutableConfig().insertOption(OPTION_MIN_LOGGING_LEVEL, logLevel);
            return this;
        }

        /**
         * Sets a {@link CameraSelector} to determine the available cameras, thus defining which
         * cameras can be used in the application.
         *
         * <p>Only cameras selected by this {@link CameraSelector} can be used in the application.
         * If the application binds use cases with a {@link CameraSelector} that selects an
         * unavailable camera, an {@link IllegalArgumentException} will be thrown.
         *
         * <p>This configuration can help CameraX optimize the latency of CameraX initialization.
         * The tasks CameraX initialization performs include enumerating cameras, querying
         * camera characteristics and retrieving properties in preparation for resolution
         * determination. On some low end devices, these tasks could take a significant amount of
         * time. Using this method can avoid the initialization of unnecessary cameras and speed
         * up the time for camera start-up. For example, if the application uses only back facing
         * cameras, it can set this configuration with {@link CameraSelector#DEFAULT_BACK_CAMERA}
         * and then CameraX will avoid initializing front facing cameras to reduce the latency.
         */
        public @NonNull Builder setAvailableCamerasLimiter(
                @NonNull CameraSelector availableCameraSelector) {
            getMutableConfig().insertOption(OPTION_AVAILABLE_CAMERAS_LIMITER,
                    availableCameraSelector);
            return this;
        }

        /**
         * Sets the camera open retry maximum timeout in milliseconds. This is only needed when
         * users don't want to retry camera opening for a long time.
         *
         * <p>When {@link androidx.lifecycle.LifecycleOwner} is in {@code ON_RESUME} state, CameraX
         * will actively retry opening the camera periodically to resume, until there is
         * non-recoverable errors happening and then move to pending open state waiting for the next
         * camera available after timeout.
         *
         * <p>When in active resuming mode, it will periodically retry opening the
         * camera regardless of the camera availability.
         * Elapsed time <= 2 minutes -> retry once per 1 second.
         * Elapsed time 2 to 5 minutes -> retry once per 2 seconds.
         * Elapsed time > 5 minutes -> retry once per 4 seconds.
         * Retry will stop after 30 minutes.
         *
         * <p>When not in active resuming mode, the camera will be attempted to be opened every
         * 700ms for 10 seconds. This value cannot currently be changed.
         *
         * @param maxTimeoutInMillis The max timeout in milliseconds.
         * @return this builder.
         */
        public @NonNull Builder setCameraOpenRetryMaxTimeoutInMillisWhileResuming(
                long maxTimeoutInMillis) {
            getMutableConfig().insertOption(
                    OPTION_CAMERA_OPEN_RETRY_MAX_TIMEOUT_IN_MILLIS_WHILE_RESUMING,
                    maxTimeoutInMillis);
            return this;
        }

        /**
         * Sets the {@link RetryPolicy} for the {@link CameraProvider} initialization. This policy
         * determines whether to retry the {@link CameraProvider} initialization if it fails.
         *
         * <p>If not set, a default retry policy {@link RetryPolicy#DEFAULT} will be applied.
         *
         * @param retryPolicy The {@link RetryPolicy} to use for retrying the {@link CameraProvider}
         *                    initialization.
         * @return this builder.
         */
        @ExperimentalRetryPolicy
        public @NonNull Builder setCameraProviderInitRetryPolicy(@NonNull RetryPolicy retryPolicy) {
            getMutableConfig().insertOption(
                    OPTION_CAMERA_PROVIDER_INIT_RETRY_POLICY,
                    retryPolicy);
            return this;
        }

        /**
         * Sets whether to force a repeating stream to be added.
         *
         * <p>A repeating stream is required for handling certain camera controls such as focus
         * and metering. If there's no repeating stream added explicitly, CameraX will add one
         * internally by default, for example when a {@link ImageCapture} is the only bound use
         * case.
         *
         * <p>If {@code false} is passed to this method, CameraX will not add the repeating
         * stream internally and the controls that require a repeating stream, such as
         * {@link CameraControl#startFocusAndMetering(FocusMeteringAction)}, will throw an
         * exception when called. Disabling it can be useful if the extra stream is not supported
         * on the device.
         *
         * @param forced Whether the internal repeating stream should be added. Defaults to
         * {@code true} if not set.
         * @return this builder.
         */
        public @NonNull Builder setRepeatingStreamForced(boolean forced) {
            getMutableConfig().insertOption(OPTION_REPEATING_STREAM_FORCED, forced);
            return this;
        }

        /**
         * Sets the quirk settings.
         *
         * @param quirkSettings the quirk settings.
         * @return this builder.
         */
        @RestrictTo(Scope.LIBRARY_GROUP)
        public @NonNull Builder setQuirkSettings(@NonNull QuirkSettings quirkSettings) {
            getMutableConfig().insertOption(OPTION_QUIRK_SETTINGS, quirkSettings);
            return this;
        }

        /**
         * Sets whether to bypass the default 1080p preview resolution restriction.
         *
         * <p>By default, CameraX caps the {@link androidx.camera.core.Preview} resolution to 1080p
         * (1920x1080) or the device's screen resolution, whichever is smaller, to balance power
         * and performance.
         *
         * <p>Setting this to {@code true} allows the Preview use case to select resolutions higher
         * than 1080p, up to the maximum resolution supported by the camera and display. This is
         * intended for partner use cases that require high-resolution preview streams (e.g., when
         * the preview is also used for high-res image processing).
         *
         * @param bypassEnabled {@code true} to bypass the 1080p preview restriction, {@code false}
         *                      to retain the default behavior.
         * @return this builder.
         */
        @RestrictTo(Scope.LIBRARY_GROUP)
        public @NonNull Builder setPreviewResolutionBypassEnabled(boolean bypassEnabled) {
            getMutableConfig().insertOption(OPTION_PREVIEW_RESOLUTION_BYPASS_ENABLED,
                    bypassEnabled);
            return this;
        }

        /**
         * Sets the formatted string of extra supported surface combinations.
         *
         * <p>This allows partners to inject custom surface combinations that they know are
         * supported by specific camera hardware, even if the device's reported hardware level does
         * not officially guarantee them. This extends the combinations available during UseCase
         * resolution negotiation.
         *
         * <p><b>Format String Syntax:</b>
         * <ul>
         * <li>(Optional) A camera ID to apply the combination only to a specific camera. This
         * camera ID maps to the Camera2 ID (e.g., "0" or "1"). If specified, prefix the
         * combination with the camera ID followed by an equals sign {@code '='}. If not specified,
         * the combination applies to all cameras.</li>
         * <li>Each surface configuration consists of a format and a size separated by a colon
         * {@code ':'}.</li>
         * <li>Multiple surface configurations within a single combination are separated by a
         * comma {@code ','}.</li>
         * </ul>
         *
         * <p><b>Valid Formats:</b> {@code PRIV}, {@code YUV}, {@code JPEG}, {@code RAW}
         * <br><b>Valid Sizes:</b> {@code VGA}, {@code PREVIEW}, {@code RECORD}, {@code MAXIMUM},
         * etc.
         * (See {@code SurfaceConfig.ConfigType} and {@code SurfaceConfig.ConfigSize} for all
         * valid values).
         *
         * <p><b>Example:</b>
         * <p>To add support for a combination of a {@code MAXIMUM} resolution PRIV stream
         * (e.g., for high-res Preview) and a {@code MAXIMUM} resolution JPEG stream (for high-res
         * ImageCapture) to all cameras:
         * <pre>
         * builder.setExtraSupportedSurfaceCombinations("PRIV:MAXIMUM, JPEG:MAXIMUM");
         * </pre>
         *
         * <p>To add multiple combinations, optionally restricting one to a specific Camera2 ID
         * (e.g., Camera "0"):
         * <pre>
         * builder.setExtraSupportedSurfaceCombinations(
         *     "0=PRIV:PREVIEW, YUV:RECORD, JPEG:MAXIMUM", // Applies only to camera 0
         *     "PRIV:PREVIEW, JPEG:MAXIMUM"                // Applies to all cameras
         * );
         * </pre>
         *
         * @param combinations the formatted string(s) of extra supported surface combinations.
         * @return this builder.
         */
        @RestrictTo(Scope.LIBRARY_GROUP)
        public @NonNull Builder setExtraSupportedSurfaceCombinations(
                @NonNull String... combinations) {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < combinations.length; i++) {
                String combination = combinations[i];
                Preconditions.checkArgument(combination != null, "combination cannot be null");
                Preconditions.checkArgument(!combination.contains("|"),
                        "combination cannot contain reserved character '|'");
                if (combination.trim().isEmpty()) {
                    continue;
                }
                if (sb.length() > 0) {
                    sb.append(" | ");
                }
                sb.append(combination);
            }
            if (sb.length() > 0) {
                getMutableConfig().insertOption(OPTION_EXTRA_SUPPORTED_SURFACE_COMBINATIONS,
                        sb.toString());
            }
            return this;
        }

        @RestrictTo(Scope.LIBRARY_GROUP)
        public @NonNull MutableConfig getMutableConfig() {
            return mMutableConfig;
        }

        /**
         * Builds an immutable {@link CameraXConfig} from the current state.
         *
         * @return A {@link CameraXConfig} populated with the current state.
         */
        public @NonNull CameraXConfig build() {
            return new CameraXConfig(OptionsBundle.from(mMutableConfig));
        }

        // Implementations of TargetConfig.Builder default methods

        @RestrictTo(Scope.LIBRARY_GROUP)
        @Override
        public @NonNull Builder setTargetClass(@NonNull Class<CameraX> targetClass) {
            getMutableConfig().insertOption(OPTION_TARGET_CLASS, targetClass);

            // If no name is set yet, then generate a unique name
            if (null == getMutableConfig().retrieveOption(OPTION_TARGET_NAME, null)) {
                String targetName = targetClass.getCanonicalName() + "-" + UUID.randomUUID();
                setTargetName(targetName);
            }

            return this;
        }

        @RestrictTo(Scope.LIBRARY_GROUP)
        @Override
        public @NonNull Builder setTargetName(@NonNull String targetName) {
            getMutableConfig().insertOption(OPTION_TARGET_NAME, targetName);
            return this;
        }
    }
}
