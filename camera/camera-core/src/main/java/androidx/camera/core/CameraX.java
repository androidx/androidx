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

import static androidx.camera.core.CameraUnavailableException.CAMERA_ERROR;
import static androidx.camera.core.impl.CameraValidator.CameraIdListIncorrectException;

import android.app.Application;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Process;
import android.os.SystemClock;
import android.util.Log;
import android.util.SparseArray;

import androidx.annotation.AnyThread;
import androidx.annotation.GuardedBy;
import androidx.annotation.MainThread;
import androidx.annotation.OptIn;
import androidx.annotation.RestrictTo;
import androidx.annotation.RestrictTo.Scope;
import androidx.annotation.VisibleForTesting;
import androidx.arch.core.util.Function;
import androidx.camera.core.concurrent.CameraCoordinator;
import androidx.camera.core.impl.CameraDeviceSurfaceManager;
import androidx.camera.core.impl.CameraFactory;
import androidx.camera.core.impl.CameraInfoInternal;
import androidx.camera.core.impl.CameraInternal;
import androidx.camera.core.impl.CameraPresenceProvider;
import androidx.camera.core.impl.CameraProviderExecutionState;
import androidx.camera.core.impl.CameraRepository;
import androidx.camera.core.impl.CameraThreadConfig;
import androidx.camera.core.impl.CameraValidator;
import androidx.camera.core.impl.CameraXComponentInitializer;
import androidx.camera.core.impl.CameraXComponentInitializers;
import androidx.camera.core.impl.MetadataHolderService;
import androidx.camera.core.impl.QuirkSettings;
import androidx.camera.core.impl.QuirkSettingsHolder;
import androidx.camera.core.impl.QuirkSettingsLoader;
import androidx.camera.core.impl.UseCaseConfigFactory;
import androidx.camera.core.impl.utils.ContextUtil;
import androidx.camera.core.impl.utils.executor.CameraXExecutors;
import androidx.camera.core.impl.utils.futures.FutureCallback;
import androidx.camera.core.impl.utils.futures.Futures;
import androidx.camera.core.internal.StreamSpecsCalculator;
import androidx.camera.core.internal.StreamSpecsCalculatorImpl;
import androidx.concurrent.futures.CallbackToFutureAdapter;
import androidx.core.os.HandlerCompat;
import androidx.core.util.Preconditions;
import androidx.tracing.Trace;

import com.google.common.util.concurrent.ListenableFuture;

import kotlin.Lazy;
import kotlin.LazyKt;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Main interface for accessing CameraX library.
 *
 * <p>This is a singleton class responsible for managing the set of camera instances.
 *
 */
@OptIn(markerClass = ExperimentalRetryPolicy.class)
@MainThread
@RestrictTo(Scope.LIBRARY_GROUP)
public final class CameraX {
    private static final String TAG = "CameraX";
    private final Object mRetryToken = new Object();

    final CameraRepository mCameraRepository = new CameraRepository();
    private final Object mInitializeLock = new Object();

    private final CameraXConfig mCameraXConfig;

    private final Executor mCameraExecutor;
    private final ComponentInitializerExecutor mComponentInitializerExecutor;
    private final Handler mSchedulerHandler;
    private final @Nullable HandlerThread mSchedulerThread;
    private CameraFactory mCameraFactory;
    private CameraDeviceSurfaceManager mSurfaceManager;
    private UseCaseConfigFactory mDefaultConfigFactory;
    private StreamSpecsCalculator mStreamSpecsCalculator;
    private CameraUseCaseAdapterProvider mCameraUseCaseAdapterProvider;
    private final RetryPolicy mRetryPolicy;
    private final ListenableFuture<Void> mInitInternalFuture;
    // Completes once a started notification of the component initializers has finished. Shutdown
    // waits for it, so that the initializers don't use cameras that are shut down.
    @GuardedBy("mInitializeLock")
    private ListenableFuture<Void> mComponentInitializersNotifiedFuture =
            Futures.immediateFuture(null);
    private final CameraPresenceProvider mCameraPresenceProvider;
    private final Lazy<RotationProvider> mRotationProvider;

    @GuardedBy("mInitializeLock")
    private InternalInitState mInitState = InternalInitState.UNINITIALIZED;
    @GuardedBy("mInitializeLock")
    private ListenableFuture<Void> mShutdownInternalFuture = Futures.immediateFuture(null);
    @GuardedBy("mInitializeLock")
    private CallbackToFutureAdapter.@Nullable Completer<Void> mPendingRetryCompleter;
    private final Integer mMinLogLevel;

    private static final Object MIN_LOG_LEVEL_LOCK = new Object();
    @GuardedBy("MIN_LOG_LEVEL_LOCK")
    private static final SparseArray<Integer> sMinLogLevelReferenceCountMap = new SparseArray<>();

    @RestrictTo(Scope.LIBRARY_GROUP)
    public CameraX(@NonNull Context context, CameraXConfig.@Nullable Provider configProvider) {
        this(context, configProvider, new QuirkSettingsLoader());
    }

    @VisibleForTesting
    CameraX(@NonNull Context context, CameraXConfig.@Nullable Provider configProvider,
            @NonNull Function<Context, QuirkSettings> quirkSettingsLoader) {
        Context appContext = ContextUtil.getPersistentApplicationContext(context);
        if (configProvider != null) {
            mCameraXConfig = configProvider.getCameraXConfig();
        } else {
            // The original context should be used to retrieve the CameraXConfig. It is because the
            // ContextUtil#getPersistentApplicationContext() method not only retrieves the
            // application context, but also recreates the context with the originally contained
            // device id or attribution tag. The recreated Context instance's application context
            // might not be the Application object. This will cause the
            // "instanceof CameraXConfig.Provider" check to fail and miss the app's configurations.
            CameraXConfig.Provider provider = getConfigProvider(context);

            if (provider == null) {
                throw new IllegalStateException("CameraX is not configured properly. The most "
                        + "likely cause is you did not include a default implementation in your "
                        + "build such as 'camera-camera2'.");
            }

            mCameraXConfig = provider.getCameraXConfig();
        }
        // Update quirks settings as early as possible since device quirks are loaded statically.
        updateQuirkSettings(appContext, mCameraXConfig.getQuirkSettings(),
                quirkSettingsLoader);

        Executor executor = mCameraXConfig.getCameraExecutor(null);
        Handler schedulerHandler = mCameraXConfig.getSchedulerHandler(null);
        mCameraExecutor = executor == null ? new CameraExecutor() : executor;
        mComponentInitializerExecutor = new ComponentInitializerExecutor(executor);
        if (schedulerHandler == null) {
            mSchedulerThread = new HandlerThread(CameraXThreads.TAG + "scheduler",
                    Process.THREAD_PRIORITY_BACKGROUND);
            mSchedulerThread.start();
            mSchedulerHandler = HandlerCompat.createAsync(mSchedulerThread.getLooper());
        } else {
            mSchedulerThread = null;
            mSchedulerHandler = schedulerHandler;
        }

        // Retrieves the mini log level setting from config provider
        mMinLogLevel = mCameraXConfig.retrieveOption(CameraXConfig.OPTION_MIN_LOGGING_LEVEL, null);
        increaseMinLogLevelReference(mMinLogLevel);

        mRetryPolicy = new RetryPolicy.Builder(
                mCameraXConfig.getCameraProviderInitRetryPolicy()).build();
        mCameraPresenceProvider = new CameraPresenceProvider(mCameraExecutor,
                CameraXExecutors.newHandlerExecutor(mSchedulerHandler));

        mRotationProvider = LazyKt.lazy(() -> new RotationProvider(appContext));

        mInitInternalFuture = initInternal(appContext);
        // Initializers only do process-wide work, so they get the plain application context
        // without the caller's attribution tag or device ID.
        notifyComponentInitializersOnInitialized(context.getApplicationContext());
    }

    /**
     * Notifies the {@link androidx.camera.core.impl.CameraXComponentInitializer}s registered by
     * other CameraX artifacts once this instance has initialized successfully.
     *
     * <p>This runs on the camera executor, which already runs the initialization. Loading the
     * initializer classes by reflection shouldn't run on the caller's thread, but it's quick enough
     * for the camera executor.
     */
    private void notifyComponentInitializersOnInitialized(@NonNull Context appContext) {
        Futures.addCallback(mInitInternalFuture, new FutureCallback<Void>() {
            @Override
            public void onSuccess(@Nullable Void result) {
                // The notification is best-effort and runs on the camera executor, where an
                // uncaught exception would crash the app, so failures are only logged.
                AtomicReference<CallbackToFutureAdapter.Completer<Void>> notifiedCompleter =
                        new AtomicReference<>();
                try {
                    List<CameraInfoInternal> cameraInfos = new ArrayList<>();
                    // Check the state and read the cameras together, so that the cameras are
                    // those of an instance that hasn't started to shut down.
                    synchronized (mInitializeLock) {
                        // CameraX may have been shut down before this callback runs. Shutdown
                        // doesn't wait for this callback to start, since the camera executor may
                        // be blocked by the caller of shutdown, e.g. in tests.
                        if (mInitState != InternalInitState.INITIALIZED) {
                            return;
                        }
                        for (CameraInternal camera : mCameraRepository.getCameras()) {
                            cameraInfos.add(camera.getCameraInfoInternal());
                        }
                        mComponentInitializersNotifiedFuture = CallbackToFutureAdapter.getFuture(
                                completer -> {
                                    notifiedCompleter.set(completer);
                                    return "CameraX notifyComponentInitializers";
                                });
                    }
                    // Initializers run outside the lock since they are external code.
                    CameraXComponentInitializers.notifyCameraXInitialized(
                            new CameraXComponentInitializer.InitializationInfo(appContext,
                                    Collections.unmodifiableList(cameraInfos),
                                    mComponentInitializerExecutor));
                } catch (RuntimeException | LinkageError e) {
                    Logger.w(TAG, "Failed to notify the component initializers.", e);
                } finally {
                    CallbackToFutureAdapter.Completer<Void> completer = notifiedCompleter.get();
                    if (completer != null) {
                        completer.set(null);
                    }
                }
            }

            @Override
            public void onFailure(@NonNull Throwable t) {
                // Initializers only run after a successful initialization.
            }
        }, mCameraExecutor);
    }

    /**
     * Returns the {@link CameraFactory} instance.
     *
     * @throws IllegalStateException if the {@link CameraFactory} has not been set, due to being
     *                               uninitialized.
     */
    @RestrictTo(Scope.LIBRARY_GROUP)
    public @NonNull CameraFactory getCameraFactory() {
        if (mCameraFactory == null) {
            throw new IllegalStateException("CameraX not initialized yet.");
        }

        return mCameraFactory;
    }

    @SuppressWarnings("deprecation")
    private static CameraXConfig.@Nullable Provider getConfigProvider(@NonNull Context context) {
        CameraXConfig.Provider configProvider = null;
        Application application = ContextUtil.getApplication(context);
        if (application instanceof CameraXConfig.Provider) {
            // Application is a CameraXConfig.Provider, use this directly
            configProvider = (CameraXConfig.Provider) application;
        } else {
            // Try to retrieve the CameraXConfig.Provider through meta-data provided by
            // implementation library.
            try {
                Context appContext = ContextUtil.getPersistentApplicationContext(context);
                ServiceInfo serviceInfo = appContext.getPackageManager().getServiceInfo(
                        new ComponentName(appContext, MetadataHolderService.class),
                        PackageManager.GET_META_DATA | PackageManager.MATCH_DISABLED_COMPONENTS);

                String defaultProviderClassName = null;
                if (serviceInfo.metaData != null) {
                    defaultProviderClassName = serviceInfo.metaData.getString(
                            "androidx.camera.core.impl.MetadataHolderService"
                                    + ".DEFAULT_CONFIG_PROVIDER");
                }
                if (defaultProviderClassName == null) {
                    Logger.e(TAG,
                            "No default CameraXConfig.Provider specified in meta-data. The most "
                                    + "likely cause is you did not include a default "
                                    + "implementation in your build such as 'camera-camera2'.");
                    return null;
                }
                Class<?> providerClass =
                        Class.forName(defaultProviderClassName);
                configProvider = (CameraXConfig.Provider) providerClass
                        .getDeclaredConstructor()
                        .newInstance();
            } catch (PackageManager.NameNotFoundException
                    | ClassNotFoundException
                    | InstantiationException
                    | InvocationTargetException
                    | NoSuchMethodException
                    | IllegalAccessException
                    | NullPointerException e) {
                Logger.e(TAG, "Failed to retrieve default CameraXConfig.Provider from "
                        + "meta-data", e);
            }
        }

        return configProvider;
    }

    /**
     * Updates the global {@link QuirkSettings} instance based on provided settings or
     * application metadata.
     *
     * <p>This method determines the source of the quirk settings to be used:
     *
     * <ol>
     *   <li>If `cameraXConfigQuirkSettings` is not null, those settings are used directly.</li>
     *   <li>Otherwise, if the application's meta-data contains quirk settings, those are loaded
     *       using {@link QuirkSettingsLoader}.</li>
     *   <li>If neither of the above is available, the default {@link QuirkSettings} are used.</li>
     * </ol>
     *
     * <p>The determined quirk settings are then set as the global instance in
     * {@link QuirkSettingsHolder}.
     *
     * @param appContext                 The application context used for loading quirk settings
     *                                   from app metadata.
     * @param cameraXConfigQuirkSettings Quirk settings provided through the CameraX configuration,
     *                                   or null if not available.
     * @param quirkSettingsLoader        Typically a {@link QuirkSettingsLoader} instance to load
     *                                   settings from context. In unit tests, this may be an
     *                                   fake implementation.
     */
    private static void updateQuirkSettings(@NonNull Context appContext,
            @Nullable QuirkSettings cameraXConfigQuirkSettings,
            @NonNull Function<Context, QuirkSettings> quirkSettingsLoader) {
        QuirkSettings quirkSettings;
        if (cameraXConfigQuirkSettings != null) {
            quirkSettings = cameraXConfigQuirkSettings;
            Logger.d(TAG, "QuirkSettings from CameraXConfig: " + quirkSettings);
        } else {
            quirkSettings = quirkSettingsLoader.apply(appContext);
            Logger.d(TAG, "QuirkSettings from app metadata: " + quirkSettings);
        }
        if (quirkSettings == null) {
            quirkSettings = QuirkSettingsHolder.DEFAULT;
            Logger.d(TAG, "QuirkSettings by default: " + quirkSettings);
        }
        QuirkSettingsHolder.instance().set(quirkSettings);
    }

    /**
     * Returns the {@link CameraDeviceSurfaceManager} instance.
     *
     * @throws IllegalStateException if the {@link CameraDeviceSurfaceManager} has not been set, due
     *                               to being uninitialized.
     */
    @RestrictTo(Scope.LIBRARY_GROUP)
    public @NonNull CameraDeviceSurfaceManager getCameraDeviceSurfaceManager() {
        if (mSurfaceManager == null) {
            throw new IllegalStateException("CameraX not initialized yet.");
        }

        return mSurfaceManager;
    }

    /**
     * Returns the {@link CameraUseCaseAdapterProvider} instance.
     *
     * @throws IllegalStateException if the {@link CameraUseCaseAdapterProvider} has not been
     *                               set, due to being uninitialized.
     */
    public @NonNull CameraUseCaseAdapterProvider getCameraUseCaseAdapterProvider() {
        if (mCameraUseCaseAdapterProvider == null) {
            throw new IllegalStateException("CameraX not initialized yet.");
        }

        return mCameraUseCaseAdapterProvider;
    }

    /**
     * Returns the {@link Executor} explicitly configured via
     * {@link CameraXConfig.Builder#setCameraExecutor(Executor)}, or {@code null} if none was set.
     */
    @AnyThread
    @RestrictTo(Scope.LIBRARY_GROUP)
    public @Nullable Executor getConfiguredCameraExecutor() {
        return mCameraXConfig.getCameraExecutor(null);
    }

    /**
     * Returns the {@link CameraRepository} instance.
     *
     */
    @RestrictTo(Scope.LIBRARY_GROUP)
    public @NonNull CameraRepository getCameraRepository() {
        return mCameraRepository;
    }

    /**
     * Returns the {@link UseCaseConfigFactory} instance.
     *
     */
    @RestrictTo(Scope.LIBRARY_GROUP)
    public @NonNull UseCaseConfigFactory getDefaultConfigFactory() {
        if (mDefaultConfigFactory == null) {
            throw new IllegalStateException("CameraX not initialized yet.");
        }

        return mDefaultConfigFactory;
    }

    /**
     * Returns the {@link StreamSpecsCalculator} instance.
     *
     */
    @RestrictTo(Scope.LIBRARY_GROUP)
    public @NonNull StreamSpecsCalculator getStreamSpecsCalculator() {
        if (mStreamSpecsCalculator == null) {
            throw new IllegalStateException("CameraX not initialized yet.");
        }

        return mStreamSpecsCalculator;
    }

    /**
     * Returns the initialize future.
     *
     */
    @RestrictTo(Scope.LIBRARY_GROUP)
    public @NonNull ListenableFuture<Void> getInitializeFuture() {
        return Futures.nonCancellationPropagating(mInitInternalFuture);
    }

    /**
     * Returns the shutdown future.
     *
     */
    @RestrictTo(Scope.LIBRARY_GROUP)
    public @NonNull ListenableFuture<Void> shutdown() {
        return shutdownInternal();
    }

    private ListenableFuture<Void> initInternal(@NonNull Context appContext) {
        synchronized (mInitializeLock) {
            Preconditions.checkState(mInitState == InternalInitState.UNINITIALIZED,
                    "CameraX.initInternal() should only be called once per instance");
            mInitState = InternalInitState.INITIALIZING;
            return CallbackToFutureAdapter.getFuture(
                    completer -> {
                        initAndRetryRecursively(mCameraExecutor, SystemClock.elapsedRealtime(), 1,
                                appContext, completer);
                        return "CameraX initInternal";
                    });
        }
    }

    @RestrictTo(Scope.LIBRARY_GROUP)
    public @NonNull CameraPresenceProvider getCameraAvailabilityProvider() {
        return mCameraPresenceProvider;
    }

    /**
     * Returns the {@link RotationProvider} instance.
     *
     * <p>The {@link RotationProvider} provides the current rotation of the device. This is
     * used by use cases to set the target rotation.
     *
     * @return The {@link RotationProvider} instance.
     */
    @RestrictTo(Scope.LIBRARY_GROUP)
    public @NonNull RotationProvider getRotationProvider() {
        return mRotationProvider.getValue();
    }

    /**
     * Initializes camera stack on the given thread and retry recursively until timeout.
     */
    private void initAndRetryRecursively(
            @NonNull Executor cameraExecutor,
            long startMs,
            int attemptCount,
            @NonNull Context appContext,
            CallbackToFutureAdapter.@NonNull Completer<Void> completer) {
        synchronized (mInitializeLock) {
            mPendingRetryCompleter = null;
            if (mInitState == InternalInitState.SHUTDOWN) {
                return;
            }
        }
        cameraExecutor.execute(() -> {
            Trace.beginSection("CX:initAndRetryRecursively");
            try {
                boolean shutdownBeforeAttempt = false;
                synchronized (mInitializeLock) {
                    if (mInitState == InternalInitState.SHUTDOWN) {
                        shutdownBeforeAttempt = true;
                    }
                }
                if (shutdownBeforeAttempt) {
                    completer.setException(createShutdownException());
                    return;
                }
                CameraFactory.Provider cameraFactoryProvider =
                        mCameraXConfig.getCameraFactoryProvider(null);
                if (cameraFactoryProvider == null) {
                    throw new InitializationException(new IllegalArgumentException(
                            "Invalid app configuration provided. Missing "
                                    + "CameraFactory."));
                }

                CameraThreadConfig cameraThreadConfig = CameraThreadConfig.create(mCameraExecutor,
                        mSchedulerHandler);

                CameraSelector availableCamerasLimiter =
                        mCameraXConfig.getAvailableCamerasLimiter(null);
                CameraValidator cameraValidator =
                        CameraValidator.create(appContext, availableCamerasLimiter);
                long cameraOpenRetryMaxTimeoutInMillis =
                        mCameraXConfig.getCameraOpenRetryMaxTimeoutInMillisWhileResuming();

                UseCaseConfigFactory.Provider configFactoryProvider =
                        mCameraXConfig.getUseCaseConfigFactoryProvider(null);
                if (configFactoryProvider == null) {
                    throw new InitializationException(new IllegalArgumentException(
                            "Invalid app configuration provided. Missing "
                                    + "UseCaseConfigFactory."));
                }

                mDefaultConfigFactory = configFactoryProvider.newInstance(appContext,
                        mCameraXConfig.isPreviewResolutionBypassEnabled());

                mStreamSpecsCalculator = new StreamSpecsCalculatorImpl(mDefaultConfigFactory, null);

                mCameraFactory = cameraFactoryProvider.newInstance(appContext,
                        cameraThreadConfig,
                        availableCamerasLimiter,
                        cameraOpenRetryMaxTimeoutInMillis,
                        mCameraXConfig,
                        mStreamSpecsCalculator);
                CameraDeviceSurfaceManager.Provider surfaceManagerProvider =
                        mCameraXConfig.getDeviceSurfaceManagerProvider(null);
                if (surfaceManagerProvider == null) {
                    throw new InitializationException(new IllegalArgumentException(
                            "Invalid app configuration provided. Missing "
                                    + "CameraDeviceSurfaceManager."));
                }
                mSurfaceManager = surfaceManagerProvider.newInstance(appContext,
                        mCameraFactory.getCameraManager(),
                        mCameraFactory.getAvailableCameraIds(),
                        mCameraXConfig.getExtraSupportedSurfaceCombinations());
                mStreamSpecsCalculator.setCameraDeviceSurfaceManager(mSurfaceManager);

                if (cameraExecutor instanceof CameraExecutor) {
                    CameraExecutor executor = (CameraExecutor) cameraExecutor;
                    executor.init(mCameraFactory);
                }

                // Initialize the Repository with the Factory
                mCameraRepository.init(mCameraFactory);

                // Initialize the Coordinator with the Repository
                CameraCoordinator cameraCoordinator = mCameraFactory.getCameraCoordinator();
                cameraCoordinator.init(mCameraRepository);

                // Prepare CameraUseCaseAdapterProvider
                mCameraUseCaseAdapterProvider = new CameraUseCaseAdapterProviderImpl(
                        mCameraRepository,
                        cameraCoordinator,
                        mDefaultConfigFactory,
                        mStreamSpecsCalculator);
                for (CameraInternal camera : mCameraRepository.getCameras()) {
                    camera.getCameraInfoInternal().setCameraUseCaseAdapterProvider(
                            mCameraUseCaseAdapterProvider);
                }

                mCameraPresenceProvider.startup(cameraValidator, mCameraFactory, mCameraRepository);
                mCameraPresenceProvider.addDependentInternalListener(mSurfaceManager);
                mCameraPresenceProvider.addDependentInternalListener(
                        mCameraFactory.getCameraCoordinator());

                // Please ensure only validate the camera at the last of the initialization.
                cameraValidator.validateOnFirstInit(mCameraRepository);

                // Set completer to null if the init was successful.
                if (attemptCount > 1) {
                    // Reset execution trace status on success
                    traceExecutionState(null);
                }
                if (setStateToInitialized()) {
                    completer.set(null);
                } else {
                    completer.setException(createShutdownException());
                }
            } catch (CameraIdListIncorrectException | InitializationException
                     | RuntimeException e) {
                RetryPolicy.ExecutionState executionState =
                        new CameraProviderExecutionState(startMs, attemptCount, e);
                RetryPolicy.RetryConfig retryConfig = mRetryPolicy.onRetryDecisionRequested(
                        executionState);
                traceExecutionState(executionState);
                boolean willRetry = retryConfig.shouldRetry() && attemptCount < Integer.MAX_VALUE;
                boolean completeWithoutFailure =
                        !willRetry && retryConfig.shouldCompleteWithoutFailure();
                if (!completeWithoutFailure) {
                    // Shut down presence monitoring before exposing retry/failure state or
                    // resolving the init completer so concurrent shutdownInternal() teardown
                    // cannot race with a delayed mCameraPresenceProvider.shutdown() call.
                    mCameraPresenceProvider.shutdown();
                }
                boolean shutdownDuringFailure = false;
                synchronized (mInitializeLock) {
                    if (mInitState == InternalInitState.SHUTDOWN) {
                        shutdownDuringFailure = true;
                    } else if (willRetry) {
                        mPendingRetryCompleter = completer;
                        HandlerCompat.postDelayed(mSchedulerHandler, () -> initAndRetryRecursively(
                                cameraExecutor, startMs, attemptCount + 1, appContext,
                                completer), mRetryToken, retryConfig.getRetryDelayInMillis());
                    } else if (completeWithoutFailure) {
                        mInitState = InternalInitState.INITIALIZED;
                    } else {
                        mInitState = InternalInitState.INITIALIZING_ERROR;
                    }
                }
                if (shutdownDuringFailure) {
                    completer.setException(createShutdownException());
                    return;
                }
                if (willRetry) {
                    Logger.w(TAG, "Retry init. Start time " + startMs + " current time "
                            + SystemClock.elapsedRealtime(), e);
                    return;
                }
                if (completeWithoutFailure) {
                    // Ignoring camera failure for compatibility reasons. Initialization will
                    // be marked as complete, but some camera features might be unavailable.
                    completer.set(null);
                } else if (e instanceof CameraIdListIncorrectException) {
                    String message = "Device reporting less cameras than anticipated. On real"
                            + " devices: Retrying initialization might resolve temporary "
                            + "camera errors. On emulators: Ensure virtual camera "
                            + "configuration matches supported camera features as reported by"
                            + " PackageManager#hasSystemFeature. Available cameras: "
                            + ((CameraIdListIncorrectException) e).getAvailableCameraCount();
                    Logger.e(TAG, message, e);
                    completer.setException(new InitializationException(
                            new CameraUnavailableException(CAMERA_ERROR, message)));
                } else if (e instanceof InitializationException) {
                    completer.setException(e);
                } else {
                    // For any unexpected RuntimeException, catch it instead of crashing.
                    completer.setException(new InitializationException(e));
                }
            } finally {
                Trace.endSection();
            }
        });
    }

    private boolean setStateToInitialized() {
        synchronized (mInitializeLock) {
            if (mInitState == InternalInitState.SHUTDOWN) {
                return false;
            }
            mInitState = InternalInitState.INITIALIZED;
            return true;
        }
    }

    private static @NonNull InitializationException createShutdownException() {
        return new InitializationException(
                new IllegalStateException("CameraX is shutting down."));
    }

    private @NonNull ListenableFuture<Void> shutdownInternal() {
        CallbackToFutureAdapter.Completer<Void> initCompleterToFail = null;
        ListenableFuture<Void> shutdownFuture;
        synchronized (mInitializeLock) {
            switch (mInitState) {
                case UNINITIALIZED:
                    mInitState = InternalInitState.SHUTDOWN;
                    // No initializer has run, so the executor has no thread and this future is
                    // already complete.
                    return mComponentInitializerExecutor.shutdown();

                case INITIALIZING:
                    mSchedulerHandler.removeCallbacksAndMessages(mRetryToken);
                    initCompleterToFail = mPendingRetryCompleter;
                    mPendingRetryCompleter = null;
                    // Fall through
                case INITIALIZING_ERROR:
                case INITIALIZED:
                    mInitState = InternalInitState.SHUTDOWN;
                    decreaseMinLogLevelReference(mMinLogLevel);
                    // Stop the component initializers' background work right away: new tasks are
                    // rejected from now on. The cameras are shut down once a started notification
                    // has finished, so that it doesn't read the cameras while they're shut down.
                    // Tasks that already run aren't waited for before that, since they may finish
                    // on a thread that has to post to a camera executor that the caller of
                    // shutdown blocks, e.g. in tests. They only read camera info and stop at their
                    // next step, and the shutdown completes once they have finished.
                    ListenableFuture<Void> componentInitializersNotified =
                            mComponentInitializersNotifiedFuture;
                    ListenableFuture<Void> componentInitializersStopped =
                            mComponentInitializerExecutor.shutdown();
                    mShutdownInternalFuture = CallbackToFutureAdapter.getFuture(
                            completer -> {
                                ListenableFuture<List<Void>> initAndNotificationDone =
                                        Futures.successfulAsList(Arrays.asList(
                                                mInitInternalFuture,
                                                componentInitializersNotified));
                                initAndNotificationDone.addListener(
                                        () -> executeShutdownTask(() -> {
                                    mCameraPresenceProvider.shutdown();
                                    if (mRotationProvider.isInitialized()) {
                                        mRotationProvider.getValue().shutdown();
                                    }
                                    ListenableFuture<Void> future = mCameraRepository.deinit();

                                    // Deinit camera executor at last to avoid
                                    // RejectExecutionException.
                                    future.addListener(() -> executeShutdownTask(() -> {
                                        if (mCameraFactory != null) {
                                            mCameraFactory.shutdown();
                                        }

                                        // Ensure we shutdown the camera executor before
                                        // exiting the scheduler thread
                                        if (mCameraExecutor instanceof CameraExecutor) {
                                            CameraExecutor executor =
                                                    (CameraExecutor) mCameraExecutor;
                                            executor.deinit();
                                        }
                                        if (mSchedulerThread != null) {
                                            mSchedulerThread.quit();
                                        }
                                        componentInitializersStopped.addListener(
                                                () -> completer.set(null),
                                                CameraXExecutors.directExecutor());
                                    }), CameraXExecutors.directExecutor());
                                }), CameraXExecutors.directExecutor());
                                return "CameraX shutdownInternal";
                            }
                    );
                    // Fall through
                case SHUTDOWN:
                    break;
            }
            // Already shutdown. Return the shutdown future.
            shutdownFuture = mShutdownInternalFuture;
        }
        if (initCompleterToFail != null) {
            initCompleterToFail.setException(createShutdownException());
        }
        return shutdownFuture;
    }

    private void executeShutdownTask(@NonNull Runnable task) {
        AtomicBoolean started = new AtomicBoolean(false);
        Runnable guardedTask = () -> {
            started.set(true);
            task.run();
        };
        try {
            mCameraExecutor.execute(guardedTask);
        } catch (RejectedExecutionException e) {
            if (started.get()) {
                throw e;
            }
            Logger.w(TAG, "Camera executor rejected shutdown task; falling back to I/O executor.",
                    e);
            CameraXExecutors.ioExecutor().execute(task);
        }
    }

    /**
     * Returns whether the instance is in InternalInitState.INITIALIZED state.
     */
    boolean isInitialized() {
        synchronized (mInitializeLock) {
            return mInitState == InternalInitState.INITIALIZED;
        }
    }

    private static void increaseMinLogLevelReference(@Nullable Integer minLogLevel) {
        synchronized (MIN_LOG_LEVEL_LOCK) {
            if (minLogLevel == null) {
                return;
            }

            Preconditions.checkArgumentInRange(minLogLevel, Log.DEBUG, Log.ERROR, "minLogLevel");

            int refCount = 1;
            // Retrieves the value from the map and plus one if there has been some other
            // instance refers to the same minimum log level.
            if (sMinLogLevelReferenceCountMap.get(minLogLevel) != null) {
                refCount = sMinLogLevelReferenceCountMap.get(minLogLevel) + 1;
            }
            sMinLogLevelReferenceCountMap.put(minLogLevel, refCount);
            updateOrResetMinLogLevel();
        }
    }

    private static void decreaseMinLogLevelReference(@Nullable Integer minLogLevel) {
        synchronized (MIN_LOG_LEVEL_LOCK) {
            if (minLogLevel == null) {
                return;
            }

            int refCount = sMinLogLevelReferenceCountMap.get(minLogLevel) - 1;

            if (refCount == 0) {
                // Removes the entry if reference count becomes zero.
                sMinLogLevelReferenceCountMap.remove(minLogLevel);
            } else {
                // Update the value if it is still referred by other instance.
                sMinLogLevelReferenceCountMap.put(minLogLevel, refCount);
            }
            updateOrResetMinLogLevel();
        }
    }

    @GuardedBy("MIN_LOG_LEVEL_LOCK")
    private static void updateOrResetMinLogLevel() {
        // Resets the minimum log level if there has been no instances refer to any minimum
        // log level setting.
        if (sMinLogLevelReferenceCountMap.size() == 0) {
            Logger.resetMinLogLevel();
            return;
        }

        // If the HashMap is not empty, find the minimum log level from the map and update it
        // to Logger.
        if (sMinLogLevelReferenceCountMap.get(Log.DEBUG) != null) {
            Logger.setMinLogLevel(Log.DEBUG);
        } else if (sMinLogLevelReferenceCountMap.get(Log.INFO) != null) {
            Logger.setMinLogLevel(Log.INFO);
        } else if (sMinLogLevelReferenceCountMap.get(Log.WARN) != null) {
            Logger.setMinLogLevel(Log.WARN);
        } else if (sMinLogLevelReferenceCountMap.get(Log.ERROR) != null) {
            Logger.setMinLogLevel(Log.ERROR);
        }
    }

    /** Internal initialization state. */
    private enum InternalInitState {
        /** The CameraX instance has not yet been initialized. */
        UNINITIALIZED,

        /** The CameraX instance is initializing. */
        INITIALIZING,

        /** The CameraX instance encounters error when initializing. */
        INITIALIZING_ERROR,

        /** The CameraX instance has been initialized. */
        INITIALIZED,

        /**
         * The CameraX instance has been shutdown.
         *
         * <p>Once the CameraX instance has been shutdown, it can't be used or re-initialized.
         */
        SHUTDOWN
    }

    private void traceExecutionState(RetryPolicy.@Nullable ExecutionState state) {
        if (Trace.isEnabled()) {
            int status = state != null ? state.getStatus() : -1;
            Trace.setCounter("CX:CameraProvider-RetryStatus", status);
        }
    }
}
