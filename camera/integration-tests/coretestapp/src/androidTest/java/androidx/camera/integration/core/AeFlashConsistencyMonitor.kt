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

package androidx.camera.integration.core

import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraMetadata.CONTROL_AE_MODE_OFF
import android.hardware.camera2.CameraMetadata.CONTROL_AE_MODE_ON
import android.hardware.camera2.CaptureFailure
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureRequest.CONTROL_AE_MODE
import android.hardware.camera2.CaptureRequest.FLASH_MODE
import android.hardware.camera2.CaptureRequest.FLASH_MODE_TORCH
import android.hardware.camera2.TotalCaptureResult
import com.google.common.truth.Truth
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout

/**
 * Monitors Camera2 repeating and still [CaptureRequest]s across started, failed, and completed
 * callbacks to verify that `FLASH_MODE_TORCH` is never paired with an incompatible
 * `CONTROL_AE_MODE` (anything other than `CONTROL_AE_MODE_ON` or `CONTROL_AE_MODE_OFF`).
 */
internal class AeFlashConsistencyMonitor(private val timeoutMillis: Long = 15_000L) {
    private val conflicts = ConcurrentHashMap.newKeySet<String>()
    private val pendingWaiter =
        AtomicReference<Pair<(Int?, Int?) -> Boolean, CompletableDeferred<Unit>>?>(null)
    private val pendingLatchWaiter =
        AtomicReference<Pair<(Int?, Int?) -> Boolean, CountDownLatch>?>(null)

    val repeatingCallback =
        object : CameraCaptureSession.CaptureCallback() {
            override fun onCaptureStarted(
                session: CameraCaptureSession,
                request: CaptureRequest,
                timestamp: Long,
                frameNumber: Long,
            ) {
                recordConflict(source = "session", request = request, frameNumber = frameNumber)
            }

            override fun onCaptureFailed(
                session: CameraCaptureSession,
                request: CaptureRequest,
                failure: CaptureFailure,
            ) {
                recordConflict(
                    source = "session",
                    request = request,
                    frameNumber = failure.frameNumber,
                )
            }

            override fun onCaptureCompleted(
                session: CameraCaptureSession,
                request: CaptureRequest,
                result: TotalCaptureResult,
            ) {
                recordConflict(
                    source = "session",
                    request = request,
                    frameNumber = result.frameNumber,
                )
                notifyWaiters(request[CONTROL_AE_MODE], request[FLASH_MODE])
            }
        }

    fun createStillCallback(
        onRequest: ((CaptureRequest) -> Unit)? = null
    ): CameraCaptureSession.CaptureCallback =
        object : CameraCaptureSession.CaptureCallback() {
            override fun onCaptureStarted(
                session: CameraCaptureSession,
                request: CaptureRequest,
                timestamp: Long,
                frameNumber: Long,
            ) {
                recordConflict(source = "still", request = request, frameNumber = frameNumber)
            }

            override fun onCaptureFailed(
                session: CameraCaptureSession,
                request: CaptureRequest,
                failure: CaptureFailure,
            ) {
                recordConflict(
                    source = "still",
                    request = request,
                    frameNumber = failure.frameNumber,
                )
            }

            override fun onCaptureCompleted(
                session: CameraCaptureSession,
                request: CaptureRequest,
                result: TotalCaptureResult,
            ) {
                recordConflict(
                    source = "still",
                    request = request,
                    frameNumber = result.frameNumber,
                )
                onRequest?.invoke(request)
            }
        }

    private fun recordConflict(source: String, request: CaptureRequest, frameNumber: Long) {
        val aeMode = request[CONTROL_AE_MODE]
        val flashMode = request[FLASH_MODE]
        if (isConflictingAeFlash(aeMode, flashMode)) {
            conflicts.add("frame=$frameNumber source=$source aeMode=$aeMode flashMode=$flashMode")
        }
    }

    private fun notifyWaiters(aeMode: Int?, flashMode: Int?) {
        pendingWaiter.get()?.let { (predicate, deferred) ->
            if (predicate(aeMode, flashMode)) {
                deferred.complete(Unit)
            }
        }
        pendingLatchWaiter.get()?.let { (predicate, latch) ->
            if (predicate(aeMode, flashMode)) {
                latch.countDown()
            }
        }
    }

    suspend fun awaitRepeatingMatch(label: String, predicate: (Int?, Int?) -> Boolean) {
        val deferred = CompletableDeferred<Unit>()
        pendingWaiter.set(predicate to deferred)
        try {
            withTimeout(timeoutMillis) { deferred.await() }
        } catch (e: TimeoutCancellationException) {
            throw AssertionError("Timed out waiting for repeating frame ($label)", e)
        } finally {
            pendingWaiter.set(null)
        }
    }

    fun awaitRepeatingMatchBlocking(
        label: String,
        timeoutMs: Long = timeoutMillis,
        predicate: (Int?, Int?) -> Boolean,
    ) {
        val latch = CountDownLatch(1)
        pendingLatchWaiter.set(predicate to latch)
        try {
            Truth.assertWithMessage("Timed out waiting for repeating frame ($label)")
                .that(latch.await(timeoutMs, TimeUnit.MILLISECONDS))
                .isTrue()
        } finally {
            pendingLatchWaiter.set(null)
        }
    }

    fun assertNoConflicts(context: String) {
        Truth.assertWithMessage(
                "Conflicting (CONTROL_AE_MODE, FLASH_MODE) requests observed in $context: " +
                    conflicts
            )
            .that(conflicts)
            .isEmpty()
    }

    companion object {
        fun isConflictingAeFlash(aeMode: Int?, flashMode: Int?): Boolean =
            flashMode == FLASH_MODE_TORCH &&
                aeMode != null &&
                aeMode != CONTROL_AE_MODE_ON &&
                aeMode != CONTROL_AE_MODE_OFF
    }
}
