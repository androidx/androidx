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

package androidx.camera.camera2.pipe.internal

import androidx.camera.camera2.pipe.CameraTimestamp
import androidx.camera.camera2.pipe.Frame
import androidx.camera.camera2.pipe.StreamId
import androidx.camera.common.CameraFrameNumber
import kotlinx.atomicfu.atomic
import kotlinx.atomicfu.getAndUpdate
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch

/**
 * Coordinates lifecycle callback delivery to a single [Frame.Listener], guaranteeing strict
 * ordering, at-most-once invocation for lifecycle events, and non-overlapping serialized execution.
 *
 * State transitions are deduplicated via [listenerState] and serialized through an unlimited
 * [Channel] ([stateUpdates]) drained on demand by a single coroutine on [scope]:
 * - At most one drain coroutine is active at a time; state updates arriving while a drain coroutine
 *   is queued or running coalesce into that same coroutine with no additional dispatch hops.
 * - When all queued state updates have drained, the coroutine exits immediately so uncompleted
 *   frames retain no active coroutines on [scope].
 * - Callers never block when another thread (or an enclosing callback on the same thread) is
 *   executing: state updates publish onto the lock-free channel and drain sequentially in order.
 * - Duplicate or superseded lifecycle calls return without allocating or sending onto
 *   [stateUpdates].
 */
internal class ListenerState(
    val listener: Frame.Listener,
    private val frameNumber: CameraFrameNumber,
    private val frameTimestamp: CameraTimestamp,
    private val scope: CoroutineScope,
) {
    private val listenerState = atomic(0)
    private val pendingStateUpdates = atomic(0)
    private val stateUpdates = Channel<StateUpdate>(Channel.UNLIMITED)

    // Accessed strictly by the single active drainStateUpdates() coroutine. Visibility across
    // successive drain coroutines is established by the pendingStateUpdates
    // decrementAndGet() -> getAndIncrement() happens-before edge.
    private var isFrameStartedInvoked = false
    private var isFrameInfoInvoked = false
    private var isImagesInvoked = false
    private var isFrameCompleteInvoked = false

    /** Invokes [Frame.Listener.onFrameStarted]. */
    fun invokeOnStarted() {
        updateState(STATE_STARTED, STATE_STARTED, StateUpdate.STARTED)
    }

    /**
     * Invokes [Frame.Listener.onImageAvailable] for [streamId], ensuring
     * [Frame.Listener.onFrameStarted] completes first. If [Frame.Listener.onImagesAvailable] or
     * [Frame.Listener.onFrameComplete] has already been requested or invoked, [streamId] is ignored
     * without invoking [Frame.Listener.onImageAvailable].
     */
    fun invokeOnImageAvailable(streamId: StreamId) {
        if (listenerState.value and (STATE_IMAGES or STATE_COMPLETE) != 0) {
            return
        }
        publishStateEventUpdates(StateUpdate.Image(streamId))
    }

    /**
     * Invokes [Frame.Listener.onFrameInfoAvailable], ensuring [Frame.Listener.onFrameStarted]
     * completes first.
     */
    fun invokeOnFrameInfoAvailable() {
        updateState(STATE_FRAME_INFO, STATE_STARTED or STATE_FRAME_INFO, StateUpdate.FRAME_INFO)
    }

    /**
     * Invokes [Frame.Listener.onImagesAvailable], ensuring [Frame.Listener.onFrameStarted] and any
     * previously published [Frame.Listener.onImageAvailable] callbacks complete first.
     */
    fun invokeOnImagesAvailable() {
        updateState(STATE_IMAGES, STATE_STARTED or STATE_IMAGES, StateUpdate.IMAGES)
    }

    /**
     * Invokes [Frame.Listener.onFrameComplete], ensuring [Frame.Listener.onFrameStarted], any
     * previously published [Frame.Listener.onImageAvailable] callbacks,
     * [Frame.Listener.onFrameInfoAvailable], and [Frame.Listener.onImagesAvailable] complete first.
     */
    fun invokeOnFrameComplete() {
        updateState(
            STATE_COMPLETE,
            STATE_STARTED or STATE_FRAME_INFO or STATE_IMAGES or STATE_COMPLETE,
            StateUpdate.COMPLETE,
        )
    }

    private fun updateState(checkState: Int, nextState: Int, stateUpdate: StateUpdate) {
        val previousState = listenerState.getAndUpdate { it or nextState }
        if (previousState and checkState == 0) {
            publishStateEventUpdates(stateUpdate)
        }
    }

    private fun publishStateEventUpdates(stateUpdate: StateUpdate) {
        stateUpdates.trySend(stateUpdate)
        if (pendingStateUpdates.getAndIncrement() == 0) {
            scope.launch(CoroutineName("CXCP-Listener")) { drainStateUpdates() }
        }
    }

    private suspend fun drainStateUpdates() {
        do {
            dispatchStateUpdate(stateUpdates.receive())
        } while (pendingStateUpdates.decrementAndGet() > 0)
    }

    private fun dispatchStateUpdate(stateUpdate: StateUpdate) {
        if (isFrameCompleteInvoked) {
            return
        }
        when (stateUpdate) {
            StateUpdate.STARTED -> ensureFrameStarted()
            is StateUpdate.Image -> {
                if (!isImagesInvoked) {
                    ensureFrameStarted()
                    listener.onImageAvailable(stateUpdate.streamId)
                }
            }
            StateUpdate.FRAME_INFO -> {
                ensureFrameStarted()
                if (!isFrameInfoInvoked) {
                    isFrameInfoInvoked = true
                    listener.onFrameInfoAvailable()
                }
            }
            StateUpdate.IMAGES -> {
                ensureFrameStarted()
                if (!isImagesInvoked) {
                    isImagesInvoked = true
                    listener.onImagesAvailable()
                }
            }
            StateUpdate.COMPLETE -> {
                ensureFrameStarted()
                if (!isFrameInfoInvoked) {
                    isFrameInfoInvoked = true
                    listener.onFrameInfoAvailable()
                }
                if (!isImagesInvoked) {
                    isImagesInvoked = true
                    listener.onImagesAvailable()
                }
                isFrameCompleteInvoked = true
                listener.onFrameComplete()
            }
        }
    }

    private fun ensureFrameStarted() {
        if (!isFrameStartedInvoked) {
            isFrameStartedInvoked = true
            listener.onFrameStarted(frameNumber, frameTimestamp)
        }
    }

    private sealed interface StateUpdate {
        data object STARTED : StateUpdate

        data object FRAME_INFO : StateUpdate

        data object IMAGES : StateUpdate

        data object COMPLETE : StateUpdate

        @JvmInline value class Image(val streamId: StreamId) : StateUpdate
    }

    private companion object {
        private const val STATE_STARTED = 1 shl 0
        private const val STATE_FRAME_INFO = 1 shl 1
        private const val STATE_IMAGES = 1 shl 2
        private const val STATE_COMPLETE = 1 shl 3
    }
}
