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

package androidx.tracing.wire

import androidx.tracing.ATTRIBUTES_INITIAL_BLOCK_COUNT
import androidx.tracing.BlockList
import androidx.tracing.DEFAULT_LONG
import androidx.tracing.DEFAULT_STRING
import androidx.tracing.FRAMES_INITIAL_BLOCK_COUNT
import androidx.tracing.METADATA_ENTRIES_INITIAL_BLOCK_COUNT
import androidx.tracing.METADATA_TYPE_BOOLEAN
import androidx.tracing.METADATA_TYPE_DOUBLE
import androidx.tracing.METADATA_TYPE_LONG
import androidx.tracing.METADATA_TYPE_STRING
import androidx.tracing.TRACK_DESCRIPTOR_TYPE_COUNTER
import androidx.tracing.TRACK_DESCRIPTOR_TYPE_PROCESS
import androidx.tracing.TRACK_DESCRIPTOR_TYPE_THREAD
import androidx.tracing.TraceEvent
import androidx.tracing.wire.protos.MutableCounterDescriptor
import androidx.tracing.wire.protos.MutableDebugAnnotation
import androidx.tracing.wire.protos.MutableInlineCallstack
import androidx.tracing.wire.protos.MutableProcessDescriptor
import androidx.tracing.wire.protos.MutableThreadDescriptor
import androidx.tracing.wire.protos.MutableTraceAttributes
import androidx.tracing.wire.protos.MutableTracePacket
import androidx.tracing.wire.protos.MutableTrackDescriptor
import androidx.tracing.wire.protos.MutableTrackEvent
import com.squareup.wire.ProtoWriter

/**
 * Optimized serializer of [androidx.tracing.TraceEvent], which writes out binary Perfetto
 * trace_packet.proto with minimal allocations
 *
 * Internally uses mutable protos to avoid allocations / GC churn.
 */
internal class WireTraceEventSerializer(sequenceId: Int) {
    /**
     * Private scratchpad packet, used to avoid allocating a packet for each one serialized
     *
     * Always has the same track_event set on it
     */
    private val scratchTracePacket =
        MutableTracePacket(timestamp = DEFAULT_LONG, trusted_packet_sequence_id = sequenceId)

    /** Private scratchpad of debug annotations. */
    private val scratchAnnotations: BlockList<MutableDebugAnnotation> =
        BlockList(initialBlockCount = METADATA_ENTRIES_INITIAL_BLOCK_COUNT)

    /** Scratch call stack */
    private val scratchCallStack = MutableInlineCallstack()

    /** Private scratchpad of callstack information. */
    private val scratchFrames: BlockList<MutableInlineCallstack.MutableFrame> =
        BlockList(initialBlockCount = FRAMES_INITIAL_BLOCK_COUNT)

    /** Scratch trace attributes. */
    private val scratchTraceAttributes = MutableTraceAttributes()

    /** Private scratchpad of trace attribute information. */
    private val scratchAttributes: BlockList<MutableTraceAttributes.MutableAttribute> =
        BlockList(initialBlockCount = ATTRIBUTES_INITIAL_BLOCK_COUNT)

    /**
     * Private scratchpad descriptor, used to avoid allocating a descriptor for each new track
     * created
     */
    private val scratchTrackDescriptor = MutableTrackDescriptor()

    private val scratchTrackEvent = MutableTrackEvent(track_uuid = DEFAULT_LONG)

    /**
     * Currently trace attributes are a part of the [TraceEvent]. This is being done, given it
     * allows for use-cases where attributes are not emitted at `TraceDriver` init. Instead, they
     * can be emitted later. This typically comes up in apps where experiments and feature flags
     * need to be sync-ed with a server (network requests, FCM) so the state of these attributes can
     * change during the lifetime of the process. This way we can capture the last known value of
     * the attribute.
     *
     * This API does not currently exist on [androidx.tracing.Tracer], but it can in the future.
     */
    fun writeTraceEvent(
        protoWriter: ProtoWriter,
        event: TraceEvent,
        reportDroppedTraceEvent: Boolean = false,
    ) {
        updateScratchPacketFromTraceEvent(
            event = event,
            reportDroppedTraceEvent = reportDroppedTraceEvent,
            scratchTracePacket = scratchTracePacket,
            scratchTrackDescriptor = scratchTrackDescriptor,
            scratchTrackEvent = scratchTrackEvent,
            scratchAnnotations = scratchAnnotations,
            scratchCallStack = scratchCallStack,
            scratchFrames = scratchFrames,
            scratchTraceAttributes = scratchTraceAttributes,
            scratchAttributes = scratchAttributes,
        )
        MutableTracePacket.Companion.ADAPTER.encodeWithTag(
            writer = protoWriter,
            tag = 1,
            value = scratchTracePacket,
        )
        resetScratchCategories()
        resetScratchAnnotations()
        resetScratchFrames()
        resetTraceAttributes()
    }

    /** Reset scratch categories when necessary. */
    @Suppress("NOTHING_TO_INLINE")
    inline fun resetScratchCategories() {
        if (scratchTrackEvent.categories.isNotEmpty()) {
            scratchTrackEvent.categories = emptyList()
        }
    }

    /** Reset and resize scratch annotations when necessary. */
    @Suppress("NOTHING_TO_INLINE")
    inline fun resetScratchAnnotations() {
        if (scratchTrackEvent.debug_annotations.isNotEmpty()) {
            scratchTrackEvent.debug_annotations = emptyList()
        }
        scratchAnnotations.reset { scratchAnnotation ->
            scratchAnnotation.name = null
            scratchAnnotation.bool_value = null
            scratchAnnotation.int_value = null
            scratchAnnotation.double_value = null
            scratchAnnotation.string_value = null
        }
    }

    @Suppress("NOTHING_TO_INLINE")
    inline fun resetScratchFrames() {
        if (scratchCallStack.frames.isNotEmpty()) {
            scratchCallStack.frames = emptyList()
        }
        scratchFrames.reset { scratchFrame ->
            scratchFrame.function_name = null
            scratchFrame.source_file = null
            scratchFrame.line_number = null
        }
    }

    @Suppress("NOTHING_TO_INLINE")
    inline fun resetTraceAttributes() {
        if (scratchTraceAttributes.attribute.isNotEmpty()) {
            scratchTraceAttributes.attribute = emptyList()
        }
        scratchAttributes.reset { scratchAttribute ->
            scratchAttribute.key = null
            scratchAttribute.string_value = null
            scratchAttribute.long_value = null
        }
    }

    companion object {
        /**
         * Update the data in [MutableTracePacket] to represent the [TraceEvent] passed in.
         *
         * While it would be more elegant to have a MutableTracePacket extension constructor that
         * takes a TraceEvent, that would cause large amounts of object churn.
         */
        @JvmStatic
        internal fun updateScratchPacketFromTraceEvent(
            event: TraceEvent,
            reportDroppedTraceEvent: Boolean,
            scratchTracePacket: MutableTracePacket,
            scratchTrackDescriptor: MutableTrackDescriptor,
            scratchTrackEvent: MutableTrackEvent,
            scratchAnnotations: BlockList<MutableDebugAnnotation>,
            scratchCallStack: MutableInlineCallstack,
            scratchFrames: BlockList<MutableInlineCallstack.MutableFrame>,
            scratchTraceAttributes: MutableTraceAttributes,
            scratchAttributes: BlockList<MutableTraceAttributes.MutableAttribute>,
        ) {
            scratchTracePacket.timestamp = event.timestamp
            // in the common case when the track_descriptor isn't needed, clear it on the
            // MutableTracePacket
            scratchTracePacket.track_event = null
            scratchTracePacket.track_descriptor = null
            scratchTracePacket.trace_attributes = null
            scratchTracePacket.previous_packet_dropped = reportDroppedTraceEvent

            if (event.trackDescriptor != null) {
                // If the track_descriptor is needed, update and use the scratchTrackDescriptor to
                // avoid the
                // need to allocate a new object. Theoretically, this could be extended to the
                // counter/process/thread descriptors eventually if desired.
                event.trackDescriptor?.apply {
                    // Always disallow merges with system traces. This is hypothetically easier to
                    // undo than  the opposite. Ideally we give developers explicit control on
                    // track descriptors in the future.
                    scratchTrackDescriptor.disallow_merging_with_system_tracks = true
                    scratchTrackDescriptor.thread = null
                    scratchTrackDescriptor.counter = null
                    scratchTrackDescriptor.process = null

                    when (val type = event.trackDescriptor!!.type) {
                        TRACK_DESCRIPTOR_TYPE_COUNTER -> {
                            scratchTrackDescriptor.name = name
                            scratchTrackDescriptor.uuid = uuid
                            scratchTrackDescriptor.parent_uuid = parentUuid
                            scratchTrackDescriptor.counter = MutableCounterDescriptor()
                        }
                        TRACK_DESCRIPTOR_TYPE_PROCESS -> {
                            scratchTrackDescriptor.name = DEFAULT_STRING
                            scratchTrackDescriptor.uuid = uuid
                            scratchTrackDescriptor.process =
                                MutableProcessDescriptor(pid = pid, process_name = name)
                        }
                        TRACK_DESCRIPTOR_TYPE_THREAD -> {
                            scratchTrackDescriptor.name = DEFAULT_STRING
                            scratchTrackDescriptor.uuid = uuid
                            scratchTrackDescriptor.thread =
                                MutableThreadDescriptor(pid = pid, tid = tid, thread_name = name)
                        }
                        else -> throw IllegalStateException("Unknown TrackDescriptor type $type")
                    }
                    scratchTracePacket.track_descriptor = scratchTrackDescriptor
                }
            } else {
                // If the track event is needed (that is, when track descriptor isn't present)
                // populate and use the scratch track event
                scratchTrackEvent.type = MutableTrackEvent.Type.fromValue(event.type)!!
                scratchTrackEvent.track_uuid = event.trackUuid
                scratchTrackEvent.name = event.name
                scratchTrackEvent.counter_value = event.counterLongValue
                scratchTrackEvent.double_counter_value = event.counterDoubleValue
                scratchTrackEvent.correlation_id = event.correlationId
                scratchTrackEvent.correlation_id_str = event.correlationIdString
                scratchTrackEvent.flow_ids = event.flowIds
                // Categories
                val categories = event.categoriesBlockList()
                if (categories.isNotEmpty()) {
                    categories[0] = event.primaryCategory
                    scratchTrackEvent.categories = categories
                } else if (event.primaryCategory.isNotEmpty()) {
                    categories.add(event.primaryCategory)
                    scratchTrackEvent.categories = categories
                } else {
                    scratchTrackEvent.categories = emptyList()
                }
                // Debug annotations
                val metadataEntries = event.metadataEntriesBlockList()
                if (metadataEntries.isNotEmpty()) {
                    metadataEntries.forEach { metadataEntry ->
                        val debugAnnotation = scratchAnnotations.next { MutableDebugAnnotation() }
                        debugAnnotation.name = metadataEntry.name
                        when (metadataEntry.type) {
                            METADATA_TYPE_BOOLEAN ->
                                debugAnnotation.bool_value = metadataEntry.booleanValue

                            METADATA_TYPE_LONG ->
                                debugAnnotation.int_value = metadataEntry.longValue

                            METADATA_TYPE_DOUBLE ->
                                debugAnnotation.double_value = metadataEntry.doubleValue

                            METADATA_TYPE_STRING ->
                                debugAnnotation.string_value = metadataEntry.stringValue

                            else -> {
                                // Should never happen
                            }
                        }
                    }
                    scratchTrackEvent.debug_annotations = scratchAnnotations
                } else {
                    scratchTrackEvent.debug_annotations = emptyList()
                }
                // Call Stack Frames
                val frames = event.framesBlockList()
                if (frames.isNotEmpty()) {
                    frames.forEach { frameEntry ->
                        val frame = scratchFrames.next { MutableInlineCallstack.MutableFrame() }
                        frame.function_name = frameEntry.name
                        frame.source_file = frameEntry.sourceFile
                        frame.line_number = frameEntry.lineNumber
                    }
                    scratchCallStack.frames = scratchFrames
                    scratchTrackEvent.callstack = scratchCallStack
                } else {
                    scratchTrackEvent.callstack = null
                }
                // Trace Attributes
                val attributes = event.attributesBlockList()
                if (attributes.isNotEmpty()) {
                    attributes.forEach { attributeEntry ->
                        val attribute = scratchAttributes.next {
                            MutableTraceAttributes.MutableAttribute()
                        }
                        attribute.key = attributeEntry.name
                        attribute.string_value = attributeEntry.stringValue
                        attribute.long_value = attributeEntry.longValue
                    }
                    scratchTraceAttributes.attribute = scratchAttributes
                    scratchTracePacket.trace_attributes = scratchTraceAttributes
                } else {
                    scratchTracePacket.trace_attributes = null
                }
                // Update trace packet
                scratchTracePacket.track_event = scratchTrackEvent
            }
        }
    }
}
