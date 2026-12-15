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

package androidx.camera.camera2.pipe

import android.hardware.camera2.CaptureRequest
import androidx.annotation.RestrictTo
import androidx.camera.common.CameraFrameNumber
import androidx.camera.common.CameraId
import androidx.camera.common.Metadata

/**
 * [Parameters] is a Map-like interface that stores the key-value parameter pairs from
 * [android.hardware.camera2.CaptureRequest] and [Metadata] for each [CameraGraph]. Parameter are
 * read/set directly using get/set methods in this interface.
 *
 * During an active [CameraGraph.Session], changes in [Parameters] may not be applied right away.
 * Instead, the change will be applied after [CameraGraph.Session] closes. When there is no active
 * [CameraGraph.Session], the change will be applied without having to wait for the session to
 * close. When applying parameter changes, it will overwrite parameter values that were configured
 * when building the request, and overwrite [CameraGraph.Config.defaultParameters]. It will not
 * overwrite [CameraGraph.Config.requiredParameters].
 *
 * Per-physical-camera overloads accept a configured physical [CameraId] (not the logical camera ID)
 * and manage independent physical parameter maps alongside the logical parameters. Passing the
 * logical camera ID or an unconfigured physical camera ID throws [IllegalArgumentException].
 *
 * Note that [Parameters] only store values that is a result of methods from this interface. The
 * parameter values that were set from implicit template values, or from building a request directly
 * will not be reflected here.
 */
@JvmDefaultWithCompatibility
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public interface Parameters {
    /** Get the value correspond to the given [android.hardware.camera2.CaptureRequest.Key]. */
    public operator fun <T> get(key: CaptureRequest.Key<T>): T?

    /** Get the value correspond to the given [Metadata.Key]. */
    public operator fun <T : Any> get(key: Metadata.Key<T>): T?

    /**
     * Get the physical camera parameter value corresponding to the given [camera] and
     * [android.hardware.camera2.CaptureRequest.Key].
     *
     * @throws IllegalArgumentException if [camera] is the logical camera or is not configured in
     *   the [CameraGraph].
     */
    public operator fun <T> get(camera: CameraId, key: CaptureRequest.Key<T>): T? = null

    /**
     * Get the physical camera parameter value corresponding to the given [camera] and
     * [Metadata.Key].
     *
     * @throws IllegalArgumentException if [camera] is the logical camera or is not configured in
     *   the [CameraGraph].
     */
    public operator fun <T : Any> get(camera: CameraId, key: Metadata.Key<T>): T? = null

    /** Store the [CaptureRequest] key value pair in the class. */
    public operator fun <T : Any> set(key: CaptureRequest.Key<T>, value: T?)

    /** Store the [Metadata] key value pair in the class. */
    public operator fun <T : Any> set(key: Metadata.Key<T>, value: T?)

    /**
     * Store the [CaptureRequest] key value pair for the specified physical [camera].
     *
     * @throws IllegalArgumentException if [camera] is the logical camera or is not configured in
     *   the [CameraGraph].
     */
    public operator fun <T : Any> set(camera: CameraId, key: CaptureRequest.Key<T>, value: T?) {}

    /**
     * Store the [Metadata] key value pair for the specified physical [camera].
     *
     * @throws IllegalArgumentException if [camera] is the logical camera or is not configured in
     *   the [CameraGraph].
     */
    public operator fun <T : Any> set(camera: CameraId, key: Metadata.Key<T>, value: T?) {}

    /**
     * Store the key value pairs in the class. The key is either [CaptureRequest.Key] or
     * [Metadata.Key].
     */
    public fun setAll(newParameters: Map<Any, Any?>)

    /**
     * Store the key value pairs for the specified physical [camera]. Each key must be either
     * [CaptureRequest.Key] or [Metadata.Key].
     *
     * @throws IllegalArgumentException if [camera] is the logical camera or is not configured in
     *   the [CameraGraph].
     */
    public fun setAll(camera: CameraId, newParameters: Map<Any, Any?>) {}

    /**
     * Atomically store both logical parameters and per-physical-camera parameters. Each key must be
     * either [CaptureRequest.Key] or [Metadata.Key].
     *
     * @throws IllegalArgumentException if any camera in [newPhysicalParameters] is the logical
     *   camera or is not configured in the [CameraGraph].
     */
    public fun setAll(
        newParameters: Map<Any, Any?>,
        newPhysicalParameters: Map<CameraId, Map<Any, Any?>>,
    ) {
        setAll(newParameters)
        for ((camera, params) in newPhysicalParameters) {
            setAll(camera, params)
        }
    }

    /**
     * Apply parameter value together with the listener.
     *
     * Note: The associated listener usually receives all the updates related to this parameter.
     * However, the listener may receive a false positive onUpdateCompleted callback (where the
     * request succeeds, but the camera actually applied an overriding value) in two scenarios:
     * 1. If [CameraGraph.Session.startRepeating] is called immediately after this method with the
     *    same key but a different value, the repeating request will silently override this value.
     * 2. If [CameraGraph.Config.requiredParameters] contains the same key, the required parameter
     *    will always override this value.
     */
    public fun <T : Any> apply(
        key: CaptureRequest.Key<T>,
        value: T?,
        listener: ParameterUpdateListener,
    )

    /**
     * Apply a physical camera parameter value together with the listener.
     *
     * Note: The associated listener usually receives all the updates related to this parameter.
     * However, the listener may still receive `onUpdateCompleted` in the following scenarios:
     * 1. If [CameraGraph.Session.startRepeating] is called immediately after this method with the
     *    same camera and key but a different value, the repeating request will silently override
     *    this value.
     * 2. If [CameraGraph.Config.requiredPhysicalParameters] contains the same camera and key, the
     *    required physical parameter will always override this value.
     * 3. If the active repeating request does not currently target a stream on [camera], the
     *    physical parameter is skipped for that request, though the listener may still be notified
     *    when the repeating request completes.
     *
     * @throws IllegalArgumentException if [camera] is the logical camera or is not configured in
     *   the [CameraGraph].
     */
    public fun <T : Any> apply(
        camera: CameraId,
        key: CaptureRequest.Key<T>,
        value: T?,
        listener: ParameterUpdateListener,
    ) {}

    /**
     * Clear all logical and physical [CaptureRequest] and [Metadata] parameters stored in the
     * class.
     */
    public fun clear()

    /**
     * Clear all [CaptureRequest] and [Metadata] parameters stored for the specified physical
     * [camera].
     *
     * @throws IllegalArgumentException if [camera] is the logical camera or is not configured in
     *   the [CameraGraph].
     */
    public fun clear(camera: CameraId) {}

    /**
     * Remove the [CaptureRequest] key value pair associated with the given key. Returns true if a
     * key was present and removed.
     */
    public fun <T> remove(key: CaptureRequest.Key<T>): Boolean

    /**
     * Remove the [Metadata] key value pair associated with the given key. Returns true if a key was
     * present and removed.
     */
    public fun <T : Any> remove(key: Metadata.Key<T>): Boolean

    /**
     * Remove the [CaptureRequest] key value pair associated with the given physical [camera] and
     * [key]. Returns true if a key was present and removed.
     *
     * @throws IllegalArgumentException if [camera] is the logical camera or is not configured in
     *   the [CameraGraph].
     */
    public fun <T> remove(camera: CameraId, key: CaptureRequest.Key<T>): Boolean = false

    /**
     * Remove the [Metadata] key value pair associated with the given physical [camera] and [key].
     * Returns true if a key was present and removed.
     *
     * @throws IllegalArgumentException if [camera] is the logical camera or is not configured in
     *   the [CameraGraph].
     */
    public fun <T : Any> remove(camera: CameraId, key: Metadata.Key<T>): Boolean = false

    /**
     * Remove all parameters that match the given keys. The key is either [CaptureRequest.Key] or
     * [Metadata.Key].
     */
    public fun removeAll(keys: Set<*>): Boolean

    /**
     * Remove all parameters for the specified physical [camera] that match the given [keys]. Each
     * key must be either [CaptureRequest.Key] or [Metadata.Key]. Returns true if any key was
     * present and removed.
     *
     * @throws IllegalArgumentException if [camera] is the logical camera or is not configured in
     *   the [CameraGraph].
     */
    public fun removeAll(camera: CameraId, keys: Set<*>): Boolean = false

    /**
     * Atomically remove both logical parameters matching [keys] and per-physical-camera parameters
     * matching [physicalKeys]. Returns true if any key was present and removed.
     *
     * @throws IllegalArgumentException if any camera in [physicalKeys] is the logical camera or is
     *   not configured in the [CameraGraph].
     */
    public fun removeAll(keys: Set<*>, physicalKeys: Map<CameraId, Set<*>>): Boolean {
        var modified = removeAll(keys)
        for ((camera, cameraKeys) in physicalKeys) {
            if (removeAll(camera, cameraKeys)) {
                modified = true
            }
        }
        return modified
    }
}

/**
 * [ParameterUpdateListener] is a listener that receives updates for specific [CaptureRequest.Key]
 * parameter changes.
 */
@JvmDefaultWithCompatibility
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public interface ParameterUpdateListener {
    /** The [CaptureRequest.Key] that this listener is associated with. */
    public val key: CaptureRequest.Key<*>

    /**
     * The physical [CameraId] that this listener is associated with, or `null` for logical camera
     * parameters.
     */
    public val camera: CameraId?
        get() = null

    /**
     * Invoked when the parameter update request has started being processed by the camera.
     *
     * @param requestMetadata the data about the camera2 request that was sent to the camera.
     * @param frameNumber the android frame number associated with this update.
     * @param timestamp The timestamp when the update started.
     */
    public fun onUpdateStarted(
        requestMetadata: RequestMetadata,
        frameNumber: CameraFrameNumber,
        timestamp: CameraTimestamp,
    )

    /**
     * Invoked when the parameter update request is completed.
     *
     * @param requestMetadata the data about the camera2 request that was sent to the camera.
     * @param frameNumber the android frame number associated with this update.
     * @param result the package of metadata associated with this result.
     */
    public fun onUpdateCompleted(
        requestMetadata: RequestMetadata,
        frameNumber: CameraFrameNumber,
        result: FrameInfo,
    )

    /**
     * Invoked when a [CaptureRequest] with the updated parameter update has been submitted.
     *
     * @param requestMetadata information about this specific request.
     */
    public fun onUpdateRequestSubmitted(requestMetadata: RequestMetadata)

    /**
     * Invoked when a [CaptureRequest] with the updated parameter update has been created, but
     * before the request is submitted to the Camera.
     *
     * @param requestMetadata information about this specific request.
     */
    public fun onUpdateRequestCreated(requestMetadata: RequestMetadata)

    /**
     * Invoked when the parameter update was skipped, typically due to a request failure or because
     * the parameter was overridden.
     *
     * @param failure The [RequestFailure] if the skip was due to a failure, or null if the skip was
     *   due to parameter being overridden.
     */
    public fun onUpdateSkipped(failure: RequestFailure?)
}
