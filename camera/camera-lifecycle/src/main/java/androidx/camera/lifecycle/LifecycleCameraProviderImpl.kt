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

package androidx.camera.lifecycle

import android.content.Context
import android.content.pm.PackageManager.FEATURE_CAMERA_CONCURRENT
import androidx.annotation.GuardedBy
import androidx.annotation.MainThread
import androidx.annotation.OptIn as JavaOptIn
import androidx.annotation.RestrictTo
import androidx.annotation.VisibleForTesting
import androidx.camera.core.Camera
import androidx.camera.core.CameraIdentifier
import androidx.camera.core.CameraInfo
import androidx.camera.core.CameraInfoUnavailableException
import androidx.camera.core.CameraPresenceListener
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraX
import androidx.camera.core.CameraXConfig
import androidx.camera.core.CompositionSettings
import androidx.camera.core.ConcurrentCamera
import androidx.camera.core.ConcurrentCamera.SingleCameraConfig
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.InitializationException
import androidx.camera.core.LegacySessionConfig
import androidx.camera.core.Preview
import androidx.camera.core.SessionConfig
import androidx.camera.core.UseCase
import androidx.camera.core.UseCaseGroup
import androidx.camera.core.ViewPort
import androidx.camera.core.concurrent.CameraCoordinator.CAMERA_OPERATING_MODE_CONCURRENT
import androidx.camera.core.concurrent.CameraCoordinator.CAMERA_OPERATING_MODE_SINGLE
import androidx.camera.core.concurrent.CameraCoordinator.CAMERA_OPERATING_MODE_UNSPECIFIED
import androidx.camera.core.concurrent.CameraCoordinator.CameraOperatingMode
import androidx.camera.core.impl.AdapterCameraInfo
import androidx.camera.core.impl.CameraConfig
import androidx.camera.core.impl.CameraConfigProviderFilter
import androidx.camera.core.impl.CameraConfigs
import androidx.camera.core.impl.CameraInfoInternal
import androidx.camera.core.impl.CameraInternal
import androidx.camera.core.impl.UseCaseConfig
import androidx.camera.core.impl.UseCaseConfigFactory.CaptureType
import androidx.camera.core.impl.utils.ContextUtil
import androidx.camera.core.impl.utils.Threads
import androidx.camera.core.impl.utils.executor.CameraXExecutors
import androidx.camera.core.impl.utils.futures.FutureCallback
import androidx.camera.core.impl.utils.futures.FutureChain
import androidx.camera.core.impl.utils.futures.Futures
import androidx.concurrent.futures.CallbackToFutureAdapter
import androidx.core.util.Preconditions
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.tracing.trace
import com.google.common.util.concurrent.ListenableFuture
import java.util.Collections
import java.util.Objects
import java.util.concurrent.Executor

/** Implementation of the [LifecycleCameraProvider] interface. */
@JavaOptIn(ExperimentalCameraProviderConfiguration::class)
internal class LifecycleCameraProviderImpl : LifecycleCameraProvider, CameraPresenceListener {
    private val lock = Any()
    @VisibleForTesting
    @GuardedBy("lock")
    internal var cameraXConfigProvider: CameraXConfig.Provider? = null
    @GuardedBy("lock") private var cameraXInitializeFuture: ListenableFuture<Void>? = null
    @GuardedBy("lock") private var cameraXShutdownFuture = Futures.immediateFuture<Void>(null)
    /**
     * Non-cancellation-propagating view of [cameraXShutdownFuture] returned by [shutdownAsync], so
     * that a caller cancelling it cannot cancel the shutdown that the next [initAsync] waits on.
     */
    @GuardedBy("lock") private var exposedShutdownFuture = cameraXShutdownFuture
    @Volatile private var cameraX: CameraX? = null
    @GuardedBy("lock") private var pendingCameraX: CameraX? = null
    private val isInitialized
        get() = cameraX != null

    private var lifecycleCameraRepository: LifecycleCameraRepository? = null
    @Volatile @VisibleForTesting internal var context: Context? = null
    @GuardedBy("mLock")
    private val cameraInfoMap: MutableMap<CameraIdentifier, AdapterCameraInfo> = HashMap()
    private val lifecycleCameraKeys = HashSet<LifecycleCameraRepository.Key>()

    private fun requireCameraX(): CameraX = checkNotNull(cameraX) { "CameraX is not initialized." }

    private fun requireContext(): Context = checkNotNull(context) { "CameraX is not initialized." }

    internal fun initAsync(
        context: Context,
        cameraXConfig: CameraXConfig? = null,
    ): ListenableFuture<Void> {
        synchronized(lock) {
            lifecycleCameraRepository =
                LifecycleCameraRepositories.getInstance(ContextUtil.getDeviceId(context))
            cameraXInitializeFuture?.let {
                return Futures.nonCancellationPropagating(it)
            }
            cameraXConfig?.let { configure(it) }
            val cameraX = CameraX(context, cameraXConfigProvider)
            pendingCameraX = cameraX

            val initFuture: ListenableFuture<Void> =
                FutureChain.from(Futures.transformAsyncOnCompletion(cameraXShutdownFuture))
                    .transformAsync({ cameraX.initializeFuture }, CameraXExecutors.directExecutor())
                    .transformAsync(
                        { void: Void? ->
                            synchronized(lock) {
                                if (pendingCameraX === cameraX) {
                                    pendingCameraX = null
                                    this@LifecycleCameraProviderImpl.initInternal(
                                        cameraX,
                                        ContextUtil.getPersistentApplicationContext(context),
                                    )
                                    Futures.immediateFuture(void)
                                } else {
                                    // shutdownAsync() already took ownership of this CameraX
                                    // instance and shut it down. Fail instead of resolving with
                                    // an uninitialized provider.
                                    Futures.immediateFailedFuture(
                                        InitializationException(
                                            IllegalStateException(
                                                "CameraX was shut down during initialization."
                                            )
                                        )
                                    )
                                }
                            }
                        },
                        CameraXExecutors.directExecutor(),
                    )

            cameraXInitializeFuture = initFuture

            Futures.addCallback(
                initFuture,
                object : FutureCallback<Void?> {
                    override fun onSuccess(void: Void?) {
                        // No-op. Success is now handled by the .transformAsync() block.
                    }

                    override fun onFailure(t: Throwable) {
                        val shutdownCompleter =
                            synchronized(lock) {
                                if (pendingCameraX === cameraX) {
                                    pendingCameraX = null
                                    cameraXInitializeFuture = null
                                    enqueuePendingShutdownLocked(
                                        "LifecycleCameraProviderImpl onFailure shutdown"
                                    )
                                } else {
                                    null
                                }
                            }
                        if (shutdownCompleter != null) {
                            propagateShutdown(shutdownCompleter) { cameraX.shutdown() }
                        }
                    }
                },
                CameraXExecutors.directExecutor(),
            )

            return Futures.nonCancellationPropagating(initFuture)
        }
    }

    /**
     * Records [nextShutdownFuture] as the latest CameraX shutdown, chaining it after any still
     * in-flight shutdown of a previous CameraX instance.
     *
     * This guarantees that [shutdownAsync] callers and the next [initAsync] wait until every
     * previously created CameraX instance has finished releasing its camera resources, rather than
     * only the most recently shut down one.
     */
    @GuardedBy("lock")
    private fun recordShutdownFutureLocked(nextShutdownFuture: ListenableFuture<Void>) {
        val previousShutdownFuture = cameraXShutdownFuture
        cameraXShutdownFuture =
            if (previousShutdownFuture.isDone) {
                nextShutdownFuture
            } else {
                Futures.transform(
                    Futures.successfulAsList(listOf(previousShutdownFuture, nextShutdownFuture)),
                    { null },
                    CameraXExecutors.directExecutor(),
                )
            }
        exposedShutdownFuture = Futures.nonCancellationPropagating(cameraXShutdownFuture)
    }

    @GuardedBy("lock")
    private fun enqueuePendingShutdownLocked(tag: String): CallbackToFutureAdapter.Completer<Void> {
        lateinit var shutdownCompleter: CallbackToFutureAdapter.Completer<Void>
        val placeholderFuture =
            CallbackToFutureAdapter.getFuture<Void> { completer ->
                shutdownCompleter = completer
                tag
            }
        recordShutdownFutureLocked(placeholderFuture)
        return shutdownCompleter
    }

    private fun propagateShutdown(
        completer: CallbackToFutureAdapter.Completer<Void>,
        shutdownAction: () -> ListenableFuture<Void>,
    ) {
        try {
            Futures.propagate(shutdownAction(), completer)
        } catch (t: Throwable) {
            completer.setException(t)
        }
    }

    @GuardedBy("lock")
    private fun shutdownInternal() {
        initInternal(null, null)
    }

    @GuardedBy("lock")
    private fun initInternal(newCameraX: CameraX?, newContext: Context?) {
        synchronized(lock) {
            cameraX = newCameraX
            context = newContext

            cameraX
                ?.cameraAvailabilityProvider
                ?.addCameraPresenceListener(this, CameraXExecutors.mainThreadExecutor())
        }
    }

    /**
     * Configures the camera provider.
     *
     * The camera provider can only be configured once. Trying to configure it multiple times will
     * throw an [IllegalStateException].
     *
     * @param cameraXConfig The CameraX configuration.
     */
    internal fun configure(cameraXConfig: CameraXConfig) =
        trace("CX:configureInstanceInternal") {
            synchronized(lock) {
                Preconditions.checkNotNull(cameraXConfig)
                Preconditions.checkState(
                    cameraXConfigProvider == null,
                    "CameraX has already been configured. To use a different configuration, " +
                        "shutdown() must be called.",
                )
                cameraXConfigProvider = CameraXConfig.Provider { cameraXConfig }
            }
        }

    internal fun shutdownAsync(): ListenableFuture<Void> {
        Threads.runOnMainSync {
            if (isInitialized) {
                unbindAll()
                lifecycleCameraRepository?.removeLifecycleCameras(lifecycleCameraKeys)
            }
        }

        var cameraXToShutdown: CameraX? = null
        var removePresenceListener = false
        var shutdownCompleter: CallbackToFutureAdapter.Completer<Void>? = null
        val futureToReturn =
            synchronized(lock) {
                cameraXConfigProvider = null
                cameraXInitializeFuture = null
                cameraInfoMap.clear()
                lifecycleCameraKeys.clear()

                val targetCameraX = cameraX ?: pendingCameraX
                pendingCameraX = null
                if (targetCameraX != null) {
                    cameraXToShutdown = targetCameraX
                    removePresenceListener = cameraX != null
                    shutdownCompleter =
                        enqueuePendingShutdownLocked("LifecycleCameraProviderImpl shutdown")
                } else if (
                    exposedShutdownFuture.isCancelled && !cameraXShutdownFuture.isCancelled
                ) {
                    // Refresh cancelled non-propagating wrapper so later callers are not poisoned.
                    exposedShutdownFuture =
                        Futures.nonCancellationPropagating(cameraXShutdownFuture)
                }
                shutdownInternal()
                exposedShutdownFuture
            }

        val completer = shutdownCompleter
        val targetCameraX = cameraXToShutdown
        if (completer != null && targetCameraX != null) {
            propagateShutdown(completer) {
                if (removePresenceListener) {
                    targetCameraX.cameraAvailabilityProvider.removeCameraPresenceListener(this)
                }
                targetCameraX.shutdown()
            }
        }

        return futureToReturn
    }

    override fun isBound(useCase: UseCase): Boolean {
        val repository = lifecycleCameraRepository ?: return false
        for (lifecycleCamera: LifecycleCamera in repository.lifecycleCameras) {
            if (lifecycleCamera.isBound(useCase)) {
                return true
            }
        }

        return false
    }

    override fun isBound(sessionConfig: SessionConfig): Boolean {
        val repository = lifecycleCameraRepository ?: return false
        for (lifecycleCamera: LifecycleCamera in repository.lifecycleCameras) {
            if (lifecycleCamera.isBound(sessionConfig)) {
                return true
            }
        }

        return false
    }

    @MainThread
    override fun unbind(vararg useCases: UseCase?): Unit =
        trace("CX:unbind") {
            Threads.checkMainThread()

            if (cameraOperatingMode == CAMERA_OPERATING_MODE_CONCURRENT) {
                throw UnsupportedOperationException(
                    "Unbind UseCase is not supported in concurrent camera mode, call unbindAll() first."
                )
            }

            lifecycleCameraRepository?.unbind(
                LegacySessionConfig(useCases = useCases.filterNotNull()),
                lifecycleCameraKeys,
            )
        }

    @MainThread
    override fun unbind(sessionConfig: SessionConfig): Unit =
        trace("CX:unbind-sessionConfig") {
            Threads.checkMainThread()
            if (cameraOperatingMode == CAMERA_OPERATING_MODE_CONCURRENT) {
                throw UnsupportedOperationException(
                    "Unbind SessionConfig is not supported in concurrent camera mode" +
                        " call unbindAll() first."
                )
            }

            lifecycleCameraRepository?.unbind(sessionConfig, lifecycleCameraKeys)
        }

    @MainThread
    override fun unbindAll(): Unit =
        trace("CX:unbindAll") {
            Threads.checkMainThread()
            cameraOperatingMode = CAMERA_OPERATING_MODE_UNSPECIFIED
            lifecycleCameraRepository?.unbindAll(lifecycleCameraKeys)
        }

    @Throws(CameraInfoUnavailableException::class)
    override fun hasCamera(cameraSelector: CameraSelector): Boolean =
        trace("CX:hasCamera") {
            val currentCameraX = cameraX ?: return@trace false
            try {
                val resolvedSelector = resolveLensCategory(cameraSelector)
                resolvedSelector.select(currentCameraX.cameraRepository.cameras)
            } catch (_: IllegalArgumentException) {
                return@trace false
            }

            return@trace true
        }

    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    override fun getConfiguredCameraExecutor(): Executor? = cameraX?.configuredCameraExecutor

    // TODO: b/530043225 - Make this public in next alpha
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    override fun getSupportedLensCategories(
        @CameraSelector.LensFacing lensFacing: Int
    ): List<@CameraSelector.LensCategory Int> =
        trace("CX:getSupportedLensCategories") {
            val cameraSelector = CameraSelector.Builder().requireLensFacing(lensFacing).build()
            val candidates = getCameraSelectionCandidates(cameraSelector)
            if (candidates.isEmpty()) {
                return@trace emptyList()
            }
            val supportedCategories = mutableListOf<Int>()
            if (candidates.any { it.cameraInfo.intrinsicZoomRatio == 1.0f }) {
                supportedCategories.add(CameraSelector.LENS_CATEGORY_DEFAULT)
            }
            if (candidates.any { it.cameraInfo.intrinsicZoomRatio < 1.0f }) {
                supportedCategories.add(CameraSelector.LENS_CATEGORY_ULTRA_WIDE)
            }
            if (candidates.any { it.cameraInfo.intrinsicZoomRatio > 1.0f }) {
                supportedCategories.add(CameraSelector.LENS_CATEGORY_TELEPHOTO)
            }
            supportedCategories.add(CameraSelector.LENS_CATEGORY_WIDEST_FOV)
            supportedCategories.add(CameraSelector.LENS_CATEGORY_NARROWEST_FOV)
            return@trace Collections.unmodifiableList(supportedCategories)
        }

    private data class CameraSelectionNode(
        val cameraInfo: CameraInfo,
        val isPhysical: Boolean,
        val logicalParent: CameraInfo?,
        val physicalCameraId: String? = null,
    )

    private fun getCameraSelectionCandidates(
        cameraSelector: CameraSelector
    ): List<CameraSelectionNode> {
        val topLevelCameras = cameraSelector.filter(availableCameraInfos)
        val allCandidates = mutableListOf<CameraSelectionNode>()

        // 1. Top-level camera devices (standalone and logical multi-cameras)
        for (topLevel in topLevelCameras) {
            allCandidates.add(
                CameraSelectionNode(
                    cameraInfo = topLevel,
                    isPhysical = false,
                    logicalParent = null,
                    physicalCameraId = null,
                )
            )
        }

        // 2. Physical sub-cameras of logical multi-cameras
        for (topLevel in topLevelCameras) {
            for (physical in topLevel.physicalCameraInfos) {
                val physicalCameraId =
                    physical.cameraSelector.physicalCameraId
                        ?: (physical as? CameraInfoInternal)?.cameraId
                allCandidates.add(
                    CameraSelectionNode(
                        cameraInfo = physical,
                        isPhysical = true,
                        logicalParent = topLevel,
                        physicalCameraId = physicalCameraId,
                    )
                )
            }
        }

        return allCandidates.sortedBy { it.cameraInfo.intrinsicZoomRatio }
    }

    private fun resolveLensCategory(cameraSelector: CameraSelector): CameraSelector {
        val category = cameraSelector.lensCategory ?: return cameraSelector
        val candidates = getCameraSelectionCandidates(cameraSelector)
        val resolvedNode =
            when (category) {
                CameraSelector.LENS_CATEGORY_DEFAULT ->
                    candidates.firstOrNull { it.cameraInfo.intrinsicZoomRatio == 1.0f }
                CameraSelector.LENS_CATEGORY_ULTRA_WIDE ->
                    candidates.firstOrNull { it.cameraInfo.intrinsicZoomRatio < 1.0f }
                CameraSelector.LENS_CATEGORY_TELEPHOTO ->
                    candidates.firstOrNull { it.cameraInfo.intrinsicZoomRatio > 1.0f }
                CameraSelector.LENS_CATEGORY_WIDEST_FOV -> candidates.firstOrNull()
                CameraSelector.LENS_CATEGORY_NARROWEST_FOV ->
                    candidates.maxByOrNull { it.cameraInfo.intrinsicZoomRatio }
                else -> null
            }
                ?: throw IllegalArgumentException(
                    "No available camera found for requested LensCategory $category with selector $cameraSelector"
                )

        val specificSelector =
            resolvedNode.logicalParent?.cameraSelector ?: resolvedNode.cameraInfo.cameraSelector

        val builder = CameraSelector.Builder()
        // Preserve user-added filters, extension filters, and session filters
        cameraSelector.cameraFilterSet.forEach { builder.addCameraFilter(it) }
        // Add the intrinsic camera ID filter for the specific camera
        specificSelector.cameraFilterSet.forEach { builder.addCameraFilter(it) }

        if (resolvedNode.isPhysical) {
            val physicalCameraId =
                resolvedNode.physicalCameraId
                    ?: throw IllegalArgumentException("Physical camera ID cannot be determined")
            builder.setPhysicalCameraId(physicalCameraId)
        }

        return builder.build()
    }

    @MainThread
    override fun bindToLifecycle(
        lifecycleOwner: LifecycleOwner,
        cameraSelector: CameraSelector,
        vararg useCases: UseCase?,
    ): Camera =
        trace("CX:bindToLifecycle") {
            if (cameraOperatingMode == CAMERA_OPERATING_MODE_CONCURRENT) {
                throw UnsupportedOperationException(
                    "bindToLifecycle for single camera is not supported in concurrent camera mode, " +
                        "call unbindAll() first"
                )
            }
            cameraOperatingMode = CAMERA_OPERATING_MODE_SINGLE
            val camera =
                bindToLifecycleInternal(
                    lifecycleOwner = lifecycleOwner,
                    primaryCameraSelector = cameraSelector,
                    sessionConfig = LegacySessionConfig(useCases = useCases.filterNotNull()),
                )
            return@trace camera
        }

    @MainThread
    override fun bindToLifecycle(
        lifecycleOwner: LifecycleOwner,
        cameraSelector: CameraSelector,
        useCaseGroup: UseCaseGroup,
    ): Camera =
        trace("CX:bindToLifecycle-UseCaseGroup") {
            if (cameraOperatingMode == CAMERA_OPERATING_MODE_CONCURRENT) {
                throw UnsupportedOperationException(
                    "bindToLifecycle for single camera is not supported in concurrent camera mode, " +
                        "call unbindAll() first."
                )
            }
            cameraOperatingMode = CAMERA_OPERATING_MODE_SINGLE
            val camera =
                bindToLifecycleInternal(
                    lifecycleOwner,
                    cameraSelector,
                    sessionConfig = LegacySessionConfig(useCaseGroup),
                )
            return@trace camera
        }

    @MainThread
    override fun bindToLifecycle(
        lifecycleOwner: LifecycleOwner,
        cameraSelector: CameraSelector,
        sessionConfig: SessionConfig,
    ): Camera =
        trace("CX:bindToLifecycle-SessionConfig") {
            if (cameraOperatingMode == CAMERA_OPERATING_MODE_CONCURRENT) {
                throw UnsupportedOperationException(
                    "bindToLifecycle for single camera is not supported in concurrent camera mode, " +
                        "call unbindAll() first."
                )
            }
            cameraOperatingMode = CAMERA_OPERATING_MODE_SINGLE

            val camera =
                bindToLifecycleInternal(
                    lifecycleOwner,
                    cameraSelector,
                    sessionConfig = sessionConfig,
                )
            return@trace camera
        }

    @MainThread
    override fun bindToLifecycle(singleCameraConfigs: List<SingleCameraConfig?>): ConcurrentCamera =
        trace("CX:bindToLifecycle-Concurrent") {
            Threads.checkMainThread()
            requireCameraX()
            val appContext = requireContext()
            if (singleCameraConfigs.size < 2) {
                throw IllegalArgumentException(
                    "Concurrent camera needs at least two camera configs."
                )
            }

            val firstCameraConfig = singleCameraConfigs[0]!!
            val secondCameraConfig = singleCameraConfigs[1]!!

            val resolvedFirstSelector = resolveLensCategory(firstCameraConfig.cameraSelector)
            val resolvedSecondSelector = resolveLensCategory(secondCameraConfig.cameraSelector)

            val cameras: MutableList<Camera> = ArrayList()
            if (
                resolvedFirstSelector.lensFacing == resolvedSecondSelector.lensFacing &&
                    resolvedFirstSelector.physicalCameraId != null &&
                    resolvedSecondSelector.physicalCameraId != null
            ) { // Dual Selfie Mode
                if (cameraOperatingMode == CAMERA_OPERATING_MODE_CONCURRENT) {
                    throw UnsupportedOperationException(
                        "Camera is already running, call unbindAll() before binding more cameras."
                    )
                }
                if (singleCameraConfigs.size > 2) {
                    throw IllegalArgumentException("Dual selfie is only supporting two cameras.")
                }
                if (
                    firstCameraConfig.lifecycleOwner != secondCameraConfig.lifecycleOwner ||
                        firstCameraConfig.useCaseGroup.viewPort !=
                            secondCameraConfig.useCaseGroup.viewPort ||
                        firstCameraConfig.useCaseGroup.effects !=
                            secondCameraConfig.useCaseGroup.effects
                ) {
                    throw IllegalArgumentException(
                        "Two camera configs need to have the same lifecycle owner, view port and " +
                            "effects."
                    )
                }
                val lifecycleOwner = firstCameraConfig.lifecycleOwner
                val cameraSelector = firstCameraConfig.cameraSelector
                val viewPort = firstCameraConfig.useCaseGroup.viewPort
                val effects = firstCameraConfig.useCaseGroup.effects
                val useCases: MutableList<UseCase> = ArrayList()
                for (config: SingleCameraConfig? in singleCameraConfigs) {
                    val resolvedSelector =
                        if (config === firstCameraConfig) resolvedFirstSelector
                        else resolvedSecondSelector
                    // Connect physical camera id with use case.
                    for (useCase: UseCase in config!!.useCaseGroup.useCases) {
                        resolvedSelector.physicalCameraId?.let {
                            if (useCase.physicalCameraId == null) {
                                useCase.setPhysicalCameraId(it)
                            }
                        }
                    }
                    useCases.addAll(config.useCaseGroup.useCases)
                }

                cameraOperatingMode = CAMERA_OPERATING_MODE_SINGLE
                val camera =
                    bindToLifecycleInternal(
                        lifecycleOwner = lifecycleOwner,
                        primaryCameraSelector = cameraSelector,
                        sessionConfig =
                            LegacySessionConfig(
                                useCases = useCases,
                                viewPort = viewPort,
                                effects = effects,
                            ),
                    )
                cameras.add(camera)
            } else {
                val cameraInfosToBind =
                    try {
                        singleCameraConfigs.map { config -> getCameraInfo(config!!.cameraSelector) }
                    } catch (e: IllegalArgumentException) {
                        throw IllegalArgumentException(
                            "Invalid camera selectors in camera configs.",
                            e,
                        )
                    }

                val isCombinationSupported =
                    availableConcurrentCameraInfos.any { supportedCombination ->
                        supportedCombination.size == cameraInfosToBind.size &&
                            supportedCombination
                                .map { (it as CameraInfoInternal).cameraId }
                                .toSet() ==
                                cameraInfosToBind
                                    .map { (it as CameraInfoInternal).cameraId }
                                    .toSet()
                    }

                if (!isCombinationSupported) {
                    throw IllegalArgumentException(
                        "The camera configs do not match any supported concurrent camera combination."
                    )
                }

                if (!appContext.packageManager.hasSystemFeature(FEATURE_CAMERA_CONCURRENT)) {
                    throw UnsupportedOperationException(
                        "Concurrent camera is not supported on the device."
                    )
                }

                if (cameraOperatingMode == CAMERA_OPERATING_MODE_SINGLE) {
                    throw UnsupportedOperationException(
                        "Camera is already running, call unbindAll() before binding more cameras."
                    )
                }

                if (
                    activeConcurrentCameraInfos.isNotEmpty() &&
                        cameraInfosToBind != activeConcurrentCameraInfos
                ) {
                    throw UnsupportedOperationException(
                        "Cameras are already running, call unbindAll() before binding more cameras."
                    )
                }

                cameraOperatingMode = CAMERA_OPERATING_MODE_CONCURRENT

                // For dual camera video capture, we are only supporting two use cases:
                // Preview + VideoCapture. If ImageCapture support is added, the validation logic
                // will be updated accordingly.
                var isDualCameraVideoCapture = false
                if (
                    Objects.equals(
                        firstCameraConfig.useCaseGroup.useCases,
                        secondCameraConfig.useCaseGroup.useCases,
                    ) && firstCameraConfig.useCaseGroup.useCases.size == 2
                ) {
                    val useCase0 = firstCameraConfig.useCaseGroup.useCases[0]
                    val useCase1 = firstCameraConfig.useCaseGroup.useCases[1]
                    isDualCameraVideoCapture =
                        (isVideoCapture(useCase0) && isPreview(useCase1)) ||
                            (isPreview(useCase0) && isVideoCapture(useCase1))
                }

                if (isDualCameraVideoCapture) {
                    cameras.add(
                        bindToLifecycleInternal(
                            firstCameraConfig.lifecycleOwner,
                            firstCameraConfig.cameraSelector,
                            secondCameraConfig.cameraSelector,
                            firstCameraConfig.compositionSettings,
                            secondCameraConfig.compositionSettings,
                            LegacySessionConfig(useCaseGroup = firstCameraConfig.useCaseGroup),
                        )
                    )
                } else {
                    for (config: SingleCameraConfig? in singleCameraConfigs) {
                        val camera =
                            bindToLifecycleInternal(
                                lifecycleOwner = config!!.lifecycleOwner,
                                primaryCameraSelector = config.cameraSelector,
                                sessionConfig =
                                    LegacySessionConfig(useCaseGroup = config.useCaseGroup),
                            )
                        cameras.add(camera)
                    }
                }
                activeConcurrentCameraInfos = cameraInfosToBind
            }
            return@trace ConcurrentCamera(cameras)
        }

    override val availableCameraInfos: List<CameraInfo>
        get() =
            trace("CX:getAvailableCameraInfos") {
                cameraX?.cameraRepository?.cameras?.map { it.cameraInfo } ?: emptyList()
            }

    override val availableConcurrentCameraInfos: List<List<CameraInfo>>
        get() =
            trace("CX:getAvailableConcurrentCameraInfos") {
                val currentCameraX = cameraX ?: return@trace emptyList()
                val concurrentCameraSelectorLists =
                    currentCameraX.cameraFactory.cameraCoordinator.concurrentCameraSelectors

                val availableConcurrentCameraInfos: MutableList<List<CameraInfo>> = ArrayList()
                for (cameraSelectors in concurrentCameraSelectorLists) {
                    val cameraInfos: MutableList<CameraInfo> = ArrayList()
                    for (cameraSelector in cameraSelectors) {
                        val cameraInfo: CameraInfo
                        try {
                            cameraInfo = getCameraInfo(cameraSelector)
                        } catch (_: IllegalArgumentException) {
                            continue
                        }
                        cameraInfos.add(cameraInfo)
                    }

                    // CameraX currently can only handle 2 cameras
                    if (cameraInfos.size == 2) {
                        availableConcurrentCameraInfos.add(cameraInfos)
                    }
                }
                return@trace availableConcurrentCameraInfos
            }

    override val isConcurrentCameraModeOn: Boolean
        /**
         * Returns whether there is a [ConcurrentCamera] bound.
         *
         * @return `true` if there is a [ConcurrentCamera] bound, otherwise `false`.
         */
        @MainThread get() = cameraOperatingMode == CAMERA_OPERATING_MODE_CONCURRENT

    /**
     * Binds [ViewPort] and a collection of [UseCase] to a [LifecycleOwner].
     *
     * The state of the lifecycle will determine when the cameras are open, started, stopped and
     * closed. When started, the use cases receive camera data.
     *
     * Binding to a [LifecycleOwner] in state currently in [Lifecycle.State.STARTED] or greater will
     * also initialize and start data capture. If the camera was already running this may cause a
     * new initialization to occur temporarily stopping data from the camera before restarting it.
     *
     * Multiple use cases can be bound via adding them all to a single [bindToLifecycle] call, or by
     * using multiple [bindToLifecycle] calls. Using a single call that includes all the use cases
     * helps to set up a camera session correctly for all uses cases, such as by allowing
     * determination of resolutions depending on all the use cases bound being bound. If the use
     * cases are bound separately, it will find the supported resolution with the priority depending
     * on the binding sequence. If the use cases are bound with a single call, it will find the
     * supported resolution with the priority in sequence of [ImageCapture], [Preview] and then
     * [ImageAnalysis]. The resolutions that can be supported depends on the camera device hardware
     * level that there are some default guaranteed resolutions listed in
     * [android.hardware.camera2.CameraDevice.createCaptureSession].
     *
     * Currently up to 3 use cases may be bound to a [Lifecycle] at any time. Exceeding capability
     * of target camera device will throw an IllegalArgumentException.
     *
     * A [UseCase] should only be bound to a single lifecycle and camera selector a time. Attempting
     * to bind a use case to a lifecycle when it is already bound to another lifecycle is an error,
     * and the use case binding will not change. Attempting to bind the same use case to multiple
     * camera selectors is also an error and will not change the binding.
     *
     * If different use cases are bound to different camera selectors that resolve to distinct
     * cameras, but the same lifecycle, only one of the cameras will operate at a time. The
     * non-operating camera will not become active until it is the only camera with use cases bound.
     *
     * The [Camera] returned is determined by the given camera selector, plus other internal
     * requirements, possibly from use case configurations. The camera returned from
     * [bindToLifecycle] may differ from the camera determined solely by a camera selector. If the
     * camera selector can't resolve a camera under the requirements, an [IllegalArgumentException]
     * will be thrown.
     *
     * Only [UseCase] bound to latest active [Lifecycle] can keep alive. [UseCase] bound to other
     * [Lifecycle] will be stopped.
     *
     * @param lifecycleOwner The [LifecycleOwner] which controls the lifecycle transitions of the
     *   use cases.
     * @param primaryCameraSelector The primary camera selector which determines the camera to use
     *   for set of use cases.
     * @param secondaryCameraSelector The secondary camera selector in dual camera case.
     * @param primaryCompositionSettings The composition settings for the primary camera.
     * @param secondaryCompositionSettings The composition settings for the secondary camera.
     * @param sessionConfig The [SessionConfig] that contains the [UseCase]s to be bound to the
     *   [LifecycleOwner] along with common parameters such as session parameters, [ViewPort] and
     *   [androidx.camera.core.CameraEffect].
     * @return The [Camera] instance which is determined by the camera selector and internal
     *   requirements.
     * @throws IllegalStateException If the use case has already been bound to another lifecycle or
     *   method is not called on main thread.
     * @throws IllegalArgumentException If the provided camera selector is unable to resolve a
     *   camera to be used for the given use cases.
     */
    @Suppress("unused")
    private fun bindToLifecycleInternal(
        lifecycleOwner: LifecycleOwner,
        primaryCameraSelector: CameraSelector,
        secondaryCameraSelector: CameraSelector? = null,
        primaryCompositionSettings: CompositionSettings = CompositionSettings.DEFAULT,
        secondaryCompositionSettings: CompositionSettings = CompositionSettings.DEFAULT,
        sessionConfig: SessionConfig,
    ): Camera =
        trace("CX:bindToLifecycle-internal") {
            Threads.checkMainThread()
            val currentCameraX = requireCameraX()
            val repository =
                checkNotNull(lifecycleCameraRepository) { "CameraX is not initialized." }

            val (filteredPrimary, filteredSecondary) =
                getSelectorsWithSessionFilter(
                    sessionConfig,
                    primaryCameraSelector,
                    secondaryCameraSelector,
                )

            val finalPrimaryCameraSelector = resolveLensCategory(filteredPrimary)
            val finalSecondaryCameraSelector = filteredSecondary?.let { resolveLensCategory(it) }

            // Connect physical camera id with use cases if specified and unset for single camera
            if (finalSecondaryCameraSelector == null) {
                finalPrimaryCameraSelector.physicalCameraId?.let { physicalCameraId ->
                    sessionConfig.useCases
                        .filter { it.physicalCameraId == null }
                        .forEach { it.setPhysicalCameraId(physicalCameraId) }
                }
            }

            // TODO(b/153096869): override UseCase's target rotation.

            // Get the LifecycleCamera if existed.
            val primaryCameraInternal =
                finalPrimaryCameraSelector.select(currentCameraX.cameraRepository.cameras)
            primaryCameraInternal.setPrimary(true)
            val primaryAdapterCameraInfo =
                getCameraInfo(finalPrimaryCameraSelector) as AdapterCameraInfo

            var secondaryCameraInternal: CameraInternal? = null
            var secondaryAdapterCameraInfo: AdapterCameraInfo? = null
            if (finalSecondaryCameraSelector != null) {
                secondaryCameraInternal =
                    finalSecondaryCameraSelector.select(currentCameraX.cameraRepository.cameras)
                secondaryCameraInternal.setPrimary(false)
                secondaryAdapterCameraInfo =
                    getCameraInfo(finalSecondaryCameraSelector) as AdapterCameraInfo
            }

            // This identifier must be constructed identically to the one inside
            // CameraUseCaseAdapter
            // to ensure a correct lookup in the repository. It acts as the key.
            val cameraUseCaseAdapterId =
                CameraIdentifier.Factory.fromAdapterInfos(
                    primaryAdapterCameraInfo,
                    secondaryAdapterCameraInfo,
                )
            var lifecycleCameraToBind =
                repository.getLifecycleCamera(
                    lifecycleOwner,
                    cameraUseCaseAdapterId,
                )

            // Check if there's another camera that has already been bound.
            val lifecycleCameras = repository.lifecycleCameras
            sessionConfig.useCases.forEach { useCase ->
                for (lifecycleCamera: LifecycleCamera in lifecycleCameras) {
                    // We should only check if the useCases are bound in other LifecycleOwners.
                    // If there are UseCases bound in the same LifecycleOwner but different camera
                    // id, it will throw exceptions in LifecycleCameraRepository so we don't need to
                    // check here. For the new SessionConfig, it is allowed to have UseCases bound
                    // to the same LifecycleOwner with different camera id because binding a
                    // SessionConfig to the same LifecycleOwner will implicitly unbind them first.
                    if (
                        lifecycleCamera.isBound(useCase) &&
                            lifecycleCamera.lifecycleOwner != lifecycleOwner
                    ) {
                        throw IllegalStateException(
                            String.format(
                                "Use case %s already bound to a different lifecycle.",
                                useCase,
                            )
                        )
                    }
                }
            }

            // Create the LifecycleCamera if there's no existing one that can be used.
            if (lifecycleCameraToBind == null) {
                lifecycleCameraToBind =
                    repository.createLifecycleCamera(
                        lifecycleOwner,
                        currentCameraX.cameraUseCaseAdapterProvider.provide(
                            primaryCameraInternal,
                            secondaryCameraInternal,
                            primaryAdapterCameraInfo,
                            secondaryAdapterCameraInfo,
                            primaryCompositionSettings,
                            secondaryCompositionSettings,
                        ),
                        currentCameraX.rotationProvider,
                    )
            }

            if (sessionConfig.useCases.isEmpty()) {
                return@trace lifecycleCameraToBind!!
            }

            repository.bindToLifecycleCamera(
                lifecycleCameraToBind!!,
                sessionConfig,
                currentCameraX.cameraFactory.cameraCoordinator,
            )

            lifecycleCameraKeys.add(
                LifecycleCameraRepository.Key.create(lifecycleOwner, cameraUseCaseAdapterId)
            )

            return@trace lifecycleCameraToBind
        }

    private fun getSelectorsWithSessionFilter(
        sessionConfig: SessionConfig,
        primaryCameraSelector: CameraSelector,
        secondaryCameraSelector: CameraSelector?,
    ): Pair<CameraSelector, CameraSelector?> {
        val sessionFilter =
            sessionConfig.cameraFilter ?: return primaryCameraSelector to secondaryCameraSelector

        val finalPrimary =
            CameraSelector.Builder.fromSelector(primaryCameraSelector)
                .addCameraFilter(sessionFilter)
                .build()
        val finalSecondary = secondaryCameraSelector?.let {
            CameraSelector.Builder.fromSelector(it).addCameraFilter(sessionFilter).build()
        }

        return finalPrimary to finalSecondary
    }

    override fun getCameraInfo(cameraSelector: CameraSelector): CameraInfo =
        trace("CX:getCameraInfo") {
            val currentCameraX = requireCameraX()
            val resolvedSelector = resolveLensCategory(cameraSelector)
            val cameraInfoInternal =
                resolvedSelector.select(currentCameraX.cameraRepository.cameras).cameraInfoInternal
            val cameraConfig = getCameraConfig(resolvedSelector, cameraInfoInternal)
            val physicalCameraId = resolvedSelector.physicalCameraId
            val key =
                CameraIdentifier.Factory.create(
                    listOf(
                        CameraIdentifier.CompositeCameraId(
                            cameraInfoInternal.cameraId,
                            physicalCameraId,
                        )
                    ),
                    cameraConfig.compatibilityId,
                )
            synchronized(lock) { cameraInfoMap[key] }
                ?.let {
                    return@trace it
                }
            val newAdapterCameraInfo =
                AdapterCameraInfo(cameraInfoInternal, physicalCameraId, cameraConfig)
            return@trace synchronized(lock) {
                if (cameraX === currentCameraX) {
                    cameraInfoMap.getOrPut(key) { newAdapterCameraInfo }
                } else {
                    newAdapterCameraInfo
                }
            }
        }

    override fun getCameraInfo(
        cameraSelector: CameraSelector,
        sessionConfig: SessionConfig,
    ): CameraInfo {
        return sessionConfig.cameraFilter?.let { sessionFilter ->
            val finalCameraSelector =
                CameraSelector.Builder.fromSelector(cameraSelector)
                    .addCameraFilter(sessionFilter)
                    .build()
            getCameraInfo(finalCameraSelector)
        } ?: getCameraInfo(cameraSelector)
    }

    override fun addCameraPresenceListener(executor: Executor, listener: CameraPresenceListener) {
        cameraX?.cameraAvailabilityProvider?.addCameraPresenceListener(listener, executor)
    }

    override fun removeCameraPresenceListener(listener: CameraPresenceListener) {
        cameraX?.cameraAvailabilityProvider?.removeCameraPresenceListener(listener)
    }

    @MainThread
    override fun onCamerasAdded(addedCameraIds: Set<CameraIdentifier>) {
        // No action needed for additions, as the map is populated on-demand.
    }

    @MainThread
    override fun onCamerasRemoved(removedCameraIds: Set<CameraIdentifier>) {
        Threads.checkMainThread()
        synchronized(lock) {
            for (removedId in removedCameraIds) {
                // Find all keys in the map that match the removed camera's base ID set,
                // regardless of compatibilityId, and remove them.
                val keysToRemove =
                    cameraInfoMap.keys.filter { key -> key.cameraIds == removedId.cameraIds }

                for (key in keysToRemove) {
                    cameraInfoMap.remove(key)
                }
            }
        }
    }

    private fun isVideoCapture(useCase: UseCase): Boolean =
        useCase.currentConfig.containsOption(UseCaseConfig.OPTION_CAPTURE_TYPE) &&
            useCase.currentConfig.captureType == CaptureType.VIDEO_CAPTURE

    private fun isPreview(useCase: UseCase): Boolean = useCase is Preview

    private fun getCameraConfig(
        cameraSelector: CameraSelector,
        cameraInfo: CameraInfo,
    ): CameraConfig {
        var cameraConfig: CameraConfig? = null
        for (cameraFilter in
            cameraSelector.cameraFilterSet.filterIsInstance<CameraConfigProviderFilter>()) {
            val extendedCameraConfig = cameraFilter.getCameraConfig(cameraInfo) ?: continue

            // Only allows one camera config now.
            if (cameraConfig != null) {
                throw IllegalArgumentException(
                    "Cannot apply multiple extended camera configs at the same time."
                )
            }
            cameraConfig = extendedCameraConfig
        }

        return cameraConfig ?: CameraConfigs.defaultConfig()
    }

    @get:CameraOperatingMode
    private var cameraOperatingMode: Int
        get() =
            cameraX?.cameraFactory?.cameraCoordinator?.cameraOperatingMode
                ?: CAMERA_OPERATING_MODE_UNSPECIFIED
        set(cameraOperatingMode) {
            cameraX?.cameraFactory?.cameraCoordinator?.cameraOperatingMode = cameraOperatingMode
        }

    private var activeConcurrentCameraInfos: List<CameraInfo>
        get() =
            cameraX?.cameraFactory?.cameraCoordinator?.activeConcurrentCameraInfos ?: emptyList()
        set(cameraInfos) {
            cameraX?.cameraFactory?.cameraCoordinator?.activeConcurrentCameraInfos = cameraInfos
        }
}
