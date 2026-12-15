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

package androidx.camera.camera2.pipe.testing

import android.hardware.camera2.CaptureRequest
import android.view.Surface
import androidx.camera.camera2.pipe.Request
import androidx.camera.camera2.pipe.RequestMetadata
import androidx.camera.camera2.pipe.RequestNumber
import androidx.camera.camera2.pipe.RequestTemplate
import androidx.camera.camera2.pipe.StreamId
import androidx.camera.common.CameraId
import androidx.camera.common.Metadata
import java.lang.Class
import kotlinx.atomicfu.atomic

private val fakeRequestNumbers = atomic(0L)

internal fun nextFakeRequestNumber(): RequestNumber =
    RequestNumber(fakeRequestNumbers.incrementAndGet())

/** Utility class for interacting with objects require specific [CaptureRequest] metadata. */
public class FakeRequestMetadata(
    private val requestParameters: Map<CaptureRequest.Key<*>, Any?> = emptyMap(),
    metadata: Map<Metadata.Key<*>, Any?> = emptyMap(),
    override val template: RequestTemplate = RequestTemplate(0),
    override val streams: Map<StreamId, Surface> = mapOf(),
    override val repeating: Boolean = false,
    override val request: Request = Request(listOf()),
    override val requestNumber: RequestNumber = nextFakeRequestNumber(),
    override val physicalParameters: Map<CameraId, Map<Any, Any?>> = emptyMap(),
) : FakeMetadata(request.extras.plus(metadata)), RequestMetadata {

    override val metadataKeys: Set<Metadata.Key<*>>
        get() = super<FakeMetadata>.metadataKeys

    override fun <T : Any> get(key: Metadata.Key<T>): T? {
        return super<FakeMetadata>.get(key)
    }

    override fun <T : Any> getOrDefault(key: Metadata.Key<T>, default: T): T {
        return super<FakeMetadata>.getOrDefault(key, default)
    }

    override val keys: List<CaptureRequest.Key<*>>
        get() = requestParameters.keys.toList()

    @Suppress("UNCHECKED_CAST")
    override fun <T : Any> get(key: CaptureRequest.Key<T>): T? = requestParameters[key] as T?

    override fun <T : Any> getOrDefault(key: CaptureRequest.Key<T>, default: T): T =
        get(key) ?: default

    override fun <T : Any> unwrapAs(type: Class<T>): T? = null

    public companion object {
        /** Initialize FakeRequestMetadata based on a specific [Request] object. */
        public fun from(
            request: Request,
            streamToSurfaces: Map<StreamId, Surface>,
            repeating: Boolean = false,
            physicalParameters: Map<CameraId, Map<Any, Any?>> = request.physicalParameters,
        ): FakeRequestMetadata {
            check(streamToSurfaces.keys.containsAll(request.streams))
            return FakeRequestMetadata(
                requestParameters = request.parameters,
                template = request.template ?: RequestTemplate(0),
                streams = request.streams.associate { it to checkNotNull(streamToSurfaces[it]) },
                repeating = repeating,
                request = request,
                physicalParameters = physicalParameters,
            )
        }
    }

    override fun toString(): String =
        "FakeRequestMetadata(requestNumber: ${requestNumber.value}, request: $request)"
}
