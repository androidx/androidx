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

package androidx.wear.compose.material3.onehandedgesture

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Resources
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.view.Display
import android.view.View
import android.view.ViewGroup
import androidx.annotation.DrawableRes
import androidx.annotation.VisibleForTesting
import androidx.collection.MutableIntObjectMap
import androidx.collection.intListOf
import androidx.collection.mutableIntObjectMapOf
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.compositionLocalWithComputedDefaultOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.AndroidUiDispatcher
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.center
import androidx.compose.ui.unit.toOffset
import androidx.compose.ui.util.fastAny
import androidx.compose.ui.util.fastFirstOrNull
import androidx.compose.ui.util.fastForEach
import androidx.core.content.ContextCompat
import androidx.wear.compose.material3.R
import androidx.wear.utils.WearApiVersionHelper
import com.google.wear.Sdk
import com.google.wear.input.ForegroundGestureSubscriptionParams
import com.google.wear.input.GestureDescriptor
import com.google.wear.input.GestureEvent
import com.google.wear.input.GestureInputManager
import java.util.function.Consumer
import kotlin.collections.mutableMapOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

/**
 * A [androidx.compose.runtime.CompositionLocal] used to provide the [OneHandedGestureManager]
 * instance throughout the Composable hierarchy.
 */
internal val LocalOneHandedGestureManager: ProvidableCompositionLocal<OneHandedGestureManager> =
    compositionLocalWithComputedDefaultOf {
        if (cachedGestureManager == null) {
            cachedGestureManager =
                OneHandedGestureManagerImpl(
                    displayMonitor = DisplayMonitorImpl(LocalContext.currentValue)
                )
        }
        cachedGestureManager!!
    }

internal interface OneHandedGestureManager {
    /**
     * Registers a one-handed gesture, replacing any existing registration for the same [owner].
     *
     * @param view The [View] containing the gesturable content.
     * @param owner Identity token (compared by reference) identifying the caller's registration, so
     *   multiple registrations with equal [OneHandedGestureConfiguration]s remain independent.
     * @param haptic Provides the current [HapticFeedback] to trigger events, or null if the gesture
     *   node is not attached.
     * @param gestureConfiguration The [OneHandedGestureConfiguration] defining the gesture.
     * @param onGestureLabel A label used for accessibility or debugging purposes.
     * @param onGestureAvailable Callback invoked to signal that the gesture indicator should be
     *   displayed.
     * @param onGesture The suspend callback invoked when the gesture is triggered, providing the
     *   [Offset] of the interaction.
     * @param isActive Whether the UI component that triggers the gesture is active.
     * @param size The size of the UI component that triggers the gesture.
     * @param showIndicatorDelayMillis The delay, in milliseconds, before [onGestureAvailable] is
     *   invoked.
     */
    fun registerGesture(
        view: View,
        owner: Any,
        haptic: () -> HapticFeedback?,
        gestureConfiguration: OneHandedGestureConfiguration,
        enabledInAmbient: Boolean,
        onGestureLabel: String?,
        onGestureAvailable: () -> Unit,
        onGesture: suspend (centerOffset: Offset) -> Unit,
        isActive: () -> Boolean,
        size: () -> IntSize,
        showIndicatorDelayMillis: Long,
    )

    /**
     * Unregisters a previously registered one-handed gesture.
     *
     * This stops the application from listening for the specified gesture registration.
     *
     * @param view The [View] containing the gesturable content.
     * @param owner Identity token (compared by reference) passed to [registerGesture].
     */
    fun unregisterGesture(view: View, owner: Any)

    /**
     * Updates a registered one-handed gesture.
     *
     * @param view The [View] containing the gesturable content.
     * @param owner Identity token (compared by reference) passed to [registerGesture].
     * @param newGestureConfiguration The new [OneHandedGestureConfiguration] to apply.
     * @param newOnGestureLabel An updated label for accessibility or debugging.
     * @param newOnGestureAvailable The updated callback invoked to signal that the gesture
     *   indicator should be displayed.
     * @param newOnGesture The updated callback to be invoked when the gesture is triggered.
     * @param newShowIndicatorDelayMillis The updated delay, in milliseconds, before
     *   [newOnGestureAvailable] is invoked.
     */
    fun updateGesture(
        view: View,
        owner: Any,
        newGestureConfiguration: OneHandedGestureConfiguration,
        newEnabledInAmbient: Boolean,
        newOnGestureLabel: String?,
        newOnGestureAvailable: () -> Unit,
        newOnGesture: suspend (centerOffset: Offset) -> Unit,
        newShowIndicatorDelayMillis: Long,
    )

    /**
     * Notifies the system that gestures should be re-evaluated, typically due to changes in the UI
     * hierarchy.
     *
     * Call this when the layout changes, for example, when a new Composable that supports
     * one-handed gestures becomes visible, to ensure the correct indicator is displayed based on
     * the updated priorities.
     *
     * @param view The [View] containing the gesturable content.
     */
    fun invalidateGestures(view: View)

    /**
     * Tells the gesture manager what kind of indicator is being used for this configuration
     *
     * @param gestureConfiguration The [OneHandedGestureConfiguration] used to coordinate between
     *   the gesture manager and the indicator.
     * @param isFloating True if the indicator draws outside the boundary of its associated UI
     *   element (e.g., scroll indicator hints rendered adjacent to the track). False if the
     *   indicator is completely contained within the element's layout bounds (e.g., button hints).
     * @param duration The fixed duration of the gesture indicator animation, or `null` when
     *   completion is driven by a platform [android.graphics.drawable.AnimatedVectorDrawable]
     *   callback.
     */
    fun registerGestureIndicator(
        gestureConfiguration: OneHandedGestureConfiguration,
        isFloating: Boolean,
        duration: kotlin.time.Duration?,
    )

    /**
     * Unregisters a previously registered gesture indicator for [gestureConfiguration].
     *
     * @param gestureConfiguration The [OneHandedGestureConfiguration] whose indicator is leaving
     *   composition or updating.
     */
    fun unregisterGestureIndicator(gestureConfiguration: OneHandedGestureConfiguration)

    /**
     * Notifies the manager that a gesture indicator has been successfully displayed to the user.
     *
     * This acts as an acknowledgment callback and allows the manager to track presentation state
     * and manage indicator display limits.
     *
     * @param gestureConfiguration The [OneHandedGestureConfiguration] whose indicator was
     *   presented.
     */
    fun notifyIndicatorShown(gestureConfiguration: OneHandedGestureConfiguration)

    /**
     * Runs the gesture indicator animation [block].
     *
     * The [block] is not run if the display is not on (e.g. in ambient mode or with the screen
     * off), and it is cancelled if the display leaves the on state while it is running, as the user
     * can't see the indicator. In both cases this function returns normally.
     *
     * @param block The indicator animation.
     */
    suspend fun runIndicator(block: suspend CoroutineScope.() -> Unit)

    /**
     * Retrieves the gesture indicator data for the specified [OneHandedGestureConfiguration].
     *
     * @param gestureConfiguration The [OneHandedGestureConfiguration] to look up.
     * @return The registered indicator duration, or null if not found.
     */
    fun getRegisteredGestureIndicator(
        gestureConfiguration: OneHandedGestureConfiguration
    ): RegisteredIndicator?

    /**
     * Retrieves the bound SDK gesture and optional OEM-customizable hint drawable resource for the
     * given [action] and [isFloating] hint style.
     *
     * @param context The [Context] used to initialize the Wear SDK gesture manager if needed.
     * @param action The [OneHandedGestureAction] whose hint is being requested.
     * @param isFloating True if the indicator draws outside the boundary of its associated UI
     *   element (overlay style), false otherwise.
     * @return A [GestureHint] containing the bound SDK gesture (or `GestureEvent.GESTURE_UNKNOWN`)
     *   and the system-provided [GestureHintDrawable] if available.
     */
    fun getGestureHint(
        context: Context,
        action: OneHandedGestureAction,
        isFloating: Boolean,
    ): GestureHint
}

internal class OneHandedGestureManagerImpl(
    private val displayMonitor: DisplayMonitor,
    val scope: CoroutineScope = CoroutineScope(SupervisorJob() + AndroidUiDispatcher.Main),
    val gestureInputManager: SdkGestureInputManager = SdkGestureInputManagerImpl(),
) : OneHandedGestureManager {

    /** Map of registered gestures per View */
    private val gestureRegistries = mutableMapOf<View, GestureRegistry>()

    /** Map of registered gesture configuration to ref-counted RegisteredIndicator values */
    private val indicatorRegistry =
        mutableMapOf<OneHandedGestureConfiguration, RefCountedIndicator>()

    override fun registerGesture(
        view: View,
        owner: Any,
        haptic: () -> HapticFeedback?,
        gestureConfiguration: OneHandedGestureConfiguration,
        enabledInAmbient: Boolean,
        onGestureLabel: String?,
        onGestureAvailable: () -> Unit,
        onGesture: suspend (centerOffset: Offset) -> Unit,
        isActive: () -> Boolean,
        size: () -> IntSize,
        showIndicatorDelayMillis: Long,
    ) {
        val gestureRegistry =
            gestureRegistries.getOrPut(
                key = view,
                defaultValue = {
                    GestureRegistry(
                        view,
                        scope,
                        gestureInputManager,
                        isOverlayProvider = { config ->
                            indicatorRegistry[config]?.indicator?.isFloating ?: false
                        },
                        isDisplayOn = { displayMonitor.isDisplayOn },
                    )
                },
            )

        gestureRegistry.register(
            owner,
            haptic,
            gestureConfiguration,
            enabledInAmbient,
            onGestureLabel,
            onGestureAvailable,
            onGesture,
            isActive,
            size,
            showIndicatorDelayMillis,
        )
    }

    override fun unregisterGesture(view: View, owner: Any) {
        gestureRegistries[view]?.let { gestureRegistry ->
            gestureRegistry.unregister(owner)

            if (gestureRegistry.numberOfRegisteredGestures == 0) {
                gestureRegistry.dispose()
                gestureRegistries.remove(view)
            }
        }
    }

    override fun updateGesture(
        view: View,
        owner: Any,
        newGestureConfiguration: OneHandedGestureConfiguration,
        newEnabledInAmbient: Boolean,
        newOnGestureLabel: String?,
        newOnGestureAvailable: () -> Unit,
        newOnGesture: suspend (centerOffset: Offset) -> Unit,
        newShowIndicatorDelayMillis: Long,
    ) {
        gestureRegistries[view]?.update(
            owner,
            newGestureConfiguration,
            newEnabledInAmbient,
            newOnGestureLabel,
            newOnGestureAvailable,
            newOnGesture,
            newShowIndicatorDelayMillis,
        )
    }

    override fun registerGestureIndicator(
        gestureConfiguration: OneHandedGestureConfiguration,
        isFloating: Boolean,
        duration: kotlin.time.Duration?,
    ) {
        val newValue = RegisteredIndicator(isFloating, duration)

        val current = indicatorRegistry[gestureConfiguration]
        if (current != null) {
            require(current.indicator == newValue) {
                "Incompatible Gesture Indicators registered for the same OneHandedGestureConfiguration - see $gestureConfiguration"
            }
            current.refCount++
        } else {
            indicatorRegistry[gestureConfiguration] = RefCountedIndicator(newValue)
        }
    }

    override fun unregisterGestureIndicator(gestureConfiguration: OneHandedGestureConfiguration) {
        val current = indicatorRegistry[gestureConfiguration] ?: return
        current.refCount--
        if (current.refCount <= 0) {
            indicatorRegistry.remove(gestureConfiguration)
        }
    }

    override fun invalidateGestures(view: View) {
        gestureRegistries[view]?.invalidate()
    }

    override fun notifyIndicatorShown(gestureConfiguration: OneHandedGestureConfiguration) {
        // An indicator that finished while the display was not on (e.g. in ambient mode) was not
        // seen by the user, so it must not count towards the indicator display limits.
        if (!displayMonitor.isDisplayOn) {
            return
        }

        gestureInputManager.notifyIndicatorShown(
            gestureConfiguration.gestureId,
            toSdkGestureAction(gestureConfiguration.action),
        )
    }

    override suspend fun runIndicator(block: suspend CoroutineScope.() -> Unit) {
        // Don't show the indicator when the display is not on (e.g. in ambient mode).
        if (!displayMonitor.isDisplayOn) {
            return
        }

        coroutineScope {
            ensureActive()
            val indicatorJob = launch(start = CoroutineStart.LAZY, block = block)
            val unregister = displayMonitor.registerDisplayOffHandler { indicatorJob.cancel() }
            try {
                // Re-check after registering in case the display turned off before the listener
                // was registered.
                if (!displayMonitor.isDisplayOn) {
                    indicatorJob.cancel()
                    return@coroutineScope
                }
                indicatorJob.start()
                indicatorJob.join()
            } finally {
                unregister()
            }
        }
    }

    override fun getRegisteredGestureIndicator(
        gestureConfiguration: OneHandedGestureConfiguration
    ): RegisteredIndicator? {
        return indicatorRegistry[gestureConfiguration]?.indicator
    }

    private data class RefCountedIndicator(
        val indicator: RegisteredIndicator,
        var refCount: Int = 1,
    )

    override fun getGestureHint(
        context: Context,
        action: OneHandedGestureAction,
        isFloating: Boolean,
    ): GestureHint {
        if (!gestureInputManager.isAvailable(context)) {
            return GestureHint(GestureEvent.GESTURE_UNKNOWN, null)
        }
        val sdkGesture =
            gestureInputManager.getGestureForAction(
                toSdkGestureAction(action),
                requireEnabled = false,
            )
        val hintDrawable =
            if (sdkGesture != GestureEvent.GESTURE_UNKNOWN) {
                gestureInputManager.getGestureHintDrawable(sdkGesture, isOverlay = isFloating)
            } else {
                null
            }
        return GestureHint(sdkGesture, hintDrawable)
    }
}

internal class GestureRegistry(
    private val view: View,
    private val scope: CoroutineScope,
    private val gestureInputManager: SdkGestureInputManager,
    private val isOverlayProvider: (OneHandedGestureConfiguration) -> Boolean,
    private val isDisplayOn: () -> Boolean,
) {
    val numberOfRegisteredGestures: Int
        get() = registeredGestures.size

    private val gestureAccessibilityAnnouncer: GestureAccessibilityAnnouncer =
        GestureAccessibilityAnnouncer(view, gestureInputManager)

    fun register(
        owner: Any,
        haptic: () -> HapticFeedback?,
        gestureConfiguration: OneHandedGestureConfiguration,
        enabledInAmbient: Boolean,
        onGestureLabel: String?,
        onGestureAvailable: () -> Unit,
        onGesture: suspend (centerOffset: Offset) -> Unit,
        isActive: () -> Boolean,
        size: () -> IntSize,
        showIndicatorDelayMillis: Long,
    ) {
        registerAt(
            existingIndex = indexOfOwner(owner),
            owner = owner,
            haptic = haptic,
            gestureConfiguration = gestureConfiguration,
            enabledInAmbient = enabledInAmbient,
            onGestureLabel = onGestureLabel,
            onGestureAvailable = onGestureAvailable,
            onGesture = onGesture,
            isActive = isActive,
            size = size,
            showIndicatorDelayMillis = showIndicatorDelayMillis,
        )
    }

    fun unregister(owner: Any) {
        val index = indexOfOwner(owner)
        if (index == -1) return
        val removed = registeredGestures.removeAt(index)
        gestureAccessibilityAnnouncer.detach(removed.gestureConfiguration.action)
        invalidate()
    }

    fun update(
        owner: Any,
        newGestureConfiguration: OneHandedGestureConfiguration,
        newEnabledInAmbient: Boolean,
        newOnGestureLabel: String?,
        newOnGestureAvailable: () -> Unit,
        newOnGesture: suspend (centerOffset: Offset) -> Unit,
        newShowIndicatorDelayMillis: Long,
    ) {
        val index = indexOfOwner(owner)
        if (index == -1) return
        val existing = registeredGestures[index]

        registerAt(
            existingIndex = index,
            owner = owner,
            haptic = existing.haptic,
            gestureConfiguration = newGestureConfiguration,
            enabledInAmbient = newEnabledInAmbient,
            onGestureLabel = newOnGestureLabel,
            onGestureAvailable = newOnGestureAvailable,
            onGesture = newOnGesture,
            isActive = existing.isActive,
            size = existing.size,
            showIndicatorDelayMillis = newShowIndicatorDelayMillis,
        )
    }

    @SuppressLint("ListIterator")
    fun invalidate() {
        showIndicatorJob?.cancel()

        if (!gestureInputManager.isAvailable(view.context)) {
            // Nothing to be done if device doesn't support gestures
            return
        }

        supportedSdkGestureActions.forEach { sdkGestureAction ->
            resubscribeToSdkGestureActionIfNeeded(sdkGestureAction)
        }

        showIndicatorJob = scope.launch {
            // Make a copy of registeredGestures, because emitting Indicate() might modify the
            // list
            val snapshot = registeredGestures.toList()

            val prioritizedGestures = mutableListOf<RegisteredGesture>()
            supportedSdkGestureActions.forEach { sdkAction ->
                val gestureAction = fromSdkGestureAction(sdkAction)
                // Since gestures are sorted by priority, the first visible gesture corresponds
                // to the highest priority.
                val priority =
                    snapshot
                        .fastFirstOrNull { gesture ->
                            gesture.isActive() &&
                                gesture.gestureConfiguration.action == gestureAction
                        }
                        ?.gestureConfiguration
                        ?.priority

                snapshot.fastForEach { gesture ->
                    val gestureConfig = gesture.gestureConfiguration
                    if (
                        gestureConfig.priority == priority &&
                            gestureConfig.action == gestureAction &&
                            gesture.isActive()
                    ) {
                        prioritizedGestures.add(gesture)
                    }
                }
            }

            // Process the gestures in order of increasing delay, waiting only for the remaining
            // time before each one, so that the delays are not cumulative.
            prioritizedGestures.sortBy { gesture -> gesture.showIndicatorDelayMillis }
            var elapsedMillis = 0L
            prioritizedGestures.fastForEach { gesture ->
                delay(maxOf(0L, gesture.showIndicatorDelayMillis - elapsedMillis))
                elapsedMillis = gesture.showIndicatorDelayMillis

                // Don't query or show the indicator while the user can't see it (e.g. in ambient
                // mode), so that it isn't counted as shown.
                if (!isDisplayOn()) {
                    return@fastForEach
                }

                val gestureConfig = gesture.gestureConfiguration
                // Check whether to show the indicator, based on whether it is an
                // overlay(goes outside the bounds of the component) and frequency
                // settings.
                if (
                    gestureInputManager.shouldShowIndicator(
                        gestureConfig.gestureId,
                        toSdkGestureAction(gestureConfig.action),
                        isOverlayProvider(gestureConfig),
                    )
                ) {
                    // In this callback, the developer should call
                    // state.onShowIndicator()
                    // We only call this when the GestureInputManager confirms that
                    // the indicator should be shown.
                    gesture.onGestureAvailable()
                }

                gestureAccessibilityAnnouncer.announce(
                    gesture.gestureConfiguration,
                    gesture.onGestureLabel,
                )
            }
        }
    }

    fun dispose() {
        showIndicatorJob?.cancel()
    }

    private fun registerAt(
        existingIndex: Int,
        owner: Any,
        haptic: () -> HapticFeedback?,
        gestureConfiguration: OneHandedGestureConfiguration,
        enabledInAmbient: Boolean,
        onGestureLabel: String?,
        onGestureAvailable: () -> Unit,
        onGesture: suspend (centerOffset: Offset) -> Unit,
        isActive: () -> Boolean,
        size: () -> IntSize,
        showIndicatorDelayMillis: Long,
    ) {
        val existing = if (existingIndex != -1) registeredGestures[existingIndex] else null
        if (
            existing == null || existing.gestureConfiguration.action != gestureConfiguration.action
        ) {
            gestureAccessibilityAnnouncer.attach(gestureConfiguration.action)
            if (existing != null) {
                gestureAccessibilityAnnouncer.detach(existing.gestureConfiguration.action)
            }
        }
        val newEntry =
            RegisteredGesture(
                owner,
                haptic,
                gestureConfiguration,
                enabledInAmbient,
                onGestureLabel,
                onGestureAvailable,
                onGesture,
                isActive,
                size,
                isOverlayProvider,
                showIndicatorDelayMillis,
            )
        if (existingIndex != -1) {
            registeredGestures[existingIndex] = newEntry
        } else {
            registeredGestures.add(newEntry)
        }
        registeredGestures.sortWith { gesture1, gesture2 ->
            gesture2.gestureConfiguration.priority.value -
                gesture1.gestureConfiguration.priority.value
        }

        invalidate()
    }

    /**
     * Checks if enabledInAmbient for currently prioritized gesture action has changed and
     * resubscribes if it does, or unsubscribes and clears its accessibility announcement when no
     * active gesture remains.
     */
    private fun resubscribeToSdkGestureActionIfNeeded(sdkGestureAction: Int) {
        val gestureAction = fromSdkGestureAction(sdkGestureAction)
        val enabledInAmbient = isEnabledInAmbient(gestureAction)

        if (!shouldListenToGesture(gestureAction)) {
            unsubscribeFromSdkGestureAction(sdkGestureAction)
            gestureAccessibilityAnnouncer.clear(gestureAction)
        } else if (enabledInAmbient != gestureActionIsAmbientEnabled[gestureAction.value]) {
            unsubscribeFromSdkGestureAction(sdkGestureAction)
            subscribeToSdkGestureAction(sdkGestureAction)
        }
    }

    /**
     * If there are multiple gestures with the same priority, check if any of them are enabled in
     * ambient
     */
    private fun isEnabledInAmbient(action: OneHandedGestureAction): Boolean {
        val priority =
            registeredGestures
                .fastFirstOrNull { gesture ->
                    gesture.gestureConfiguration.action == action && gesture.isActive()
                }
                ?.gestureConfiguration
                ?.priority
        return priority?.let { prio ->
            registeredGestures.fastAny { gesture ->
                gesture.gestureConfiguration.priority == prio &&
                    gesture.isActive() &&
                    gesture.enabledInAmbient
            }
        } ?: false
    }

    private fun subscribeToSdkGestureAction(sdkGestureAction: Int) {
        val gestureAction = fromSdkGestureAction(sdkGestureAction)
        if (!shouldListenToGesture(gestureAction)) {
            return
        }

        val enabledInAmbient = isEnabledInAmbient(gestureAction)
        gestureActionIsAmbientEnabled[gestureAction.value] = enabledInAmbient
        gestureInputManager.subscribeToSdkGestureAction(
            view,
            sdkGestureAction,
            enabledInAmbient,
            onGesture = { action -> handleAction(action) },
        )
    }

    private fun unsubscribeFromSdkGestureAction(sdkGestureAction: Int) {
        val gestureAction = fromSdkGestureAction(sdkGestureAction)
        gestureInputManager.unsubscribeFromSdkGestureAction(view, sdkGestureAction)
        gestureActionIsAmbientEnabled.remove(gestureAction.value)
    }

    @SuppressLint("ListIterator")
    private fun handleAction(sdkGestureAction: Int) {
        scope.launch {
            val gestureAction = fromSdkGestureAction(sdkGestureAction)

            // Make a copy of registeredGestures, because invoking onGesture() might modify the list
            val snapshot = registeredGestures.toList()

            // Since registeredGestures are sorted by priority, the first element that is
            // both visible and matches the requested action will have the highest priority
            val priority =
                snapshot
                    .fastFirstOrNull { gesture ->
                        gesture.isActive() && gesture.gestureConfiguration.action == gestureAction
                    }
                    ?.gestureConfiguration
                    ?.priority

            // Trigger all the visible gestures for the highest priority
            var hapticDone = false
            snapshot.fastForEach { gesture ->
                if (
                    gesture.gestureConfiguration.priority == priority &&
                        gesture.gestureConfiguration.action == gestureAction &&
                        gesture.isActive()
                ) {
                    if (!hapticDone) {
                        gesture.haptic()?.let { haptic ->
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            hapticDone = true
                        }
                    }

                    gesture.onGesture(gesture.size().center.toOffset())
                    gestureInputManager.notifyGestureConsumed(
                        gesture.gestureConfiguration.gestureId,
                        toSdkGestureAction(gesture.gestureConfiguration.action),
                    )
                }
            }
        }
    }

    private fun indexOfOwner(owner: Any): Int {
        for (i in registeredGestures.indices) {
            if (registeredGestures[i].owner === owner) return i
        }
        return -1
    }

    /** Returns true if there are visible [action] gestures */
    private fun shouldListenToGesture(action: OneHandedGestureAction): Boolean {
        return registeredGestures.fastFirstOrNull { gesture ->
            gesture.gestureConfiguration.action == action && gesture.isActive()
        } != null
    }

    /** The list of [GestureEvent] actions that this system is capable of handling. */
    private val supportedSdkGestureActions =
        intListOf(GestureEvent.ACTION_PRIMARY, GestureEvent.ACTION_DISMISS)

    /** List of registered gestures, sorted by priority (descending). */
    private val registeredGestures: MutableList<RegisteredGesture> = mutableListOf()

    /**
     * Coroutine job that periodically evaluates the [registeredGestures] to identify the
     * highest-priority visible gesture and triggers its visual indicator.
     */
    var showIndicatorJob: Job? = null

    /** Tracks the 'ambientEnabled' state for each registered GestureAction */
    private val gestureActionIsAmbientEnabled: MutableIntObjectMap<Boolean> =
        mutableIntObjectMapOf()

    private class RegisteredGesture(
        val owner: Any,
        val haptic: () -> HapticFeedback?,
        val gestureConfiguration: OneHandedGestureConfiguration,
        val enabledInAmbient: Boolean,
        val onGestureLabel: String?,
        val onGestureAvailable: () -> Unit,
        val onGesture: suspend (centerOffset: Offset) -> Unit,
        val isActive: () -> Boolean,
        val size: () -> IntSize,
        private val isOverlayProvider: (OneHandedGestureConfiguration) -> Boolean,
        val showIndicatorDelayMillis: Long,
    ) {
        val isOverlay: Boolean
            get() = isOverlayProvider(gestureConfiguration)
    }
}

internal data class RegisteredIndicator(
    val isFloating: Boolean,
    val duration: kotlin.time.Duration?,
)

internal data class GestureHintDrawable(
    val resourcesPackageName: String,
    @DrawableRes val drawableResId: Int,
)

internal data class GestureHint(val sdkGesture: Int, val drawable: GestureHintDrawable?)

internal interface SdkGestureInputManager {
    fun isAvailable(context: Context): Boolean

    fun subscribeToSdkGestureAction(
        view: View,
        sdkGestureAction: Int,
        enabledInAmbient: Boolean,
        onGesture: (Int) -> Unit,
    )

    fun unsubscribeFromSdkGestureAction(view: View, sdkGestureAction: Int)

    fun notifyGestureConsumed(gestureId: String, sdkGestureAction: Int)

    fun shouldShowIndicator(gestureId: String, sdkGestureAction: Int, isOverlay: Boolean): Boolean

    fun notifyIndicatorShown(gestureId: String, sdkGestureAction: Int)

    /**
     * Returns the gesture (one of the `GestureEvent.GESTURE_*` values) that is currently bound to
     * [sdkGestureAction], or `GestureEvent.GESTURE_UNKNOWN` if it cannot be determined, the action
     * is not supported, or [requireEnabled] is true and the action is not enabled.
     */
    fun getGestureForAction(sdkGestureAction: Int, requireEnabled: Boolean = true): Int

    /**
     * Returns the system-provided, localized accessibility name of [sdkGesture] (for example
     * "Double pinch"), which may be customized by OEMs, or null if it is not available.
     */
    fun getGestureAccessibilityName(sdkGesture: Int): CharSequence?

    /**
     * Returns the system-provided, OEM-overridable hint drawable resource (package name and
     * drawable resource ID) for [sdkGesture] and [isOverlay], or null if it is not available.
     */
    fun getGestureHintDrawable(sdkGesture: Int, isOverlay: Boolean): GestureHintDrawable?
}

internal class SdkGestureInputManagerImpl : SdkGestureInputManager {
    private var gestureInputManager: GestureInputManager? = null
    private var gestureInputManagerAttemptedToBeCreated = false
    private val gestureConsumers = mutableMapOf<View, MutableIntObjectMap<Consumer<GestureEvent>>>()

    override fun isAvailable(context: Context): Boolean {
        createSdkWearManagerIfNeeded(context)
        return gestureInputManager != null
    }

    override fun notifyGestureConsumed(gestureId: String, sdkGestureAction: Int) {
        gestureInputManager?.notifyGestureConsumed(gestureId, sdkGestureAction)
    }

    override fun subscribeToSdkGestureAction(
        view: View,
        sdkGestureAction: Int,
        enabledInAmbient: Boolean,
        onGesture: (Int) -> Unit,
    ) {
        createSdkWearManagerIfNeeded(view.context)
        if (gestureInputManager?.isActionSupported(sdkGestureAction) != true) {
            return
        }

        val consumers = gestureConsumers.getOrPut(view) { mutableIntObjectMapOf() }
        consumers[sdkGestureAction] = Consumer<GestureEvent> { onGesture(sdkGestureAction) }
        if (WearApiVersionHelper.isApiVersionAtLeast(WearApiVersionHelper.WEAR_CINNAMON_BUN_0)) {
            gestureInputManager?.addGestureEventListener(
                ForegroundGestureSubscriptionParams.Builder(intArrayOf(sdkGestureAction), view)
                    .setAmbientSupported(enabledInAmbient)
                    .build(),
                ContextCompat.getMainExecutor(view.context.applicationContext),
                consumers[sdkGestureAction],
            )
        } else {
            gestureInputManager?.addGestureEventListener(
                intArrayOf(sdkGestureAction),
                view,
                ContextCompat.getMainExecutor(view.context.applicationContext),
                consumers[sdkGestureAction],
            )
        }
    }

    override fun unsubscribeFromSdkGestureAction(view: View, sdkGestureAction: Int) {
        if (gestureInputManager?.isActionSupported(sdkGestureAction) == true) {
            val consumer = gestureConsumers[view]?.get(sdkGestureAction)
            consumer?.run {
                gestureInputManager?.removeGestureEventListener(consumer)
                gestureConsumers[view]?.remove(sdkGestureAction)
                if (gestureConsumers[view]?.size == 0) {
                    gestureConsumers.remove(view)
                }
            }
        }
    }

    /** Determines whether the specified gesture indicator should be displayed to the user. */
    override fun shouldShowIndicator(
        gestureId: String,
        sdkGestureAction: Int,
        isOverlay: Boolean,
    ): Boolean {
        val isEnabled =
            gestureInputManager?.isActionSupported(sdkGestureAction) == true &&
                gestureInputManager?.isActionEnabled(sdkGestureAction) == true
        if (WearApiVersionHelper.isApiVersionAtLeast(WearApiVersionHelper.WEAR_CINNAMON_BUN_0)) {
            val flags = if (isOverlay) GestureInputManager.FLAG_HINT_STYLE_OVERLAY else 0
            return isEnabled &&
                gestureInputManager?.shouldShowHint(gestureId, sdkGestureAction, flags) == true
        } else {
            return isEnabled &&
                gestureInputManager?.shouldShowHint(gestureId, sdkGestureAction) == true
        }
    }

    override fun notifyIndicatorShown(gestureId: String, sdkGestureAction: Int) {
        if (gestureInputManager?.isActionSupported(sdkGestureAction) == true) {
            gestureInputManager?.notifyHintShown(gestureId, sdkGestureAction)
        }
    }

    override fun getGestureForAction(sdkGestureAction: Int, requireEnabled: Boolean): Int {
        val manager = gestureInputManager ?: return GestureEvent.GESTURE_UNKNOWN
        return try {
            if (
                manager.isActionSupported(sdkGestureAction) &&
                    (!requireEnabled || manager.isActionEnabled(sdkGestureAction))
            ) {
                manager.getGestureForAction(sdkGestureAction)
            } else {
                GestureEvent.GESTURE_UNKNOWN
            }
        } catch (t: Throwable) {
            GestureEvent.GESTURE_UNKNOWN
        }
    }

    override fun getGestureAccessibilityName(sdkGesture: Int): CharSequence? {
        val manager = gestureInputManager ?: return null
        if (sdkGesture == GestureEvent.GESTURE_UNKNOWN) {
            return null
        }
        return try {
            if (
                WearApiVersionHelper.isApiVersionAtLeast(WearApiVersionHelper.WEAR_CINNAMON_BUN_2)
            ) {
                manager
                    .getGestureDescriptor(sdkGesture)
                    ?.getAccessibilityDescription(GestureDescriptor.DESCRIPTION_TYPE_GESTURE_NAME)
            } else {
                null
            }
        } catch (t: Throwable) {
            null
        }
    }

    override fun getGestureHintDrawable(
        sdkGesture: Int,
        isOverlay: Boolean,
    ): GestureHintDrawable? {
        val manager = gestureInputManager ?: return null
        if (sdkGesture == GestureEvent.GESTURE_UNKNOWN) {
            return null
        }
        return try {
            if (
                WearApiVersionHelper.isApiVersionAtLeast(WearApiVersionHelper.WEAR_CINNAMON_BUN_2)
            ) {
                val packageName = manager.resourcesPackageName ?: return null
                val flags = if (isOverlay) GestureInputManager.FLAG_HINT_STYLE_OVERLAY else 0
                val resId =
                    manager.getGestureDescriptor(sdkGesture)?.getHintDrawableResId(flags)
                        ?: Resources.ID_NULL
                if (resId != Resources.ID_NULL) {
                    GestureHintDrawable(packageName, resId)
                } else {
                    null
                }
            } else {
                null
            }
        } catch (t: Throwable) {
            null
        }
    }

    private fun createSdkWearManagerIfNeeded(context: Context) {
        if (gestureInputManagerAttemptedToBeCreated) return

        // Do not crash if either Wear SDK or GestureInputManager are missing
        try {
            if (Sdk.hasApiFeature(Sdk.FEATURE_WEAR_GESTURE_DETECTION)) {
                gestureInputManager =
                    Sdk.getWearManager(context.applicationContext, GestureInputManager::class.java)
                        as GestureInputManager
            }
        } catch (t: Throwable) {}
        gestureInputManagerAttemptedToBeCreated = true
    }
}

/**
 * Monitors whether the display is currently on.
 *
 * The display is taken to be 'On' when it is not in ambient mode and the screen is not off.
 */
internal interface DisplayMonitor {
    /** Whether the display is currently on. */
    val isDisplayOn: Boolean

    /**
     * Registers [handler] to be invoked when display changes are observed while [isDisplayOn] is
     * `false` (for example, in ambient mode, when the screen is off, or when the display is
     * suspended). May be invoked multiple times while [isDisplayOn] remains `false`, so [handler]
     * must be idempotent.
     *
     * @return A callback that unregisters the listener.
     */
    fun registerDisplayOffHandler(handler: () -> Unit): () -> Unit
}

/**
 * [DisplayMonitor] backed by [DisplayManager] and [DisplayManager.DisplayListener].
 *
 * Monitors [Display.DEFAULT_DISPLAY] (Wear devices have a single default display). Considers the
 * display on while the device is fully awake or in interactive doze, and not on in ambient mode,
 * when the screen is off, or when the display is suspended. Defaults to `true` when the display
 * state is unknown, unavailable, or unrecognized.
 */
internal class DisplayMonitorImpl
@VisibleForTesting
constructor(
    private val getDisplayState: () -> Int?,
    private val registerDisplayListener: ((DisplayManager.DisplayListener, Handler) -> Unit)?,
    private val unregisterDisplayListener: (DisplayManager.DisplayListener) -> Unit,
) : DisplayMonitor {
    constructor(
        context: Context
    ) : this(
        displayManager =
            ContextCompat.getSystemService(
                context.applicationContext ?: context,
                DisplayManager::class.java,
            )
    )

    private constructor(
        displayManager: DisplayManager?
    ) : this(
        getDisplayState = { displayManager?.getDisplay(Display.DEFAULT_DISPLAY)?.state },
        registerDisplayListener =
            displayManager?.let { manager ->
                { listener, handler -> manager.registerDisplayListener(listener, handler) }
            },
        unregisterDisplayListener = { listener ->
            displayManager?.unregisterDisplayListener(listener)
        },
    )

    private val mainHandler: Handler by
        lazy(LazyThreadSafetyMode.SYNCHRONIZED) { Handler(Looper.getMainLooper()) }

    override val isDisplayOn: Boolean
        get() =
            when (getDisplayState()) {
                Display.STATE_OFF,
                Display.STATE_DOZE,
                Display.STATE_DOZE_SUSPEND,
                Display.STATE_ON_SUSPEND -> false
                else -> true
            }

    /**
     * Dispatches [handler] callbacks on the main thread, so callbacks may race with off-main-thread
     * unregistration.
     */
    override fun registerDisplayOffHandler(handler: () -> Unit): () -> Unit {
        val registerFn = registerDisplayListener ?: return {}
        val listener =
            object : DisplayManager.DisplayListener {
                override fun onDisplayAdded(displayId: Int) {}

                override fun onDisplayRemoved(displayId: Int) {}

                override fun onDisplayChanged(displayId: Int) {
                    if (displayId == Display.DEFAULT_DISPLAY && !isDisplayOn) {
                        handler()
                    }
                }
            }
        registerFn(listener, mainHandler)
        return { unregisterDisplayListener(listener) }
    }
}

private fun toSdkGestureAction(gestureAction: OneHandedGestureAction): Int {
    return when (gestureAction) {
        OneHandedGestureAction.Dismiss -> GestureEvent.ACTION_DISMISS
        else -> GestureEvent.ACTION_PRIMARY
    }
}

private fun fromSdkGestureAction(sdkGestureAction: Int): OneHandedGestureAction {
    return when (sdkGestureAction) {
        GestureEvent.ACTION_DISMISS -> OneHandedGestureAction.Dismiss
        else -> OneHandedGestureAction.Primary
    }
}

/**
 * Responsible for managing accessibility announcements for gestures. This class is designed as a
 * singleton per [OneHandedGestureManager]. It manages the lifecycle of multiple accessibility
 * "anchor" views (one per [OneHandedGestureAction]), ensuring that views are added to the hierarchy
 * only when needed and removed when no longer in use.
 *
 * @property container The host view where accessibility announcer views are added; typically an
 *   AndroidComposeView
 * @property gestureInputManager Used to query the gesture bound to each action and its
 *   system-provided accessibility name.
 */
private class GestureAccessibilityAnnouncer(
    val container: View,
    private val gestureInputManager: SdkGestureInputManager,
) {
    private val gestureAnnouncers = mutableIntObjectMapOf<ViewRefCount>()

    /**
     * Registers a [OneHandedGestureAction] and creates a hidden accessibility view if one does not
     * already exist.
     * * If an announcer view for this action is already registered, its reference count is
     *   incremented.
     *
     * @param action The [OneHandedGestureAction] to attach
     */
    fun attach(action: OneHandedGestureAction) {
        val host = container as? ViewGroup ?: return

        if (gestureAnnouncers.contains(action.value)) {
            gestureAnnouncers[action.value]!!.refCount++
        } else {
            val hiddenAnnouncer =
                View(host.context).apply {
                    layoutParams = ViewGroup.LayoutParams(1, 1)
                    visibility = View.VISIBLE
                    alpha = 0f
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
                    accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
                }
            host.addView(hiddenAnnouncer)
            gestureAnnouncers[action.value] = ViewRefCount(hiddenAnnouncer)
        }
    }

    /**
     * Unregisters a [OneHandedGestureAction].
     * * The associated accessibility view is removed from the [container] only when the reference
     *   count drops to zero
     *
     * @param action The [OneHandedGestureAction] to release
     */
    fun detach(action: OneHandedGestureAction) {
        val viewRefCount = gestureAnnouncers[action.value] ?: return

        viewRefCount.refCount--
        if (viewRefCount.refCount <= 0) {
            (container as? ViewGroup)?.removeView(viewRefCount.view)
            gestureAnnouncers.remove(action.value)
        }
    }

    /** Clears any accessibility announcement for [action] without detaching its view. */
    fun clear(action: OneHandedGestureAction) {
        gestureAnnouncers[action.value]?.view?.contentDescription = null
    }

    /**
     * Updates the content description of the announcer view associated with the given
     * [gestureConfiguration] to trigger an accessibility announcement.
     * * This should be called by the `GestureManager` when a prioritized gesture is detected.
     *
     * The gesture part of the announcement describes the gesture that is bound to the action. It
     * uses the system-provided gesture name when available, and falls back to the library strings
     * otherwise. If the bound gesture can't be identified, the announcement is cleared.
     *
     * @param gestureConfiguration The [OneHandedGestureConfiguration] defining the gesture to be
     *   announced.
     * @param onGestureLabel the label to announce.
     */
    fun announce(gestureConfiguration: OneHandedGestureConfiguration, onGestureLabel: String?) {
        val action = gestureConfiguration.action
        val announcerView = gestureAnnouncers[action.value]?.view ?: return

        if (onGestureLabel == null) {
            announcerView.contentDescription = null
            return
        }

        val resources = announcerView.resources
        val sdkGesture = gestureInputManager.getGestureForAction(toSdkGestureAction(action))
        if (sdkGesture == GestureEvent.GESTURE_UNKNOWN) {
            announcerView.contentDescription = null
            return
        }
        val systemGestureName =
            gestureInputManager.getGestureAccessibilityName(sdkGesture)?.takeIf { it.isNotBlank() }
        if (systemGestureName != null) {
            announcerView.contentDescription =
                resources.getString(
                    R.string.one_handed_gesture_accessibility_text,
                    systemGestureName,
                    onGestureLabel,
                )
        } else {
            // Don't announce a gesture that can't be identified.
            announcerView.contentDescription =
                getGestureLabelStringId(sdkGesture)?.let { stringId ->
                    resources.getString(stringId, onGestureLabel)
                }
        }
    }

    /** Returns the library fallback string for the given SDK gesture, if there is one. */
    private fun getGestureLabelStringId(sdkGesture: Int): Int? {
        return when (sdkGesture) {
            GestureEvent.GESTURE_DOUBLE_PINCH ->
                R.string.one_handed_gesture_primary_action_accessibility_text
            GestureEvent.GESTURE_WRIST_TURN ->
                R.string.one_handed_gesture_dismiss_action_accessibility_text
            else -> null
        }
    }

    private data class ViewRefCount(val view: View, var refCount: Int = 1)
}

private var cachedGestureManager: OneHandedGestureManager? = null
