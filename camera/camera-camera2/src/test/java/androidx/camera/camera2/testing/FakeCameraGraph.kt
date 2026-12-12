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
import android.view.Surface
import androidx.camera.camera2.pipe.AeMode
import androidx.camera.camera2.pipe.AfMode
import androidx.camera.camera2.pipe.AudioRestrictionMode
import androidx.camera.camera2.pipe.AudioRestrictionMode.Companion.AUDIO_RESTRICTION_NONE
import androidx.camera.camera2.pipe.AwbMode
import androidx.camera.camera2.pipe.CameraGraph
import androidx.camera.camera2.pipe.CameraGraphId
import androidx.camera.camera2.pipe.ControlMode
import androidx.camera.camera2.pipe.Converge3ABehavior
import androidx.camera.camera2.pipe.FlashMode
import androidx.camera.camera2.pipe.FrameInfo
import androidx.camera.camera2.pipe.FrameMetadata
import androidx.camera.camera2.pipe.GraphState
import androidx.camera.camera2.pipe.Lock3ABehavior
import androidx.camera.camera2.pipe.Parameters
import androidx.camera.camera2.pipe.RequestListeners
import androidx.camera.camera2.pipe.Result3A
import androidx.camera.camera2.pipe.State3A
import androidx.camera.camera2.pipe.StreamGraph
import androidx.camera.camera2.pipe.StreamId
import androidx.camera.common.CameraFrameNumber
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

class FakeCameraGraph(
    val fakeCameraGraphSession: FakeCameraGraphSession = FakeCameraGraphSession()
) : CameraGraph {

    val setSurfaceResults = mutableMapOf<StreamId, Surface?>()
    private var isClosed = false
    var acquireSessionGate: CompletableDeferred<Unit>? = null
    var sessionAcquireCount = 0
        private set

    val sessionCloseCount: Int
        get() = fakeCameraGraphSession.closeCount

    val activeSessionCount: Int
        get() = fakeCameraGraphSession.activeCount

    val maxConcurrentSessions: Int
        get() = fakeCameraGraphSession.maxActiveCount

    override val id: CameraGraphId
        get() = throw NotImplementedError("Not used in testing")

    override val streams: StreamGraph
        get() = throw NotImplementedError("Not used in testing")

    override val graphState: StateFlow<GraphState>
        get() = throw NotImplementedError("Not used in testing")

    override val latestFrameNumber: Flow<CameraFrameNumber>
        get() = throw NotImplementedError("Not used in testing")

    override val latestFrameInfo: Flow<FrameInfo>
        get() = throw NotImplementedError("Not used in testing")

    override var isForeground = true
    private var audioRestrictionMode = AUDIO_RESTRICTION_NONE

    override val parameters: Parameters
        get() = throw NotImplementedError("Not used in testing")

    override val listeners: RequestListeners
        get() = throw NotImplementedError("Not used in testing")

    override suspend fun acquireSession(): CameraGraph.Session {
        acquireSessionGate?.await()
        if (isClosed) {
            throw CancellationException()
        }
        sessionAcquireCount++
        fakeCameraGraphSession.onAcquired()
        return fakeCameraGraphSession
    }

    override fun acquireSessionOrNull() =
        if (isClosed) {
            null
        } else {
            sessionAcquireCount++
            fakeCameraGraphSession.onAcquired()
            fakeCameraGraphSession
        }

    override suspend fun <T> useSession(
        action: suspend CoroutineScope.(CameraGraph.Session) -> T
    ): T {
        sessionAcquireCount++
        fakeCameraGraphSession.onAcquired()
        return fakeCameraGraphSession.use { coroutineScope { action(it) } }
    }

    override fun <T> useSessionIn(
        scope: CoroutineScope,
        action: suspend CoroutineScope.(CameraGraph.Session) -> T,
    ): Deferred<T> = scope.async { useSession(action) }

    override fun close() {
        isClosed = true
    }

    override fun setSurface(stream: StreamId, surface: Surface?) {
        setSurfaceResults[stream] = surface
    }

    override fun updateAudioRestrictionMode(mode: AudioRestrictionMode) {
        audioRestrictionMode = mode
    }

    override fun start() {
        throw NotImplementedError("Not used in testing")
    }

    override fun stop() {
        throw NotImplementedError("Not used in testing")
    }

    override val state3A: State3A
        get() = fakeCameraGraphSession.state3A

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
        throw NotImplementedError("Not used in testing")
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

    override fun setTorchOn(): Deferred<Result3A> {
        throw NotImplementedError("Not used in testing")
    }

    override fun setTorchOff(aeMode: AeMode?): Deferred<Result3A> {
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

    override fun lock3A(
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
        throw NotImplementedError("Not used in testing")
    }

    override fun unlock3A(
        ae: Boolean?,
        af: Boolean?,
        awb: Boolean?,
        unlockedCondition: ((FrameMetadata) -> Boolean)?,
        frameLimit: Int,
        timeLimitNs: Long,
    ): Deferred<Result3A> {
        throw NotImplementedError("Not used in testing")
    }
}
