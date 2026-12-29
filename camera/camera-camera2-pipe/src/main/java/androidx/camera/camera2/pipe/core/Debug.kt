/*
 * Copyright 2020 The Android Open Source Project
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

@file:Suppress("NOTHING_TO_INLINE")

package androidx.camera.camera2.pipe.core

import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL
import android.hardware.camera2.CameraCharacteristics.LENS_FACING
import android.hardware.camera2.CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES
import android.hardware.camera2.CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_LOGICAL_MULTI_CAMERA
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.os.Build
import android.os.Trace
import android.view.Surface
import androidx.camera.camera2.pipe.CameraGraph
import androidx.camera.camera2.pipe.CameraMetadata
import androidx.camera.camera2.pipe.StreamId
import androidx.camera.camera2.pipe.compat.Api29Compat
import androidx.camera.camera2.pipe.core.Timestamps.formatMs
import androidx.camera.camera2.pipe.media.ImageReaderImageSource
import androidx.camera.common.CameraId
import androidx.camera.common.unwrapAs

/** Internal debug utilities, constants, and checks. */
public object Debug {
    internal val systemTimeSource = SystemTimeSource()
    public const val ENABLE_LOGGING: Boolean = true
    public const val ENABLE_TRACING: Boolean = true

    /**
     * Returns whether tracing is currently enabled.
     *
     * On API 29+, this delegates to [Trace.isEnabled]. On API < 29, this returns [ENABLE_TRACING]
     * so tracing continues to work without unchecked reflection.
     */
    public fun isTraceEnabled(): Boolean {
        if (!ENABLE_TRACING) {
            return false
        }
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            Api29Compat.isTraceEnabled()
        } else {
            true
        }
    }

    /**
     * Wraps [block] in [Trace.beginSection] and [Trace.endSection] when tracing is enabled.
     *
     * Prefer the lazy [trace] overload taking `() -> String` when [label] requires string
     * interpolation or dynamic formatting to avoid allocations when tracing is disabled.
     *
     * @param label section name for the trace
     * @param block code block to trace
     */
    public inline fun <T> trace(label: String, crossinline block: () -> T): T =
        trace({ label }, block)

    /**
     * Wraps [block] in [Trace.beginSection] and [Trace.endSection] when tracing is enabled.
     *
     * Evaluates [label] only when tracing is enabled, avoiding string allocations on hot paths when
     * tracing is disabled.
     *
     * @param label produces the section name for the trace
     * @param block code block to trace
     */
    public inline fun <T> trace(crossinline label: () -> String, crossinline block: () -> T): T {
        val isTracing = ENABLE_TRACING && isTraceEnabled()
        if (isTracing) {
            Trace.beginSection(label())
        }
        try {
            return block()
        } finally {
            if (isTracing) {
                Trace.endSection()
            }
        }
    }

    /** Wraps [block] in trace and timing calls when enabled. */
    internal inline fun <T> instrument(label: String, crossinline block: () -> T): T =
        instrument({ label }, block)

    /**
     * Wraps [block] in trace and timing calls when enabled.
     *
     * Evaluates [label] only when tracing or debug logging is enabled.
     */
    internal inline fun <T> instrument(
        crossinline label: () -> String,
        crossinline block: () -> T,
    ): T {
        val isLogging = ENABLE_LOGGING && Log.DEBUG_LOGGABLE
        val isTracing = ENABLE_TRACING && isTraceEnabled()
        val traceLabel = if (isLogging || isTracing) label() else ""
        val start = if (isLogging) systemTimeSource.now() else TimestampNs(0L)
        if (isTracing) {
            Trace.beginSection(traceLabel)
        }
        try {
            return block()
        } finally {
            if (isTracing) {
                Trace.endSection()
            }
            if (isLogging) {
                val duration = systemTimeSource.now() - start
                Log.debug { "$traceLabel - ${duration.formatMs()}" }
            }
        }
    }

    private fun appendParameters(builder: StringBuilder, name: String, parameters: Map<*, Any?>) {
        builder.apply {
            if (parameters.isEmpty()) {
                append("$name: (None)\n")
            } else {
                append("${name}\n")
                parametersToSortedStringPairs(parameters).forEach {
                    append("  ${it.first.padEnd(50, ' ')} ${it.second}\n")
                }
            }
        }
    }

    private fun appendPhysicalParameters(
        builder: StringBuilder,
        name: String,
        parameters: Map<CameraId, Map<*, Any?>>,
    ) {
        builder.apply {
            if (parameters.isEmpty()) {
                append("$name: (None)\n")
            } else {
                append("$name\n")
                parameters.entries
                    .sortedBy { it.key.value }
                    .forEach { (cameraId, cameraParams) ->
                        if (cameraParams.isEmpty()) {
                            append("  $cameraId: (None)\n")
                        } else {
                            append("  $cameraId\n")
                            parametersToSortedStringPairs(cameraParams).forEach {
                                append("    ${it.first.padEnd(48, ' ')} ${it.second}\n")
                            }
                        }
                    }
            }
        }
    }

    public fun formatSurfaceMap(surfaceMap: Map<StreamId, Surface>): String {
        return surfaceMap
            .map { "${it.key}".padStart(10, ' ') + " -> ${it.value}" }
            .joinToString(separator = "\n")
    }

    /**
     * Format a map of parameters as a comma separated list.
     *
     * Example: `{abc.xyz=1, abc.zyx=something}`
     */
    public fun formatParameterMap(parameters: Map<*, Any?>, limit: Int = -1): String {
        return parametersToSortedStringPairs(parameters).joinToString(
            prefix = "{",
            postfix = "}",
            limit = limit,
        ) {
            "${it.first}=${it.second}"
        }
    }

    /**
     * Format a map of per-physical-camera parameters as a comma separated list grouped by sorted
     * [CameraId].
     *
     * Example: `{CameraId-2={abc.xyz=1}, CameraId-5={abc.zyx=something}}`
     */
    public fun formatPhysicalParameterMap(
        parameters: Map<CameraId, Map<*, Any?>>,
        limit: Int = -1,
    ): String {
        return parameters.entries
            .sortedBy { it.key.value }
            .joinToString(prefix = "{", postfix = "}", limit = limit) { (cameraId, cameraParams) ->
                "$cameraId=${formatParameterMap(cameraParams, limit = limit)}"
            }
    }

    /**
     * Format a map of parameters as a line separated list.
     *
     * Example: `[<\n>abc.xyz=1,<\n>abc.zyx=something<\n>]`
     */
    public fun formatParameterMapToLineSeparatedList(
        parameters: Map<*, Any?>,
        limit: Int = -1,
    ): String {
        return parametersToSortedStringPairs(parameters).joinToString(
            separator = ",\n",
            prefix = "{\n",
            postfix = "\n}",
            limit = limit,
        ) {
            "${it.first}=${it.second}"
        }
    }

    private fun parametersToSortedStringPairs(
        parameters: Map<*, Any?>
    ): List<Pair<String, String>> =
        parameters.map { keyNameToString(it.key) to valueToString(it.value) }.sortedBy { it.first }

    private fun keyNameToString(key: Any?): String =
        when (key) {
            is CameraCharacteristics.Key<*> -> key.name
            is CaptureRequest.Key<*> -> key.name
            is CaptureResult.Key<*> -> key.name
            else -> key.toString()
        }

    /* Utility for cleaning up some verbose value types for logs */
    private fun valueToString(value: Any?): String =
        when (value) {
            is Array<*> -> value.joinToString(prefix = "[", postfix = "]") { valueToString(it) }
            else -> value.toString()
        }

    public fun formatCameraGraphProperties(
        metadata: CameraMetadata,
        graphConfig: CameraGraph.Config,
        cameraGraph: CameraGraph,
    ): String {
        val allCameraIds = graphConfig.concurrentCameraGraphs?.cameraIds

        val lensFacing =
            when (metadata[LENS_FACING]) {
                CameraCharacteristics.LENS_FACING_FRONT -> "Front"
                CameraCharacteristics.LENS_FACING_BACK -> "Back"
                CameraCharacteristics.LENS_FACING_EXTERNAL -> "External"
                else -> "Unknown"
            }

        val hardwareLevel =
            when (metadata[INFO_SUPPORTED_HARDWARE_LEVEL]) {
                CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED -> "Limited"
                CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL -> "Full"
                CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY -> "Legacy"
                CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_3 -> "Level 3"
                CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_EXTERNAL -> "External"
                else -> "Unknown"
            }

        val operatingMode =
            when (graphConfig.sessionMode) {
                CameraGraph.OperatingMode.HIGH_SPEED -> "High Speed"
                CameraGraph.OperatingMode.NORMAL -> "Normal"
                CameraGraph.OperatingMode.EXTENSION -> "Extension"
                else -> "Unknown"
            }

        val capabilities = metadata[REQUEST_AVAILABLE_CAPABILITIES]
        val cameraType =
            if (
                capabilities != null &&
                    capabilities.contains(REQUEST_AVAILABLE_CAPABILITIES_LOGICAL_MULTI_CAMERA)
            ) {
                "Logical"
            } else {
                "Physical"
            }

        return StringBuilder()
            .apply {
                append("$cameraGraph (Camera ${graphConfig.camera.value})\n")
                if (allCameraIds != null) {
                    append("  Concurrent: $allCameraIds\n")
                }
                append("  Facing:    $lensFacing ($cameraType, $hardwareLevel)\n")
                append("  Mode:      $operatingMode\n")
                append("Outputs:\n")
                for (stream in cameraGraph.streams.streams) {
                    val imageReaderImageSource =
                        cameraGraph.streams
                            .getImageSource(stream.id)
                            ?.unwrapAs<ImageReaderImageSource>()
                    val maxImages = imageReaderImageSource?.maxImages
                    val usageFlags = imageReaderImageSource?.usageFlags
                    stream.outputs.forEachIndexed { i, output ->
                        append("  ")
                        val streamId = if (i == 0) output.stream.id.toString() else ""
                        append(streamId.padEnd(12, ' '))
                        append(output.id.toString().padEnd(12, ' '))
                        append(output.size.toString().padEnd(12, ' '))
                        append(output.format.name.padEnd(16, ' '))
                        output.mirrorMode?.let { append(" [$it]") }
                        output.timestampBase?.let { append(" [$it]") }
                        output.dynamicRangeProfile?.let { append(" [$it]") }
                        output.streamUseCase?.let { append(" [$it]") }
                        output.streamUseHint?.let { append(" [$it]") }
                        maxImages?.let { append(" $it images/stream") }
                        usageFlags?.let { append(" (usageFlags: $it [0x${it.toString(16)}])") }
                        if (output.camera != graphConfig.camera) {
                            append(" [")
                            append(output.camera)
                            append("]")
                        }
                        append("\n")
                    }
                }
                if (cameraGraph.streams.inputs.isNotEmpty()) {
                    append("Inputs:\n")
                    for (stream in cameraGraph.streams.inputs) {
                        append(" ")
                        append(stream.id.toString().padEnd(12, ' '))
                        append(stream.format.toString().padEnd(12, ' '))
                        append(stream.maxImages.toString().padEnd(12, ' '))
                        append("\n")
                    }
                }

                append("Session Template: ${graphConfig.sessionTemplate.name}\n")
                appendParameters(this, "Session Parameters", graphConfig.sessionParameters)

                append("Default Template: ${graphConfig.defaultTemplate.name}\n")
                appendParameters(this, "Default Parameters", graphConfig.defaultParameters)
                appendPhysicalParameters(
                    this,
                    "Default Physical Parameters",
                    graphConfig.defaultPhysicalParameters,
                )

                appendParameters(this, "Required Parameters", graphConfig.requiredParameters)
                appendPhysicalParameters(
                    this,
                    "Required Physical Parameters",
                    graphConfig.requiredPhysicalParameters,
                )
            }
            .toString()
    }
}

/**
 * Asserts that the method was invoked on a specific API version or higher.
 *
 * Example: checkApi(Build.VERSION_CODES.LOLLIPOP, "createCameraDevice")
 */
public inline fun checkApi(requiredApi: Int, methodName: String) {
    check(Build.VERSION.SDK_INT >= requiredApi) {
        "$methodName is not supported on API ${Build.VERSION.SDK_INT} (requires API $requiredApi)"
    }
}

/** Asserts that this method was invoked on Android N (API 24) or higher. */
public inline fun checkNOrHigher(methodName: String): Unit =
    checkApi(Build.VERSION_CODES.N, methodName)

/** Asserts that this method was invoked on Android O (API 26) or higher. */
public inline fun checkOOrHigher(methodName: String): Unit =
    checkApi(Build.VERSION_CODES.O, methodName)

/** Asserts that this method was invoked on Android P (API 28) or higher. */
public inline fun checkPOrHigher(methodName: String): Unit =
    checkApi(Build.VERSION_CODES.P, methodName)

/** Asserts that this method was invoked on Android Q (API 29) or higher. */
public inline fun checkQOrHigher(methodName: String): Unit =
    checkApi(Build.VERSION_CODES.Q, methodName)
