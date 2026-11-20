/*
 * Copyright 2025 The Android Open Source Project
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

@file:JvmName("SessionConfigKt")

package androidx.camera.core

import android.util.Range
import androidx.annotation.NonNull
import androidx.annotation.Nullable
import androidx.annotation.RestrictTo
import androidx.camera.core.featuregroup.GroupableFeature
import androidx.camera.core.featuregroup.impl.UseCaseType
import androidx.camera.core.featuregroup.impl.UseCaseType.Companion.getAppConfiguredGroupableFeatureType
import androidx.camera.core.featuregroup.impl.UseCaseType.Companion.getFeatureGroupUseCaseType
import androidx.camera.core.featuregroup.impl.feature.FeatureTypeInternal
import androidx.camera.core.impl.Config
import androidx.camera.core.impl.MutableOptionsBundle
import androidx.camera.core.impl.OptionsBundle
import androidx.camera.core.impl.SessionConfig.SESSION_TYPE_REGULAR
import androidx.camera.core.impl.StreamSpec.FRAME_RATE_RANGE_UNSPECIFIED
import androidx.camera.core.impl.UseCaseConfig
import androidx.camera.core.impl.utils.UseCaseUtil.isVideoCapture
import androidx.camera.core.impl.utils.executor.CameraXExecutors
import androidx.core.util.Consumer
import java.util.concurrent.Executor

/**
 * Represents the configuration for establishing and managing a camera session within CameraX.
 *
 * When used with `camera-lifecycle`, this [SessionConfig] is expected to be used for starting a
 * camera session (e.g. by being bound to the [androidx.lifecycle.LifecycleOwner] via
 * `androidx.camera.lifecycle.ProcessCameraProvider.bindToLifecycle` API which allows the lifecycle
 * events to start and stop the camera session with this given configuration).
 *
 * It consists of a collection of [UseCase], session parameters to be applied on the camera session,
 * and common properties like the field-of-view defined by [ViewPort], the [CameraEffect], frame
 * rate, required or preferred [GroupableFeature] groups etc.
 *
 * #### Constraints
 *
 * **[useCases]:** This cannot be empty.
 *
 * **[frameRateRange]:**
 * - The value must be one of the supported frame rates queried by
 *   [CameraInfo.getSupportedFrameRateRanges] with a specific [SessionConfig], or an
 *   [IllegalArgumentException] will be thrown during `SessionConfig` binding (i.e. when calling
 *   `androidx.camera.lifecycle.ProcessCameraProvider.bindToLifecycle` or
 *   `androidx.camera.lifecycle.LifecycleCameraProvider.bindToLifecycle`).
 * - When this value is set, no individual [UseCase] can have a target frame rate set (e.g., via
 *   [Preview.Builder.setTargetFrameRate] or `VideoCapture.Builder.setTargetFrameRate`); doing so
 *   will result in an [IllegalArgumentException].
 *
 * **[requiredFeatureGroup] and [preferredFeatureGroup]:**
 * - Avoid using non-groupable APIs for any feature that is groupable (see [GroupableFeature] to
 *   know which features are groupable). Doing so can lead to conflicting configurations.
 * - Avoid setting multiple `GroupableFeature`s with the same [GroupableFeature.featureType] as
 *   required, as they conflict with each other. If they are set as preferred, only one will be
 *   selected according to the feature priorities, which are defined by the ordering in the
 *   `preferredFeatureGroup` list.
 *
 * Not complying with these constraints will lead to an [IllegalArgumentException]. The following
 * code sample explains this further.
 *
 * @sample androidx.camera.core.samples.configureSessionConfigWithFeatureGroups
 * @property useCases The list of [UseCase] to be attached to the camera and receive camera data.
 * @property viewPort The [ViewPort] to be applied on the camera session. If not set, the default is
 *   no viewport.
 * @property effects The list of [CameraEffect] to be applied on the camera session. If not set, the
 *   default is no effects.
 * @property requiredFeatureGroup A set of [GroupableFeature] that are mandatory for the camera
 *   session configuration. If not set, the default is an empty set. See
 *   [SessionConfig.Builder.setRequiredFeatureGroup] for more info.
 * @property preferredFeatureGroup A list of preferred [GroupableFeature] ordered according to
 *   priority in descending order, i.e. a feature with a lower index in the list is considered to
 *   have a higher priority. If not set, the default is an empty list. See
 *   [SessionConfig.Builder.setPreferredFeatureGroup] for more info.
 * @property frameRateRange The desired frame rate range for the camera session. If this value is
 *   not set, the default is [FRAME_RATE_RANGE_UNSPECIFIED], which means no specific frame rate. The
 *   range defines the acceptable minimum and maximum frame rate for the camera session:
 *     - A **dynamic range** (e.g., `[15, 30]`) allows the camera to adjust its frame rate within
 *       the bounds, benefiting **previewing in low light** by enabling longer exposures for
 *       brighter, less noisy images.
 *     - Conversely, a **fixed range** (e.g., `[30, 30]`) ensures a stable frame rate crucial for
 *       **video recording**, though it can lead to darker, noisier video in low light due to
 *       shorter exposure times.
 *
 * @throws IllegalArgumentException If the combination of config options are conflicting or
 *   unsupported, or if the `useCases` list is empty.
 * @see androidx.camera.lifecycle.ProcessCameraProvider.bindToLifecycle
 */
public open class SessionConfig
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
constructor(
    useCases: List<UseCase>,
    public val viewPort: ViewPort? = null,
    public val effects: List<CameraEffect> = emptyList(),
    public val frameRateRange: Range<Int> = FRAME_RATE_RANGE_UNSPECIFIED,
    public val requiredFeatureGroup: Set<GroupableFeature> = emptySet(),
    public val preferredFeatureGroup: List<GroupableFeature> = emptyList(),
    /**
     * Whether to use auto rotation. When enabled, CameraX will monitor the device motion sensor and
     * set the target rotation for [ImageCapture], [androidx.camera.video.VideoCapture] and
     * [ImageAnalysis].
     */
    public val isAutoRotationEnabled: Boolean = false,
    /**
     * The desired [ColorSpace] for the camera session. Defaults to [ColorSpace.UNSPECIFIED],
     * allowing the camera device to select a color space based on the stream configuration,
     * including the configured [DynamicRange] and outputs.
     */
    // TODO: b/561876511 - Make this public
    @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public val colorSpace: ColorSpace = ColorSpace.UNSPECIFIED,
    /** Whether this is a legacy session config. */
    @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP) public val isLegacy: Boolean = false,
    /** The type of the camera session. */
    @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public val sessionType: Int = SESSION_TYPE_REGULAR,
    /** Whether the [useCases] list is required to be non-empty. */
    @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public val requireNonEmptyUseCases: Boolean = true,
    /** The camera filter to be applied on the session. */
    @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP) public val cameraFilter: CameraFilter? = null,
    /** The implementation options to be applied on the session. */
    @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public val interopConfig: Config = OptionsBundle.emptyBundle(),
    /** The initial subset of [useCases] enabled for streaming when the session starts. */
    initialEnabledUseCases: List<UseCase>? = null,
) {
    /**
     * Creates a [SessionConfig] from the given parameters.
     *
     * @param useCases The list of [UseCase] to be attached to the camera and receive camera data.
     * @param viewPort The [ViewPort] to be applied on the camera session. If not set, the default
     *   is no viewport.
     * @param effects The list of [CameraEffect] to be applied on the camera session. If not set,
     *   the default is no effects.
     * @param frameRateRange The desired frame rate range for the camera session. If this value is
     *   not set, the default is [FRAME_RATE_RANGE_UNSPECIFIED], which means no specific frame rate.
     *   The range defines the acceptable minimum and maximum frame rate for the camera session:
     * - A **dynamic range** (e.g., `[15, 30]`) allows the camera to adjust its frame rate within
     *   the bounds, benefiting **previewing in low light** by enabling longer exposures for
     *   brighter, less noisy images.
     * - Conversely, a **fixed range** (e.g., `[30, 30]`) ensures a stable frame rate crucial for
     *   **video recording**, though it can lead to darker, noisier video in low light due to
     *   shorter exposure times.
     *
     * @param requiredFeatureGroup A set of mandatory [GroupableFeature] for the camera session. If
     *   not set, the default is an empty set. See [SessionConfig.Builder.setRequiredFeatureGroup]
     *   for more info.
     * @param preferredFeatureGroup A list of preferred [GroupableFeature] for the camera session.
     *   ordered according to priority in descending order, i.e. a feature with a lower index in the
     *   list is considered to have a higher priority. If not set, the default is an empty list. See
     *   [SessionConfig.Builder.setPreferredFeatureGroup] for more info.
     * @throws IllegalArgumentException If the combination of config options are conflicting or
     *   unsupported, or if the `useCases` list is empty.
     * @see SessionConfig.Builder.setAutoRotationEnabled
     */
    @JvmOverloads
    public constructor(
        useCases: List<UseCase>,
        viewPort: ViewPort? = null,
        effects: List<CameraEffect> = emptyList(),
        frameRateRange: Range<Int> = FRAME_RATE_RANGE_UNSPECIFIED,
        requiredFeatureGroup: Set<GroupableFeature> = emptySet(),
        preferredFeatureGroup: List<GroupableFeature> = emptyList(),
    ) : this(
        useCases,
        viewPort,
        effects,
        frameRateRange,
        requiredFeatureGroup,
        preferredFeatureGroup,
        isAutoRotationEnabled = false,
    )

    public val useCases: List<UseCase> = useCases.distinct()

    /**
     * The initial subset of [useCases] enabled for streaming when the session starts.
     *
     * Defaults to all [useCases] if not explicitly set via [Builder.setInitialEnabledUseCases].
     */
    // TODO: b/532362193 - Make this public in next alpha
    @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public val initialEnabledUseCases: List<UseCase> =
        initialEnabledUseCases?.distinct() ?: this.useCases

    /** Whether [initialEnabledUseCases] was explicitly configured for dynamic UseCase switching. */
    @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public val isInitialEnabledUseCasesSet: Boolean = initialEnabledUseCases != null

    /**
     * Gets the feature selection listener set to this session config.
     *
     * @see setFeatureSelectionListener
     */
    public var featureSelectionListener: Consumer<Set<GroupableFeature>> =
        Consumer<Set<GroupableFeature>> {}
        private set

    /**
     * Gets the executor set to this session config for feature selection listener invocation.
     *
     * @see setFeatureSelectionListener
     */
    public var featureSelectionListenerExecutor: Executor = CameraXExecutors.mainThreadExecutor()
        private set

    init {
        if (requireNonEmptyUseCases) {
            require(this.useCases.isNotEmpty()) {
                "SessionConfig must contain at least one UseCase."
            }
            require(this.initialEnabledUseCases.isNotEmpty()) {
                "initialEnabledUseCases cannot be empty."
            }
        }
        require(this.useCases.containsAll(this.initialEnabledUseCases)) {
            "initialEnabledUseCases must be a subset of SessionConfig.useCases."
        }
        validateFrameRate()
        validateFeatureGroups()
    }

    /**
     * Creates the [SessionConfig] from use cases only.
     *
     * @param useCases The list of [UseCase] to be attached to the camera and receive camera data.
     */
    public constructor(vararg useCases: UseCase) : this(useCases.toList())

    private fun validateFrameRate() {
        if (frameRateRange == FRAME_RATE_RANGE_UNSPECIFIED) {
            return
        }
        for (useCase in useCases) {
            require(!useCase.appConfig.hasTargetFrameRate()) {
                "Can't set target frame rate on a UseCase (by " +
                    "Preview.Builder.setTargetFrameRate() or " +
                    "VideoCapture.Builder.setTargetFrameRate()) if the frame rate range has " +
                    "already been set in the SessionConfig."
            }
        }
    }

    private fun validateFeatureGroups() {
        if (requiredFeatureGroup.isEmpty() && preferredFeatureGroup.isEmpty()) {
            return
        }

        // Currently, there is only feature instance possible per type. But this can change in
        // future, e.g. a VIDEO_STABILIZATION feature object may need to be added in future.
        validateRequiredFeatures()

        require(preferredFeatureGroup.distinct().size == preferredFeatureGroup.size) {
            "Duplicate values in preferredFeatures($preferredFeatureGroup)"
        }

        val duplicateFeatures = requiredFeatureGroup.intersect(preferredFeatureGroup)
        require(duplicateFeatures.isEmpty()) {
            "requiredFeatures and preferredFeatures have duplicate values: $duplicateFeatures"
        }

        useCases.forEach { useCase ->
            require(useCase.getFeatureGroupUseCaseType() != UseCaseType.UNDEFINED) {
                "$useCase is not supported with feature group"
            }

            useCase.validateDefaultGroupableFeatureValues()
        }
    }

    /**
     * Validates that there are no conflicting values for the same feature in
     * [requiredFeatureGroup].
     *
     * @throws IllegalArgumentException If there are conflicting values for the same feature.
     */
    private fun validateRequiredFeatures() {
        val requiredFeatureTypes = requiredFeatureGroup.map { it.featureTypeInternal }.distinct()
        requiredFeatureTypes.forEach { featureType ->
            val distinctFeaturesPerType = requiredFeatureGroup.filter {
                it.featureTypeInternal == featureType
            }

            require(distinctFeaturesPerType.size <= 1) {
                "requiredFeatures has conflicting feature values: $distinctFeaturesPerType"
            }
        }
    }

    private fun UseCase.validateDefaultGroupableFeatureValues() {
        val useCaseName = getUseCaseName()
        val conflictingFeatureType = getAppConfiguredGroupableFeatureType()

        require(conflictingFeatureType == null) {
            "A ${conflictingFeatureType!!.name} value is set to $useCaseName" +
                " despite using feature groups. Do not use APIs like " +
                when (conflictingFeatureType) {
                    FeatureTypeInternal.DYNAMIC_RANGE -> "${useCaseName}.Builder.setDynamicRange"
                    FeatureTypeInternal.FPS_RANGE ->
                        "${useCaseName}.Builder.setTargetFrameRateRange"
                    FeatureTypeInternal.VIDEO_STABILIZATION ->
                        if (isVideoCapture()) {
                            "${useCaseName}.Builder.setVideoStabilizationEnabled"
                        } else {
                            "${useCaseName}.Builder.setPreviewStabilizationEnabled"
                        }
                    FeatureTypeInternal.IMAGE_FORMAT -> "${useCaseName}.Builder.setOutputFormat"
                    FeatureTypeInternal.RECORDING_QUALITY -> "Recorder.Builder.setQualitySelector"
                } +
                " while using feature groups." +
                " If, for example, " +
                when (conflictingFeatureType) {
                    FeatureTypeInternal.DYNAMIC_RANGE -> "HDR"
                    FeatureTypeInternal.FPS_RANGE -> "60 FPS"
                    FeatureTypeInternal.VIDEO_STABILIZATION -> "stabilization"
                    FeatureTypeInternal.IMAGE_FORMAT -> "JPEG_R output format"
                    FeatureTypeInternal.RECORDING_QUALITY -> "UHD recording quality"
                } +
                " is required, instead set " +
                when (conflictingFeatureType) {
                    FeatureTypeInternal.DYNAMIC_RANGE -> "GroupableFeature.HDR_HLG10"
                    FeatureTypeInternal.FPS_RANGE -> "GroupableFeature.FPS_60"
                    FeatureTypeInternal.VIDEO_STABILIZATION ->
                        "GroupableFeature.PREVIEW_STABILIZATION"
                    FeatureTypeInternal.IMAGE_FORMAT -> "GroupableFeature.IMAGE_ULTRA_HDR"
                    FeatureTypeInternal.RECORDING_QUALITY -> "GroupableFeatures.UHD_RECORDING"
                } +
                " as either a required or preferred feature."
        }
    }

    private fun UseCase.getUseCaseName(): String {
        return if (this is Preview) {
            "Preview"
        } else if (this is ImageCapture) {
            "ImageCapture"
        } else if (this is ImageAnalysis) {
            "ImageAnalysis"
        } else if (this.isVideoCapture()) {
            "VideoCapture"
        } else {
            "UseCase"
        }
    }

    /**
     * Sets a listener to know which features are finally selected when a session config is bound,
     * based on the user-defined priorities/ordering for [preferredFeatureGroup] and device
     * capabilities.
     *
     * Both the required and the selected preferred features are notified to the listener. The
     * listener is invoked when this session config is bound to camera (e.g. when the
     * `androidx.camera.lifecycle.ProcessCameraProvider.bindToLifecycle` API is invoked). It is
     * invoked even when no preferred features are selected, providing either the required features
     * or an empty set (if no feature was set as required).
     *
     * Alternatively, the [CameraInfo.isSessionConfigSupported] API can be used to query if a set of
     * features is supported before binding.
     *
     * @param executor The executor in which the listener will be invoked. If not set, the main
     *   thread is used by default.
     * @param listener The consumer to accept the final set of features when they are selected.
     */
    @JvmOverloads
    public fun setFeatureSelectionListener(
        executor: Executor = CameraXExecutors.mainThreadExecutor(),
        listener: Consumer<Set<GroupableFeature>>,
    ) {
        featureSelectionListener = listener
        featureSelectionListenerExecutor = executor
    }

    override fun toString(): String {
        return "SessionConfig@${Integer.toHexString(System.identityHashCode(this))} {" +
            "useCases=$useCases, " +
            "initialEnabledUseCases=$initialEnabledUseCases, " +
            "frameRateRange=$frameRateRange, " +
            "colorSpace=$colorSpace, " +
            "requiredFeatureGroup=$requiredFeatureGroup, " +
            "preferredFeatureGroup=$preferredFeatureGroup, " +
            "effects=$effects, " +
            "viewPort=$viewPort" +
            "}"
    }

    @CameraXDsl
    public class Builder(private val useCases: List<UseCase>) {
        @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
        public val interopMutableConfig: MutableOptionsBundle = MutableOptionsBundle.create()

        /**
         * Applies interoperability configuration to this builder.
         *
         * To configure Camera2 options, use
         * [androidx.camera.camera2.interop.Camera2Interop.forSessionConfig] (from the
         * `camera-camera2` artifact) to create a configurator, then pass it to this method.
         *
         * **Note:** Using Camera2 interop options can override internal CameraX configurations. If
         * an option configured via interop conflicts with options required by CameraX internally,
         * the option from Camera2Interop will override, which may result in unexpected behavior.
         *
         * **Warning:** Callbacks configured via interop receive raw
         * [android.hardware.camera2.CameraDevice] and
         * [android.hardware.camera2.CameraCaptureSession] instances. Directly invoking
         * state-altering methods on these raw objects (such as
         * [android.hardware.camera2.CameraCaptureSession.close],
         * [android.hardware.camera2.CameraCaptureSession.abortCaptures], or
         * [android.hardware.camera2.CameraDevice.close]) bypasses CameraX pipeline management and
         * may cause state desynchronization, stream interruption, or application crashes.
         *
         * @param configurator the configurator that sets the interoperability options
         * @return this builder
         */
        @SuppressWarnings("MissingGetterMatchingBuilder")
        public fun setInterop(configurator: InteropConfigurator<in Builder>): Builder {
            configurator.configure(this)
            return this
        }

        private var viewPort: ViewPort? = null
        internal var effects: MutableList<CameraEffect> = mutableListOf()
        private var frameRateRange: Range<Int> = FRAME_RATE_RANGE_UNSPECIFIED
        private val requiredFeatureGroup = mutableListOf<GroupableFeature>()
        private val preferredFeatureGroup = mutableListOf<GroupableFeature>()
        private var isAutoRotationEnabled = false
        private var colorSpace: ColorSpace = ColorSpace.UNSPECIFIED
        private var cameraFilter: CameraFilter? = null
        private var sessionType: Int = SESSION_TYPE_REGULAR
        private var requireNonEmptyUseCases: Boolean = true
        private var initialEnabledUseCases: List<UseCase>? = null

        public constructor(vararg useCases: UseCase) : this(useCases.toList())

        @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
        public constructor(sessionConfig: SessionConfig) : this(sessionConfig.useCases) {
            viewPort = sessionConfig.viewPort
            effects = sessionConfig.effects.toMutableList()
            frameRateRange = sessionConfig.frameRateRange
            requiredFeatureGroup.addAll(sessionConfig.requiredFeatureGroup)
            preferredFeatureGroup.addAll(sessionConfig.preferredFeatureGroup)
            isAutoRotationEnabled = sessionConfig.isAutoRotationEnabled
            colorSpace = sessionConfig.colorSpace
            cameraFilter = sessionConfig.cameraFilter
            sessionType = sessionConfig.sessionType
            requireNonEmptyUseCases = sessionConfig.requireNonEmptyUseCases
            if (sessionConfig.isInitialEnabledUseCasesSet) {
                initialEnabledUseCases = sessionConfig.initialEnabledUseCases
            }
        }

        /**
         * Sets the initial subset of [UseCase]s enabled for streaming when the session starts.
         *
         * All [UseCase]s passed to the [Builder] constructor are configured in the underlying
         * camera capture session, while only the [UseCase]s specified here initially receive camera
         * frames. The active set of enabled [UseCase]s can later be updated at runtime via
         * [CameraControl.setEnabledUseCasesAsync] without reconfiguring the capture session.
         *
         * Specifying an initial subset via this method pre-configures the session for dynamic
         * [UseCase] switching (including any internal repeating stream needed when switching to a
         * non-repeating subset such as [ImageCapture] alone). Dynamic [UseCase] switching is only
         * supported for regular sessions without camera extensions, camera filters, feature groups,
         * or zero-shutter lag ([ImageCapture.CAPTURE_MODE_ZERO_SHUTTER_LAG]).
         * [CameraInfo.isSessionConfigSupported] verifies whether the bound [useCases] and the
         * configured [initialEnabledUseCases] subset are supported by the device; switching later
         * via [CameraControl.setEnabledUseCasesAsync] to a subset without a repeating stream
         * requires the device to support an additional internal repeating stream alongside all
         * bound [useCases] (to verify a non-repeating target subset in advance, pass that subset to
         * [setInitialEnabledUseCases] when querying [CameraInfo.isSessionConfigSupported]). If the
         * initial subset has no repeating stream and the camera device cannot support an additional
         * internal repeating stream alongside all bound [useCases], a bound repeating [UseCase]
         * (such as [Preview]) may remain active in the capture session to maintain 3A convergence.
         *
         * @param useCases The initial subset of [UseCase]s to enable. Must not be empty and must be
         *   a subset of the [SessionConfig]'s [useCases].
         * @return The [Builder] instance, allowing for method chaining.
         */
        // TODO: b/532362193 - Make this public in next alpha
        @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
        public fun setInitialEnabledUseCases(vararg useCases: UseCase): Builder =
            setInitialEnabledUseCases(useCases.toList())

        /**
         * Sets the initial subset of [UseCase]s enabled for streaming when the session starts.
         *
         * @param useCases The initial subset of [UseCase]s to enable. Must not be empty and must be
         *   a subset of the [SessionConfig]'s [useCases].
         * @return The [Builder] instance, allowing for method chaining.
         */
        // TODO: b/532362193 - Make this public in next alpha
        @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
        public fun setInitialEnabledUseCases(useCases: List<UseCase>): Builder {
            this.initialEnabledUseCases = useCases.toList()
            return this
        }

        /** Sets the [ViewPort] to be applied on the camera session. */
        public fun setViewPort(viewPort: ViewPort): Builder {
            this.viewPort = viewPort
            return this
        }

        /** Adds a [CameraEffect] to be applied on the camera session. */
        public fun addEffect(effect: CameraEffect): Builder {
            this.effects.add(effect)
            return this
        }

        /**
         * Sets the frame rate range for the camera session.
         *
         * See [SessionConfig.frameRateRange] for more details.
         *
         * @param frameRateRange The frame rate range to be applied on the camera session.
         */
        public fun setFrameRateRange(frameRateRange: Range<Int>): Builder {
            this.frameRateRange = frameRateRange
            return this
        }

        /**
         * Sets the list of [GroupableFeature] that are mandatory for the camera configuration.
         *
         * If any of the features is not supported or if the features are not supported together as
         * a combination, an [IllegalArgumentException] will be thrown when the [SessionConfig] is
         * bound to a lifecycle (e.g. when the
         * `androidx.camera.lifecycle.ProcessCameraProvider.bindToLifecycle` API is invoked).
         *
         * To avoid setting an unsupported feature as required, the [setPreferredFeatureGroup] API
         * can be used since the features from the preferred features are selected on a best-effort
         * basis according to the priority defined by the ordering of features in the list.
         * Alternatively, the [CameraInfo.isSessionConfigSupported] API can be used before binding
         * to check if the features are supported or not.
         *
         * Unlike the [setPreferredFeatureGroup] API, the order of the features doesn't matter for
         * this API since each and every one of these features must be configured.
         *
         * See the [SessionConfig] documentation for all of the constraints related to this API.
         *
         * @param features The vararg of `GroupableFeature` objects to add to the required features.
         * @return The [Builder] instance, allowing for method chaining.
         * @see GroupableFeature
         */
        public fun setRequiredFeatureGroup(vararg features: GroupableFeature): Builder {
            requiredFeatureGroup.clear()
            requiredFeatureGroup.addAll(features)
            return this
        }

        /**
         * Sets the list of preferred [GroupableFeature], ordered by priority in descending order.
         *
         * Features are evaluated for support based on this specified priority. The feature with a
         * lower index (listed first) is considered higher priority. The system attempts to enable
         * preferred features on a best-effort basis:
         * - It starts with the highest priority feature.
         * - If a feature is supported (considering device capabilities and any other already
         *   selected preferred features or required features), it's added to the selection.
         * - If a preferred feature is *not* supported, it's skipped, and the system proceeds to
         *   evaluate the next feature in the preferred list.
         *
         * For example, consider the following scenarios where [SessionConfig.requiredFeatureGroup]
         * is empty:
         *
         * |Preferred List                  |Device Support              |Selected Features       |
         * |--------------------------------|----------------------------|------------------------|
         * |`[HDR_HLG10, FPS_60, ULTRA_HDR]`|HLG10 + 60 FPS not supported|`[HDR_HLG10, ULTRA_HDR]`|
         * |`[FPS_60, HDR_HLG10, ULTRA_HDR]`|HLG10 + 60 FPS not supported|`[FPS_60, ULTRA_HDR]`   |
         * |`[HDR_HLG10, FPS_60, ULTRA_HDR]`|HLG10 is not supported      |`[FPS_60, ULTRA_HDR]`   |
         * |`[HDR_HLG10, FPS_60]`           |Both supported together     |`[HDR_HLG10, FPS_60]`   |
         *
         * The final set of selected features will be notified to the listener set by the
         * [SessionConfig.setFeatureSelectionListener] API.
         *
         * See the [SessionConfig] documentation for all of the constraints related to this API.
         *
         * @param features The list of preferred features, ordered by preference.
         * @return The [Builder] instance, allowing for method chaining.
         * @see GroupableFeature
         * @see SessionConfig
         */
        public fun setPreferredFeatureGroup(vararg features: GroupableFeature): Builder {
            preferredFeatureGroup.clear()
            preferredFeatureGroup.addAll(features)
            return this
        }

        /**
         * Sets whether to use auto rotation.
         *
         * When enabled, CameraX will monitor the device motion sensor and set the target rotation
         * for [ImageCapture], `VideoCapture` and [ImageAnalysis].
         */
        public fun setAutoRotationEnabled(autoRotationEnabled: Boolean): Builder {
            this.isAutoRotationEnabled = autoRotationEnabled
            return this
        }

        /**
         * Sets the desired [ColorSpace] for the camera session.
         *
         * Non-sRGB color spaces (such as [ColorSpace.DISPLAY_P3]) require Android 14 (API 34) or
         * higher and hardware support for the bound [UseCase] combination. Use
         * [CameraInfo.getSupportedColorSpaces] to verify which color spaces are supported for the
         * target [DynamicRange] before setting this option, and use
         * [CameraInfo.isSessionConfigSupported] to validate the complete [SessionConfig] before
         * binding (binding an unsupported color space throws [IllegalArgumentException]).
         *
         * @param colorSpace The desired [ColorSpace], or [ColorSpace.UNSPECIFIED] to let the camera
         *   device select its default color space.
         * @return The [Builder] instance, allowing for method chaining.
         * @see CameraInfo.getSupportedColorSpaces
         * @see CameraInfo.isSessionConfigSupported
         */
        // TODO: b/561876511 - Make this public
        @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
        public fun setColorSpace(colorSpace: ColorSpace): Builder {
            this.colorSpace = colorSpace
            return this
        }

        /** Builds a [SessionConfig] from the current configuration. */
        public fun build(): SessionConfig {
            return SessionConfig(
                useCases = useCases,
                viewPort = viewPort,
                effects = effects.toList(),
                frameRateRange = frameRateRange,
                requiredFeatureGroup = requiredFeatureGroup.toSet(),
                preferredFeatureGroup = preferredFeatureGroup.toList(),
                isAutoRotationEnabled = isAutoRotationEnabled,
                colorSpace = colorSpace,
                cameraFilter = cameraFilter,
                sessionType =
                    interopMutableConfig.retrieveOption(
                        UseCaseConfig.OPTION_SESSION_TYPE,
                        sessionType,
                    ) ?: sessionType,
                requireNonEmptyUseCases = requireNonEmptyUseCases,
                interopConfig = OptionsBundle.from(interopMutableConfig),
                initialEnabledUseCases = initialEnabledUseCases,
            )
        }
    }
}

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class LegacySessionConfig(
    useCases: List<UseCase>,
    viewPort: ViewPort? = null,
    effects: List<CameraEffect> = emptyList(),
) : SessionConfig(useCases, viewPort, effects, isLegacy = true, requireNonEmptyUseCases = false) {
    public constructor(
        useCaseGroup: UseCaseGroup
    ) : this(useCaseGroup.useCases, useCaseGroup.viewPort, useCaseGroup.effects)
}

/** Scope class for [SessionConfig] configuration DSL. */
@CameraXDsl
public class SessionConfigScope
internal constructor(
    useCases: List<UseCase>,
    @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public val builder: SessionConfig.Builder = SessionConfig.Builder(useCases),
) {

    internal constructor(vararg useCases: UseCase) : this(useCases.toList())

    private var _initialEnabledUseCases: List<UseCase> = useCases.distinct()

    /** The initial subset of [UseCase]s enabled for streaming when the session starts. */
    // TODO: b/532362193 - Make this public in next alpha
    @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    @set:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    @get:NonNull
    @set:NonNull
    public var initialEnabledUseCases: List<UseCase>
        get() = _initialEnabledUseCases
        set(value) {
            _initialEnabledUseCases = value.distinct()
            builder.setInitialEnabledUseCases(value)
        }

    private var _viewPort: ViewPort? = null

    /**
     * The [ViewPort] to be applied on the camera session.
     *
     * Note: Setting this property to `null` is a no-op on the underlying [SessionConfig.Builder]
     * because [SessionConfig.Builder.setViewPort] requires a non-null [ViewPort].
     *
     * @see SessionConfig.Builder.setViewPort
     */
    @get:Nullable
    @set:Nullable
    public var viewPort: ViewPort?
        get() = _viewPort
        set(value) {
            _viewPort = value
            if (value != null) {
                builder.setViewPort(value)
            }
        }

    private val _effects: MutableList<CameraEffect> = mutableListOf()

    /** The list of [CameraEffect] to be applied on the camera session. */
    @get:NonNull
    @set:NonNull
    public var effects: List<CameraEffect>
        get() = _effects.toList()
        set(value) {
            _effects.clear()
            _effects.addAll(value)
            builder.effects.clear()
            builder.effects.addAll(value)
        }

    private var _frameRateRange: Range<Int> = FRAME_RATE_RANGE_UNSPECIFIED

    /** The desired frame rate range for the camera session. */
    @get:NonNull
    @set:NonNull
    public var frameRateRange: Range<Int>
        get() = _frameRateRange
        set(value) {
            _frameRateRange = value
            builder.setFrameRateRange(value)
        }

    private var _requiredFeatureGroup: Set<GroupableFeature> = emptySet()

    /** The set of [GroupableFeature] that are mandatory for the camera configuration. */
    @get:NonNull
    @set:NonNull
    public var requiredFeatureGroup: Set<GroupableFeature>
        get() = _requiredFeatureGroup
        set(value) {
            _requiredFeatureGroup = value
            builder.setRequiredFeatureGroup(*value.toTypedArray())
        }

    private var _preferredFeatureGroup: List<GroupableFeature> = emptyList()

    /** The list of preferred [GroupableFeature], ordered by priority in descending order. */
    @get:NonNull
    @set:NonNull
    public var preferredFeatureGroup: List<GroupableFeature>
        get() = _preferredFeatureGroup
        set(value) {
            _preferredFeatureGroup = value
            builder.setPreferredFeatureGroup(*value.toTypedArray())
        }

    private var _isAutoRotationEnabled: Boolean = false

    /** Whether to use auto rotation. */
    @get:NonNull
    @set:NonNull
    public var isAutoRotationEnabled: Boolean
        get() = _isAutoRotationEnabled
        set(value) {
            _isAutoRotationEnabled = value
            builder.setAutoRotationEnabled(value)
        }

    private var _colorSpace: ColorSpace = ColorSpace.UNSPECIFIED

    /**
     * The desired [ColorSpace] for the camera session.
     *
     * @see SessionConfig.Builder.setColorSpace
     */
    // TODO: b/561876511 - Make this public
    @get:NonNull
    @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    @set:NonNull
    @set:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public var colorSpace: ColorSpace
        get() = _colorSpace
        set(value) {
            _colorSpace = value
            builder.setColorSpace(value)
        }

    internal fun build(): SessionConfig = builder.build()
}

/**
 * Creates a [SessionConfig] using a Kotlin DSL.
 *
 * Example usage:
 * ```
 * val sessionConfig = sessionConfig(useCases) {
 *     isAutoRotationEnabled = true
 *     viewPort = viewPort
 * }
 * ```
 *
 * @param useCases The list of [UseCase] to be attached to the camera.
 * @param block A lambda to configure the [SessionConfigScope].
 */
public fun sessionConfig(
    useCases: List<UseCase>,
    block: SessionConfigScope.() -> Unit,
): SessionConfig = SessionConfigScope(useCases).apply(block).build()
