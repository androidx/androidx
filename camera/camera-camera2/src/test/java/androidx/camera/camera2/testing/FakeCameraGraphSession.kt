/*
 * Copyright 2021 The Android Open Source Project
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

package androidx.camera.camera2.testing

import android.hardware.camera2.params.MeteringRectangle
import androidx.camera.camera2.pipe.AeMode
import androidx.camera.camera2.pipe.AfMode
import androidx.camera.camera2.pipe.AwbMode
import androidx.camera.camera2.pipe.CameraGraph
import androidx.camera.camera2.pipe.ControlMode
import androidx.camera.camera2.pipe.Converge3ABehavior
import androidx.camera.camera2.pipe.FlashMode
import androidx.camera.camera2.pipe.Frame
import androidx.camera.camera2.pipe.FrameCapture
import androidx.camera.camera2.pipe.FrameMetadata
import androidx.camera.camera2.pipe.Lock3ABehavior
import androidx.camera.camera2.pipe.OutputStatus
import androidx.camera.camera2.pipe.Request
import androidx.camera.camera2.pipe.Result3A
import androidx.camera.camera2.pipe.State3A
import androidx.camera.camera2.pipe.testing.FakeFrameInfo
import androidx.camera.camera2.pipe.testing.FakeRequestFailure
import androidx.camera.camera2.pipe.testing.FakeRequestMetadata
import androidx.camera.camera2.testing.FakeCameraGraphSession.RequestStatus.ABORTED
import androidx.camera.camera2.testing.FakeCameraGraphSession.RequestStatus.FAILED
import androidx.camera.camera2.testing.FakeCameraGraphSession.RequestStatus.TOTAL_CAPTURE_DONE
import androidx.camera.common.CameraFrameNumber
import java.util.concurrent.Semaphore
import kotlinx.atomicfu.atomic
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking

open class FakeCameraGraphSession : CameraGraph.Session {

    val repeatingRequests = mutableListOf<Request>()
    var repeatingRequestSemaphore = Semaphore(0)
    var stopRepeatingSemaphore = Semaphore(0)
    override var repeatingRequest = repeatingRequests.lastOrNull()
    override var state3A: State3A = State3A()

    enum class RequestStatus {
        TOTAL_CAPTURE_DONE,
        FAILED,
        ABORTED,
    }

    var startRepeatingSignal = CompletableDeferred(TOTAL_CAPTURE_DONE) // already completed

    val submittedRequests = mutableListOf<Request>()
    var lock3ACallCount = 0
        private set

    var lock3ASuspendGate: Deferred<Unit>? = null
    var lock3AResult: Deferred<Result3A> = CompletableDeferred(Result3A(Result3A.Status.OK))
    var unlock3ACallCount = 0
        private set

    var unlock3AResult: Deferred<Result3A> = CompletableDeferred(Result3A(Result3A.Status.OK))

    data class Update3ACall(
        val aeRegions: List<MeteringRectangle>?,
        val afRegions: List<MeteringRectangle>?,
        val awbRegions: List<MeteringRectangle>?,
    )

    val update3ACalls = mutableListOf<Update3ACall>()
    val callOrder = mutableListOf<String>()
    var closeCount = 0
        private set

    var activeCount = 0
        private set

    var maxActiveCount = 0
        private set

    internal fun onAcquired() {
        activeCount++
        if (activeCount > maxActiveCount) {
            maxActiveCount = activeCount
        }
    }

    override fun abort() {
        // No-op
    }

    override fun close() {
        closeCount++
        if (activeCount > 0) {
            activeCount--
        }
    }

    override suspend fun lock3A(
        aeMode: AeMode?,
        afMode: AfMode?,
        awbMode: AwbMode?,
        aeRegions: List<MeteringRectangle>?,
        afRegions: List<MeteringRectangle>?,
        awbRegions: List<MeteringRectangle>?,
        aeLockBehavior: Lock3ABehavior?,
        afLockBehavior: Lock3ABehavior?,
        awbLockBehavior: Lock3ABehavior?,
        afTriggerStartAeMode: AeMode?,
        convergedCondition: ((FrameMetadata) -> Boolean)?,
        lockedCondition: ((FrameMetadata) -> Boolean)?,
        frameLimit: Int,
        convergedTimeLimitNs: Long,
        lockedTimeLimitNs: Long,
        lockOnConvergeTimeout: Boolean,
    ): Deferred<Result3A> {
        lock3ACallCount++
        callOrder.add("lock3A")
        lock3ASuspendGate?.await()
        return lock3AResult
    }

    override suspend fun lock3AForCapture(
        lockedCondition: ((FrameMetadata) -> Boolean)?,
        frameLimit: Int,
        timeLimitNs: Long,
    ): Deferred<Result3A> {
        throw NotImplementedError("Not used in testing")
    }

    override suspend fun lock3AForCapture(
        triggerAf: Boolean,
        waitForAwb: Boolean,
        frameLimit: Int,
        timeLimitNs: Long,
    ): Deferred<Result3A> {
        throw NotImplementedError("Not used in testing")
    }

    override fun setTorchOn(): Deferred<Result3A> {
        return CompletableDeferred(Result3A(Result3A.Status.OK))
    }

    override fun setTorchOff(aeMode: AeMode?): Deferred<Result3A> {
        return CompletableDeferred(Result3A(Result3A.Status.OK))
    }

    override fun startRepeating(request: Request) {
        repeatingRequests.add(request)
        repeatingRequestSemaphore.release()

        startRepeatingSignal.invokeOnCompletion {
            // completes immediately if startRepeatingListenerInvoker is the initial one
            runBlocking {
                // the real GraphSession processes only the last successful repeating request
                repeatingRequests.notifyLastRequestListeners(request, startRepeatingSignal.await())
            }
        }
    }

    override fun stopRepeating() {
        stopRepeatingSemaphore.release()
    }

    override fun submit(request: Request) {
        submittedRequests.add(request)
    }

    override fun submit(requests: List<Request>) {
        submittedRequests.addAll(requests)
    }

    fun capture(request: Request): FrameCapture {
        val capture = FakeFrameCapture(request)
        submit(request)
        return capture
    }

    fun capture(requests: List<Request>): List<FrameCapture> {
        val captures = requests.map { FakeFrameCapture(it) }
        submit(requests)
        return captures
    }

    override fun submit3A(
        aeMode: AeMode?,
        afMode: AfMode?,
        awbMode: AwbMode?,
        aeRegions: List<MeteringRectangle>?,
        afRegions: List<MeteringRectangle>?,
        awbRegions: List<MeteringRectangle>?,
        frameLimit: Int,
        timeLimitNs: Long,
    ): Deferred<Result3A> {
        throw NotImplementedError("Not used in testing")
    }

    override fun converge3A(
        aeRegions: List<MeteringRectangle>?,
        afRegions: List<MeteringRectangle>?,
        awbRegions: List<MeteringRectangle>?,
        aeBehavior: Converge3ABehavior?,
        afBehavior: Converge3ABehavior?,
        awbBehavior: Converge3ABehavior?,
        convergedCondition: ((FrameMetadata) -> Boolean)?,
        frameLimit: Int?,
        timeLimitNs: Long?,
    ): Deferred<Result3A> {
        throw NotImplementedError("Not used in testing")
    }

    override suspend fun unlock3A(
        ae: Boolean?,
        af: Boolean?,
        awb: Boolean?,
        unlockedCondition: ((FrameMetadata) -> Boolean)?,
        frameLimit: Int,
        timeLimitNs: Long,
    ): Deferred<Result3A> {
        unlock3ACallCount++
        callOrder.add("unlock3A")
        return unlock3AResult
    }

    override suspend fun unlock3APostCapture(cancelAf: Boolean): Deferred<Result3A> {
        throw NotImplementedError("Not used in testing")
    }

    override fun update3A(
        aeMode: AeMode?,
        afMode: AfMode?,
        awbMode: AwbMode?,
        controlMode: ControlMode?,
        flashMode: FlashMode?,
        aeRegions: List<MeteringRectangle>?,
        afRegions: List<MeteringRectangle>?,
        awbRegions: List<MeteringRectangle>?,
        retainLocks: Boolean,
        frameLimit: Int,
        timeLimitNs: Long,
    ): Deferred<Result3A> {
        update3ACalls.add(Update3ACall(aeRegions, afRegions, awbRegions))
        callOrder.add("update3A")
        return CompletableDeferred(Result3A(Result3A.Status.OK))
    }

    private fun MutableList<Request>.notifyLastRequestListeners(
        request: Request,
        status: RequestStatus,
    ) {
        val requestMetadata = FakeRequestMetadata(request = request)
        last().listeners.forEach { listener ->
            when (status) {
                TOTAL_CAPTURE_DONE ->
                    listener.onTotalCaptureResult(
                        requestMetadata,
                        CameraFrameNumber(0),
                        FakeFrameInfo(),
                    )
                FAILED ->
                    listener.onFailed(
                        requestMetadata,
                        CameraFrameNumber(0),
                        FakeRequestFailure(requestMetadata, CameraFrameNumber(0)),
                    )
                ABORTED -> listener.onRequestSequenceAborted(requestMetadata)
            }
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private class FakeFrameCapture(override val request: Request) : FrameCapture {
        private val result = CompletableDeferred<Frame?>()
        private val closed = atomic(false)
        private val listeners = mutableListOf<Frame.Listener>()
        override val status: OutputStatus
            get() {
                if (closed.value || result.isCancelled) return OutputStatus.UNAVAILABLE
                if (!result.isCompleted) return OutputStatus.PENDING
                return OutputStatus.AVAILABLE
            }

        override suspend fun awaitFrame(): Frame? = result.await()

        override fun getFrame(): Frame? {
            if (result.isCompleted && !result.isCancelled) {
                return result.getCompleted()
            }
            return null
        }

        override fun addListener(listener: Frame.Listener) {
            listeners.add(listener)
        }

        override fun close() {
            if (closed.compareAndSet(expect = false, update = true)) {
                result.cancel()
            }
        }
    }
}
